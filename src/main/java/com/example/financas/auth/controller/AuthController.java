package com.example.financas.auth.controller;

import com.example.financas.auth.domain.dto.*;
import com.example.financas.auth.security.AuthAttemptService;
import com.example.financas.auth.service.AuthService;
import com.example.financas.auth.service.TwoFactorCodeService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(name = "auth", description = "Endpoints para authenticação de usuario")
public class AuthController {

    private final AuthService authService;

    private final AuthAttemptService authAttemptService;
    private final TwoFactorCodeService twoFactorCodeService;

    public AuthController(AuthService authService, AuthAttemptService authAttemptService,
                          TwoFactorCodeService twoFactorCodeService) {
        this.authService = authService;
        this.authAttemptService = authAttemptService;
        this.twoFactorCodeService = twoFactorCodeService;
    }

    @PostMapping("/login")
    @Operation(summary = "Rota para login de usuarios",
            description = "Recebe o dto de login e realiza o login no sistema. " +
                    "Retorna o acessToken curto e o RefreshToken. O e-mail e case-insensitive e ignora espacos nas pontas.")
    @ApiResponse(responseCode = "200", description = "Login Realizado com sucesso")
    @ApiResponse(responseCode = "401", description = "Usuario não encontrado")
    @ApiResponse(responseCode = "403", description = "Acesso negado")
    @ApiResponse(responseCode = "429", description = "Muitas tentativas; veja o cabecalho Retry-After")
    public ResponseEntity<?> login(@RequestBody @Valid LoginDTO data, HttpServletRequest request) {
        String ip = request.getRemoteAddr();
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
                    " e verifica se ele esta correto.")
    @ApiResponse(responseCode = "200", description = "Codigo validado com sucesso")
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
    @Operation(summary = "Rota para renovar o acessToken do usuario",
            description = "Recebe o refreshToken do usuario, verifica sua validade " +
                    "e retorna um novo acessToken e refreshToken para o usuario")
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

    @PostMapping("/request-password-recovery")
    @Operation(summary = "Rota para solicitar recuperação de senha",
            description = "Usuario solicita recuperação de senha e um email é disparado")
    @ApiResponse(responseCode = "200", description = "Rota realizada com sucesso")
    @ApiResponse(responseCode = "429", description = "Muitas tentativas; veja o cabecalho Retry-After")
    public ResponseEntity<String> requestPasswordRecovery(@RequestBody @Valid RecoveryPasswordDTO data, HttpServletRequest request) {
        // Conta o pedido exista o e-mail ou nao: a resposta nao revela se o usuario existe.
        this.authAttemptService.checkAndRecordRecovery(data.email(), request.getRemoteAddr());
        this.authService.forgorPassword(data.email());
        return ResponseEntity.ok("Password recovery email sent");
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Usuario realiza a troca da senha",
            description = "Usuario envia a nova senha")
    @ApiResponse(responseCode = "200", description = "Senha atualizada com sucesso")
    public ResponseEntity<?> resetPassowrd(@RequestBody @Valid ResetPasswordDTO data, @RequestParam String token) {
        this.authService.resetPassword(token, data.newPassword());
        return ResponseEntity.ok().build();
    }
}
