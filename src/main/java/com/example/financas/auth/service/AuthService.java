package com.example.financas.auth.service;

import com.example.financas.auth.domain.dto.LoginDTO;
import com.example.financas.auth.domain.dto.LoginResponseDTO;
import com.example.financas.auth.domain.dto.TwoFactorDTO;
import com.example.financas.auth.domain.entity.PasswordRecovery;
import com.example.financas.config.db.SystemContext;
import com.example.financas.config.jwt.AcessTokenJwt;
import com.example.financas.config.jwt.PreAuthTokenJwt;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.normalization.IdentityNormalizer;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final AcessTokenJwt acessTokenJwt;
    private final PreAuthTokenJwt preAuthTokenJwt;
    private final TwoFactorCodeService twoFactorCodeService;
    private final RefreshTokenService refreshTokenService;
    private final UserRepository userRepository;
    private final PasswordRecoveryService passwordRecoveryService;
    private final BCryptPasswordEncoder bCryptPasswordEncoder;
    private final TransactionTemplate transactionTemplate;

    public AuthService(
            AuthenticationManager authenticationManager,
            AcessTokenJwt acessTokenJwt,
            TwoFactorCodeService twoFactorCodeService,
            PreAuthTokenJwt preAuthTokenJwt,
            RefreshTokenService refreshTokenService,
            UserRepository userRepository,
            PasswordRecoveryService passwordRecoveryService,
            BCryptPasswordEncoder bCryptPasswordEncoder,
            PlatformTransactionManager transactionManager) {
        this.authenticationManager = authenticationManager;
        this.acessTokenJwt = acessTokenJwt;
        this.preAuthTokenJwt = preAuthTokenJwt;
        this.twoFactorCodeService = twoFactorCodeService;
        this.refreshTokenService = refreshTokenService;
        this.userRepository = userRepository;
        this.passwordRecoveryService = passwordRecoveryService;
        this.bCryptPasswordEncoder = bCryptPasswordEncoder;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * Rotas publicas (sem usuario logado) acessam as tabelas de auth em contexto de sistema (ADR-010).
     * O contexto precisa abrir antes da transacao, por isso a transacao comeca dentro do bloco.
     */
    private <T> T inSystemTransaction(String reason, Supplier<T> action) {
        return SystemContext.run(reason, () -> transactionTemplate.execute(status -> action.get()));
    }

    @SuppressWarnings("unchecked")
    public <T> T login(LoginDTO data) {
        // authenticate carrega o usuario via AuthorizationService (contexto de sistema proprio, sem transacao ativa).
        var usernamePassword = new UsernamePasswordAuthenticationToken(IdentityNormalizer.normalizeEmail(data.email()), data.password());
        var auth = this.authenticationManager.authenticate(usernamePassword);

        User user = (User) auth.getPrincipal();

        if (!user.isTwoFactorEnabled()) {
            var refreshToken = this.refreshTokenService.createRefreshToken(user.getEmail());
            inSystemTransaction("auth:login", () -> {
                this.refreshTokenService.invalidRefreshToken(user);
                this.refreshTokenService.saveRefreshToken(refreshToken, user);
                return null;
            });
            var acessToken = acessTokenJwt.generateToken(user.getEmail());
            return (T) new LoginResponseDTO(acessToken, refreshToken);
        }

        String code = twoFactorCodeService.genareteTwoFactorCode();
        inSystemTransaction("auth:login", () -> {
            twoFactorCodeService.SaveTwoFactorCode(user, code);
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
        var twoFactorToken = preAuthTokenJwt.generatePreAuthToken(user.getEmail());
        return (T) new TwoFactorDTO(twoFactorToken);
    }

    @Transactional
    public LoginResponseDTO verifyTwoFactorCode(String code, User user) {
        twoFactorCodeService.validTwoFactorCode(user, code);

        this.refreshTokenService.invalidRefreshToken(user);
        var refreshToken = this.refreshTokenService.createRefreshToken(user.getEmail());
        this.refreshTokenService.saveRefreshToken(refreshToken, user);
        var acessToken = acessTokenJwt.generateToken(user.getEmail());
        return new LoginResponseDTO(acessToken, refreshToken);
    }

    public LoginResponseDTO refreshToken(String refreshToken) {
        return inSystemTransaction("auth:refresh", () -> {
            String subject = this.refreshTokenService.validateRefreshToken(refreshToken);
            if (subject == null) {
                throw new BadRequestException("Invalid Token");
            }
            String email = IdentityNormalizer.normalizeEmail(subject);

            Optional<User> auxUser = this.userRepository.findByEmail(email);

            if (auxUser.isEmpty()) {
                throw new NotFoundException("User not found");
            }

            User user = auxUser.get();

            this.refreshTokenService.invalidRefreshToken(user);
            var newRefreshToken = this.refreshTokenService.createRefreshToken(email);
            this.refreshTokenService.saveRefreshToken(newRefreshToken, user);
            var acessToken = acessTokenJwt.generateToken(email);
            return new LoginResponseDTO(acessToken, newRefreshToken);
        });
    }

    public void forgorPassword(String rawEmail) {
        String email = IdentityNormalizer.normalizeEmail(rawEmail);
        PendingRecovery pending = inSystemTransaction("auth:forgot-password", () -> {
            Optional<User> user = this.userRepository.findByEmail(email);
            if (user.isEmpty()) {
                return null;
            }

            User forgotUser = user.get();

            this.passwordRecoveryService.invalidAllTokens(forgotUser);
            String token = this.passwordRecoveryService.generateRecoveryToken(forgotUser);
            return new PendingRecovery(forgotUser, token);
        });

        // E-mail enviado depois do commit, fora da transacao.
        if (pending != null) {
            this.passwordRecoveryService.sendRecoveryEmail(pending.user(), pending.token());
        }
    }

    private record PendingRecovery(User user, String token) {
    }

    public void resetPassword(String token, String newPassword) {
        inSystemTransaction("auth:reset-password", () -> {
            PasswordRecovery passwordRecovery = this.passwordRecoveryService.validateAndGetToken(token);

            User user = passwordRecovery.getUser();
            String hashPassword = this.bCryptPasswordEncoder.encode(newPassword);
            user.setPassword(hashPassword);
            userRepository.save(user);
            // Mesma transacao: senha nova, todos os refresh tokens revogados e demais tokens de recuperacao invalidos.
            this.refreshTokenService.invalidRefreshToken(user);
            this.passwordRecoveryService.invalidAllTokens(user);
            this.passwordRecoveryService.completeRecovery(passwordRecovery);
            return null;
        });
    }

    public void validateUser(UUID featId, User authenticatedUser) {
        boolean isAdmin = authenticatedUser.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
        boolean isEqual = authenticatedUser.getId().equals(featId);

        if (!isAdmin && !isEqual) {
            throw new ForbiddenException("Acess denied");
        }
    }
}
