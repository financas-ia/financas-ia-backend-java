package com.example.financas.auth.service;

import com.example.financas.auth.domain.dto.LoginDTO;
import com.example.financas.auth.domain.dto.LoginResponseDTO;
import com.example.financas.auth.domain.dto.TwoFactorDTO;
import com.example.financas.auth.domain.entity.PasswordRecovery;
import com.example.financas.config.db.SystemContext;
import com.example.financas.config.jwt.AccessTokenJwt;
import com.example.financas.config.jwt.PreAuthTokenJwt;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.normalization.IdentityNormalizer;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final AccessTokenJwt accessTokenJwt;
    private final PreAuthTokenJwt preAuthTokenJwt;
    private final TwoFactorCodeService twoFactorCodeService;
    private final RefreshTokenService refreshTokenService;
    private final UserRepository userRepository;
    private final PasswordRecoveryService passwordRecoveryService;
    private final BCryptPasswordEncoder bCryptPasswordEncoder;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final EmailVerificationService emailVerificationService;

    public AuthService(
            AuthenticationManager authenticationManager,
            AccessTokenJwt accessTokenJwt,
            TwoFactorCodeService twoFactorCodeService,
            PreAuthTokenJwt preAuthTokenJwt,
            RefreshTokenService refreshTokenService,
            UserRepository userRepository,
            PasswordRecoveryService passwordRecoveryService,
            BCryptPasswordEncoder bCryptPasswordEncoder,
            PlatformTransactionManager transactionManager,
            Clock clock,
            EmailVerificationService emailVerificationService) {
        this.authenticationManager = authenticationManager;
        this.accessTokenJwt = accessTokenJwt;
        this.preAuthTokenJwt = preAuthTokenJwt;
        this.twoFactorCodeService = twoFactorCodeService;
        this.refreshTokenService = refreshTokenService;
        this.userRepository = userRepository;
        this.passwordRecoveryService = passwordRecoveryService;
        this.bCryptPasswordEncoder = bCryptPasswordEncoder;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.emailVerificationService = emailVerificationService;
    }

    /**
     * Rotas publicas (sem usuario logado) acessam as tabelas de auth em contexto de sistema (ADR-010).
     * O contexto precisa abrir antes da transacao, por isso a transacao comeca dentro do bloco.
     */
    private <T> T inSystemTransaction(String reason, Supplier<T> action) {
        return SystemContext.run(reason, () -> transactionTemplate.execute(status -> action.get()));
    }

    /** Devolve {@link LoginResponseDTO} (sem 2FA) ou {@link TwoFactorDTO} (pre-auth token, com 2FA). */
    public Object login(LoginDTO data, String userAgent) {
        // authenticate carrega o usuario via AuthorizationService (contexto de sistema proprio, sem transacao ativa).
        var usernamePassword = new UsernamePasswordAuthenticationToken(IdentityNormalizer.normalizeEmail(data.email()), data.password());
        var auth = this.authenticationManager.authenticate(usernamePassword);

        // Bloqueio conferido so depois da senha e com o mesmo 401 de credencial invalida (nao revela a conta).
        rejectIfBlocked((User) auth.getPrincipal());
        emailVerificationService.requireVerified((User) auth.getPrincipal());

        // Conta em carencia de exclusao: senha correta cancela a exclusao (antes do 2FA, que so existe para conta ativa).
        User user = reactivateIfPendingDeletion((User) auth.getPrincipal());

        if (!user.isTwoFactorEnabled()) {
            // Login nao revoga as outras sessoes: cada login abre uma familia nova (limite de 5 ativas).
            String refreshToken = inSystemTransaction("auth:login", () -> {
                String token = this.refreshTokenService.startSession(user, userAgent);
                recordLogin(user);
                return token;
            });
            var accessToken = accessTokenJwt.generateToken(user.getEmail(), user.getId(), user.getRole());
            return new LoginResponseDTO(accessToken, refreshToken);
        }

        String code = twoFactorCodeService.generateTwoFactorCode();
        inSystemTransaction("auth:login", () -> {
            twoFactorCodeService.saveTwoFactorCode(user, code);
            return null;
        });
        try {
            twoFactorCodeService.sendTwoFactorCode(user.getEmail(), code);
        } catch (RuntimeException e) {
            // O codigo ja foi commitado: se o e-mail nao saiu, ele nao pode continuar valido.
            inSystemTransaction("auth:login", () -> {
                twoFactorCodeService.invalidateCodes(user);
                return null;
            });
            throw e;
        }
        var twoFactorToken = preAuthTokenJwt.generatePreAuthToken(user.getEmail(), user.getId());
        return new TwoFactorDTO(twoFactorToken);
    }

    /**
     * Login de conta com exclusao pedida: dentro da carencia limpa {@code deleted_at}/{@code purge_after} (as sessoes
     * revogadas no pedido continuam revogadas). Carencia vencida ou conflito de e-mail/CPF com conta nova: mesmo 401 de
     * credencial invalida.
     */
    private User reactivateIfPendingDeletion(User principal) {
        if (principal.getDeletedAt() == null) {
            return principal;
        }
        try {
            return inSystemTransaction("auth:login", () -> {
                User user = this.userRepository.findById(principal.getId())
                        .orElseThrow(() -> new BadCredentialsException("Bad credentials"));
                if (user.getDeletedAt() == null) {
                    return user;
                }
                if (user.getAnonymizedAt() != null || !user.getPurgeAfter().isAfter(Instant.now(clock))) {
                    throw new BadCredentialsException("Bad credentials");
                }
                user.setDeletedAt(null);
                user.setPurgeAfter(null);
                return this.userRepository.saveAndFlush(user);
            });
        } catch (DataIntegrityViolationException e) {
            throw new BadCredentialsException("Bad credentials");
        }
    }

    /** Marca o usuario como ativo (#133); chamar dentro da transacao que emite os tokens. */
    private void recordLogin(User user) {
        this.userRepository.updateLastLoginAt(user.getId(), Instant.now(this.clock));
    }

    private static void rejectIfBlocked(User user) {
        if (user.isBlocked()) {
            throw new BadCredentialsException("Bad credentials");
        }
    }

    @Transactional
    public LoginResponseDTO verifyTwoFactorCode(String code, User user, String userAgent) {
        rejectIfBlocked(user);
        twoFactorCodeService.validTwoFactorCode(user, code);

        var refreshToken = this.refreshTokenService.startSession(user, userAgent);
        recordLogin(user);
        // getRole() da entidade: as authorities do principal aqui sao so ROLE_PRE_AUTH.
        var accessToken = accessTokenJwt.generateToken(user.getEmail(), user.getId(), user.getRole());
        return new LoginResponseDTO(accessToken, refreshToken);
    }

    public LoginResponseDTO refreshToken(String refreshToken, String userAgent) {
        // Reuso: a revogacao da familia precisa commitar, entao o 400 sai depois da transacao.
        RefreshTokenService.Rotation rotation = inSystemTransaction("auth:refresh", () -> {
            RefreshTokenService.Rotation result = this.refreshTokenService.rotate(refreshToken, userAgent);
            if (result != null) {
                recordLogin(result.user());
            }
            return result;
        });
        if (rotation == null) {
            throw new BadRequestException("Refresh token has been invalidated");
        }
        var accessToken = accessTokenJwt.generateToken(
                rotation.user().getEmail(), rotation.user().getId(), rotation.user().getRole());
        return new LoginResponseDTO(accessToken, rotation.refreshToken());
    }

    /** Revoga a sessao (familia) do refresh token enviado. Roda no contexto do usuario autenticado (RLS). */
    @Transactional
    public void logout(String refreshToken, User user) {
        this.refreshTokenService.revokeSession(refreshToken, user);
    }

    /** Revoga todas as sessoes do usuario autenticado. */
    @Transactional
    public void logoutAll(User user) {
        this.refreshTokenService.revokeAll(user);
    }

    public void forgotPassword(String rawEmail) {
        String email = IdentityNormalizer.normalizeEmail(rawEmail);
        // Gerado antes da transacao e exista a conta ou nao: o BCrypt nao segura conexao e o custo e o mesmo.
        PasswordRecoveryService.RecoveryCode code = this.passwordRecoveryService.newRecoveryCode();
        User pending = inSystemTransaction("auth:forgot-password", () -> {
            Optional<User> user = this.userRepository.findByEmail(email);
            // Conta bloqueada recebe a mesma resposta de e-mail inexistente.
            if (user.isEmpty() || user.get().isBlocked()) {
                return null;
            }

            User forgotUser = user.get();

            this.passwordRecoveryService.invalidAllTokens(forgotUser);
            this.passwordRecoveryService.saveRecoveryCode(forgotUser, code.hash());
            return forgotUser;
        });

        // E-mail enviado depois do commit, fora da transacao.
        if (pending != null) {
            this.passwordRecoveryService.sendRecoveryEmail(pending, code.code());
        }
    }

    public void resetPassword(String rawEmail, String code, String newPassword) {
        String email = IdentityNormalizer.normalizeEmail(rawEmail);
        // A tentativa precisa commitar mesmo com o codigo errado, entao o 400 sai depois da transacao.
        PasswordRecovery attempt = inSystemTransaction("auth:reset-password", () -> this.userRepository.findByEmail(email)
                .filter(user -> !user.isBlocked())
                .flatMap(this.passwordRecoveryService::registerAttempt)
                .orElse(null));
        if (!this.passwordRecoveryService.matches(code, attempt)) {
            throw invalidRecoveryCode();
        }

        // BCrypt da senha nova fora da transacao.
        String hashPassword = this.bCryptPasswordEncoder.encode(newPassword);
        inSystemTransaction("auth:reset-password", () -> {
            if (!this.passwordRecoveryService.completeRecovery(attempt.getId())) {
                throw invalidRecoveryCode();
            }
            User user = this.userRepository.findById(attempt.getUser().getId())
                    .filter(found -> !found.isBlocked())
                    .orElseThrow(AuthService::invalidRecoveryCode);
            user.setPassword(hashPassword);
            // Quem recebeu o codigo de redefinicao provou que o e-mail e seu.
            if (user.getEmailVerifiedAt() == null) {
                user.setEmailVerifiedAt(Instant.now(clock));
            }
            userRepository.save(user);
            // Mesma transacao: senha nova, todos os refresh tokens revogados e demais codigos de recuperacao invalidos.
            this.refreshTokenService.revokeAll(user);
            this.passwordRecoveryService.invalidAllTokens(user);
            return null;
        });
    }

    /** Mesma resposta para qualquer motivo de recusa: nao revela se a conta existe. */
    public static BadRequestException invalidRecoveryCode() {
        return new BadRequestException("Invalid or expired password recovery code");
    }

    public void validateUser(UUID featId, User authenticatedUser) {
        boolean isAdmin = authenticatedUser.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        boolean isEqual = authenticatedUser.getId().equals(featId);

        if (!isAdmin && !isEqual) {
            throw new ForbiddenException("Acess denied");
        }
    }
}
