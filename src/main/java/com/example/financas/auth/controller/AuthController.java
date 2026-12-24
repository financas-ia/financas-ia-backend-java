package com.example.financas.auth.controller;

import com.example.financas.auth.domain.dto.*;
import com.example.financas.auth.security.AuthAttemptService;
import com.example.financas.auth.service.AccountSecurityService;
import com.example.financas.auth.service.AuthService;
import com.example.financas.auth.service.TwoFactorCodeService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.example.financas.auth.service.EmailVerificationService;
import com.example.financas.auth.security.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/auth")
@Tag(name = "Autenticação", description = "Endpoints para authenticação de usuario")
public class AuthController {

    private final AuthService authService;

    private final AuthAttemptService authAttemptService;
    private final TwoFactorCodeService twoFactorCodeService;
    private final AccountSecurityService accountSecurityService;

    private final EmailVerificationService emailVerificationService;
    private final ClientIpResolver clientIpResolver;

    public AuthController(AuthService authService, AuthAttemptService authAttemptService,
                          TwoFactorCodeService twoFactorCodeService, AccountSecurityService accountSecurityService,
                          EmailVerificationService emailVerificationService, ClientIpResolver clientIpResolver) {
        this.clientIpResolver = clientIpResolver;
        this.emailVerificationService = emailVerificationService;
        this.accountSecurityService = accountSecurityService;
        this.authService = authService;
        this.authAttemptService = authAttemptService;
        this.twoFactorCodeService = twoFactorCodeService;
    }

    @PostMapping("/login")
    @Operation(summary = "Rota para login de usuarios",
            description = "Recebe o dto de login e realiza o login no sistema. " +
                    "Retorna o token de acesso curto e o RefreshToken. O e-mail e case-insensitive e ignora espacos nas pontas. " +
                    "O token de acesso leva a claim \"role\" (ADMIN ou USER), apenas para a interface.")
    @ApiResponse(responseCode = "200", description = "Login Realizado com sucesso")
    @ApiResponse(responseCode = "400", description = "Dados de entrada inválidos")
    @ApiResponse(responseCode = "401", description = "Usuario não encontrado")
    @ApiResponse(responseCode = "403", description = "\"Email not verified\": senha correta, mas o e-mail nao foi confirmado")
    @ApiResponse(responseCode = "429", description = "Muitas tentativas; veja o cabecalho Retry-After")
    public ResponseEntity<?> login(@RequestBody @Valid LoginDTO data, HttpServletRequest request) {
        String ip = this.clientIpResolver.resolve(request);
        // O limitador roda aqui, fora da transacao do login (que faz rollback na falha).
        this.authAttemptService.assertLoginAllowed(data.email(), ip);
        // 2FA bloqueado: o login nao pode gerar codigo novo (senao o limite acumulado seria contornado).
        this.authAttemptService.assertTwoFactorAllowed(data.email());
        Object newLogin;
        try {
            newLogin = this.authService.login(data, request.getHeader("User-Agent"));
        } catch (AuthenticationServiceException e) {
            // Falha interna (nao e erro de credencial): nao conta como tentativa.
            throw e;
        } catch (AuthenticationException e) {
            this.authAttemptService.recordLoginFailure(data.email(), ip);
            throw e;
        }
        this.authAttemptService.resetLoginFailures(data.email(), ip);
        return ResponseEntity.ok(newLogin);
    }

    @PostMapping("/verify-2fa")
    @Operation(summary = "Rota para verificação do codigo de 2 fatores",
            description = "Recebe o codigo de 2 fatores enviado no email do usuario" +
                    " e verifica se ele esta correto. " +
                    "O token de acesso leva a claim \"role\" (ADMIN ou USER), apenas para a interface.")
    @ApiResponse(responseCode = "200", description = "Codigo validado com sucesso")
    @ApiResponse(responseCode = "400", description = "Dados de entrada inválidos")
    @ApiResponse(responseCode = "401", description = "Codigo invalido")
    @ApiResponse(responseCode = "429", description = "2FA bloqueado por excesso de erros; veja o cabecalho Retry-After")
    public ResponseEntity<LoginResponseDTO> verifyTwoFactorCode(@RequestBody @Valid TwoFactorDTO data, @AuthenticationPrincipal User user,
                                                                  HttpServletRequest request) {
        this.authAttemptService.assertTwoFactorAllowed(user.getEmail());
        try {
            LoginResponseDTO newLogin = this.authService.verifyTwoFactorCode(data.code(), user, request.getHeader("User-Agent"));
            return ResponseEntity.ok(newLogin);
        } catch (BadCredentialsException e) {
            // Contador acumulado por usuario: a cada 5 erros o codigo vigente e invalidado; 10 bloqueiam (429).
            int failures = this.authAttemptService.recordTwoFactorFailure(user.getEmail());
            if (this.authAttemptService.shouldInvalidateCode(failures)) {
                this.twoFactorCodeService.invalidateCodes(user);
            }
            throw e;
        }
    }

    @PostMapping("/refresh-token")
    @Operation(summary = "Rota para renovar o token de acesso do usuario",
            description = "Recebe o refreshToken do usuario, verifica sua validade " +
                    "e retorna um novo token de acesso e refreshToken para o usuario. " +
                    "O token de acesso leva a claim \"role\" (ADMIN ou USER) atual, apenas para a interface.")
    @ApiResponse(responseCode = "200", description = "Token validado e novos tokens retornados")
    @ApiResponse(responseCode = "400", description = "Token invalido")
    public ResponseEntity<LoginResponseDTO> refreshToken(@RequestBody @Valid RefreshTokenRequestDTO data,
                                                          HttpServletRequest request) {
        LoginResponseDTO newLogin = this.authService.refreshToken(data.refreshToken(), request.getHeader("User-Agent"));
        return ResponseEntity.ok(newLogin);
    }

    @PostMapping("/logout")
    @Operation(summary = "Encerra a sessao do dispositivo",
            description = "Revoga a familia do refresh token enviado (so aquele dispositivo). " +
                    "O access token continua valido ate expirar (10 minutos).")
    @ApiResponse(responseCode = "204", description = "Sessao encerrada")
    @ApiResponse(responseCode = "400", description = "Refresh token invalido ou de outro usuario")
    @ApiResponse(responseCode = "401", description = "Nao autenticado")
    public ResponseEntity<Void> logout(@RequestBody @Valid RefreshTokenRequestDTO data, @AuthenticationPrincipal User user) {
        this.authService.logout(data.refreshToken(), user);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout-all")
    @Operation(summary = "Encerra todas as sessoes do usuario",
            description = "Revoga os refresh tokens de todos os dispositivos. " +
                    "O access token continua valido ate expirar (10 minutos).")
    @ApiResponse(responseCode = "204", description = "Sessoes encerradas")
    @ApiResponse(responseCode = "401", description = "Nao autenticado")
    public ResponseEntity<Void> logoutAll(@AuthenticationPrincipal User user) {
        this.authService.logoutAll(user);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/verify-email")
    @Operation(summary = "Confirma o e-mail do cadastro",
            description = "Recebe o token enviado no link de verificacao (valido por 24 horas, uso unico).")
    @ApiResponse(responseCode = "204", description = "E-mail confirmado")
    @ApiResponse(responseCode = "400", description = "Token invalido, expirado ou ja usado")
    public ResponseEntity<Void> verifyEmail(@RequestBody @Valid VerifyEmailDTO data) {
        this.emailVerificationService.verify(data.token());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/resend-verification")
    @Operation(summary = "Reenvia o link de verificacao de e-mail",
            description = "Responde igual exista a conta ou nao. So envia para conta ainda nao verificada.")
    @ApiResponse(responseCode = "204", description = "Pedido recebido")
    @ApiResponse(responseCode = "400", description = "Dados de entrada inválidos")
    @ApiResponse(responseCode = "429", description = "Muitas tentativas; veja o cabecalho Retry-After")
    public ResponseEntity<Void> resendVerification(@RequestBody @Valid ResendVerificationDTO data, HttpServletRequest request) {
        this.authAttemptService.checkAndRecordVerificationResend(data.email(), this.clientIpResolver.resolve(request));
        this.emailVerificationService.resend(data.email());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/request-password-recovery")
    @Operation(summary = "Rota para solicitar recuperação de senha",
            description = "Envia por e-mail um código numérico de 6 dígitos, válido por 10 minutos. " +
                    "Um novo pedido invalida o código anterior. A resposta é a mesma exista a conta ou não.")
    @ApiResponse(responseCode = "200", description = "Rota realizada com sucesso")
    @ApiResponse(responseCode = "400", description = "Dados de entrada inválidos")
    @ApiResponse(responseCode = "429", description = "Muitas tentativas; veja o cabecalho Retry-After")
    public ResponseEntity<String> requestPasswordRecovery(@RequestBody @Valid RecoveryPasswordDTO data, HttpServletRequest request) {
        // Conta o pedido exista o e-mail ou nao: a resposta nao revela se o usuario existe.
        this.authAttemptService.checkAndRecordRecovery(data.email(), this.clientIpResolver.resolve(request));
        this.authService.forgotPassword(data.email());
        return ResponseEntity.ok("Password recovery email sent");
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Usuario realiza a troca da senha",
            description = "Recebe o e-mail, o código de 6 dígitos enviado por e-mail e a nova senha. " +
                    "O código é de uso único, vale por 10 minutos e aceita no máximo 5 tentativas. " +
                    "Depois de 20 erros em 24 horas no mesmo e-mail, a resposta é o mesmo 400 sem testar o código.")
    @ApiResponse(responseCode = "200", description = "Senha atualizada com sucesso")
    @ApiResponse(responseCode = "400", description = "Dados de entrada inválidos ou " +
            "\"Invalid or expired password recovery code\" (código errado, vencido, esgotado ou conta sem código)")
    @ApiResponse(responseCode = "429", description = "Mais de 30 chamadas por hora do mesmo IP; veja o cabecalho Retry-After")
    public ResponseEntity<?> resetPassword(@RequestBody @Valid ResetPasswordDTO data, HttpServletRequest request) {
        // Os limites rodam antes de qualquer BCrypt e fora das transacoes da redefinicao.
        this.authAttemptService.checkAndRecordPasswordResetIp(this.clientIpResolver.resolve(request));
        if (!this.authAttemptService.tryReservePasswordResetAttempt(data.email())) {
            throw AuthService.invalidRecoveryCode();
        }
        this.authService.resetPassword(data.email(), data.code(), data.newPassword());
        this.authAttemptService.releasePasswordResetAttempt(data.email());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/2fa/enable/request")
    @Operation(summary = "Passo 1 para ativar o 2FA: envia o codigo por e-mail",
            description = "Exige a senha atual. Envia um codigo de 6 digitos (valido por 10 minutos) ao e-mail do usuario; " +
                    "o 2FA so e ligado no passo 2 (/auth/2fa/enable/confirm).")
    @ApiResponse(responseCode = "204", description = "Codigo enviado")
    @ApiResponse(responseCode = "400", description = "Senha atual incorreta (nada e alterado)")
    @ApiResponse(responseCode = "401", description = "Nao autenticado")
    @ApiResponse(responseCode = "409", description = "2FA ja esta ativo")
    @ApiResponse(responseCode = "429", description = "Muitas tentativas; veja o cabecalho Retry-After")
    public ResponseEntity<Void> requestEnableTwoFactor(@RequestBody @Valid CurrentPasswordDTO data, @AuthenticationPrincipal User user) {
        this.accountSecurityService.requestEnableTwoFactor(user, data.currentPassword());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/2fa/enable/confirm")
    @Operation(summary = "Passo 2 para ativar o 2FA: confirma o codigo recebido por e-mail",
            description = "Confirma o codigo enviado no passo 1 e liga o 2FA; a partir dai o login exige o codigo.")
    @ApiResponse(responseCode = "204", description = "2FA ativado")
    @ApiResponse(responseCode = "400", description = "Codigo invalido ou expirado")
    @ApiResponse(responseCode = "401", description = "Nao autenticado")
    @ApiResponse(responseCode = "409", description = "2FA ja esta ativo")
    @ApiResponse(responseCode = "429", description = "2FA bloqueado por excesso de erros; veja o cabecalho Retry-After")
    public ResponseEntity<Void> confirmEnableTwoFactor(@RequestBody @Valid CodeConfirmationDTO data, @AuthenticationPrincipal User user) {
        this.accountSecurityService.confirmEnableTwoFactor(user, data.code());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/2fa/disable")
    @Operation(summary = "Desativa o 2FA",
            description = "Exige a senha atual (o usuario ja esta autenticado, com 2FA se estiver ligado).")
    @ApiResponse(responseCode = "204", description = "2FA desativado")
    @ApiResponse(responseCode = "400", description = "Senha atual incorreta (nada e alterado)")
    @ApiResponse(responseCode = "401", description = "Nao autenticado")
    @ApiResponse(responseCode = "409", description = "2FA nao esta ativo")
    @ApiResponse(responseCode = "429", description = "Muitas tentativas; veja o cabecalho Retry-After")
    public ResponseEntity<Void> disableTwoFactor(@RequestBody @Valid CurrentPasswordDTO data, @AuthenticationPrincipal User user) {
        this.accountSecurityService.disableTwoFactor(user, data.currentPassword());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/change-password")
    @Operation(summary = "Troca a senha estando autenticado",
            description = "Recebe a senha atual e a nova (mesma regra de forca do cadastro). Revoga as outras sessoes: " +
                    "se o refreshToken da sessao atual for enviado, ela e mantida; sem ele, todas as sessoes sao revogadas. " +
                    "Access tokens ja emitidos valem ate expirar (10 minutos).")
    @ApiResponse(responseCode = "204", description = "Senha alterada")
    @ApiResponse(responseCode = "400", description = "Senha atual incorreta, nova senha fraca ou igual a atual (nada e alterado)")
    @ApiResponse(responseCode = "401", description = "Nao autenticado")
    @ApiResponse(responseCode = "429", description = "Muitas tentativas; veja o cabecalho Retry-After")
    public ResponseEntity<Void> changePassword(@RequestBody @Valid ChangePasswordDTO data, @AuthenticationPrincipal User user) {
        this.accountSecurityService.changePassword(user, data);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/change-email/request")
    @Operation(summary = "Passo 1 da troca de e-mail: envia o codigo ao novo e-mail",
            description = "Exige a senha atual. O e-mail so muda no passo 2 (/auth/change-email/confirm), depois de confirmar " +
                    "o codigo enviado ao novo e-mail (valido por 10 minutos). O novo e-mail e normalizado e deve ser unico.")
    @ApiResponse(responseCode = "204", description = "Codigo enviado ao novo e-mail")
    @ApiResponse(responseCode = "400", description = "Senha atual incorreta ou e-mail igual ao atual (nada e alterado)")
    @ApiResponse(responseCode = "401", description = "Nao autenticado")
    @ApiResponse(responseCode = "409", description = "E-mail ja utilizado")
    @ApiResponse(responseCode = "429", description = "Muitas tentativas; veja o cabecalho Retry-After")
    public ResponseEntity<Void> requestEmailChange(@RequestBody @Valid ChangeEmailRequestDTO data, @AuthenticationPrincipal User user) {
        this.accountSecurityService.requestEmailChange(user, data);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/change-email/confirm")
    @Operation(summary = "Passo 2 da troca de e-mail: confirma o codigo e efetiva a troca",
            description = "Troca o e-mail e revoga todas as sessoes (o e-mail e o subject do JWT): o usuario deve fazer login de novo.")
    @ApiResponse(responseCode = "204", description = "E-mail alterado; sessoes revogadas")
    @ApiResponse(responseCode = "400", description = "Codigo invalido ou expirado")
    @ApiResponse(responseCode = "401", description = "Nao autenticado")
    @ApiResponse(responseCode = "409", description = "E-mail ja utilizado")
    @ApiResponse(responseCode = "429", description = "2FA bloqueado por excesso de erros; veja o cabecalho Retry-After")
    public ResponseEntity<Void> confirmEmailChange(@RequestBody @Valid CodeConfirmationDTO data, @AuthenticationPrincipal User user) {
        this.accountSecurityService.confirmEmailChange(user, data.code());
        return ResponseEntity.noContent().build();
    }
}
