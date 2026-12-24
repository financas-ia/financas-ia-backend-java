package com.example.financas.auth.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Limites do limitador de tentativas (chaves {@code auth.rate-limit.*}); defaults no codigo, sem variavel de ambiente. */
@Component
public class AuthRateLimitProperties {

    private final int loginMaxPerEmailIp;
    private final int loginMaxPerIp;
    private final Duration loginWindow;
    private final int recoveryMaxPerEmail;
    private final int recoveryMaxPerIp;
    private final Duration recoveryWindow;
    private final int twoFactorInvalidateAfter;
    private final int twoFactorBlockAfter;
    private final Duration twoFactorWindow;
    private final Duration cleanupGrace;
    private final int signupMaxPerIp;
    private final Duration signupWindow;
    private final int passwordResetMaxFailuresPerEmail;
    private final Duration passwordResetEmailWindow;
    private final int passwordResetMaxPerIp;
    private final Duration passwordResetIpWindow;

    public AuthRateLimitProperties(
            @Value("${auth.rate-limit.login.max-per-email-ip:5}") int loginMaxPerEmailIp,
            @Value("${auth.rate-limit.login.max-per-ip:20}") int loginMaxPerIp,
            @Value("${auth.rate-limit.login.window:PT15M}") Duration loginWindow,
            @Value("${auth.rate-limit.recovery.max-per-email:3}") int recoveryMaxPerEmail,
            @Value("${auth.rate-limit.recovery.max-per-ip:10}") int recoveryMaxPerIp,
            @Value("${auth.rate-limit.recovery.window:PT1H}") Duration recoveryWindow,
            @Value("${auth.rate-limit.two-factor.invalidate-after:5}") int twoFactorInvalidateAfter,
            @Value("${auth.rate-limit.two-factor.block-after:10}") int twoFactorBlockAfter,
            @Value("${auth.rate-limit.two-factor.window:PT1H}") Duration twoFactorWindow,
            @Value("${auth.rate-limit.cleanup-grace:PT1H}") Duration cleanupGrace,
            @Value("${auth.rate-limit.signup.max-per-ip:10}") int signupMaxPerIp,
            @Value("${auth.rate-limit.signup.window:PT1H}") Duration signupWindow,
            @Value("${auth.rate-limit.password-reset.max-failures-per-email:20}") int passwordResetMaxFailuresPerEmail,
            @Value("${auth.rate-limit.password-reset.email-window:PT24H}") Duration passwordResetEmailWindow,
            @Value("${auth.rate-limit.password-reset.max-per-ip:30}") int passwordResetMaxPerIp,
            @Value("${auth.rate-limit.password-reset.ip-window:PT1H}") Duration passwordResetIpWindow) {
        this.loginMaxPerEmailIp = loginMaxPerEmailIp;
        this.loginMaxPerIp = loginMaxPerIp;
        this.loginWindow = loginWindow;
        this.recoveryMaxPerEmail = recoveryMaxPerEmail;
        this.recoveryMaxPerIp = recoveryMaxPerIp;
        this.recoveryWindow = recoveryWindow;
        this.twoFactorInvalidateAfter = twoFactorInvalidateAfter;
        this.twoFactorBlockAfter = twoFactorBlockAfter;
        this.twoFactorWindow = twoFactorWindow;
        this.cleanupGrace = cleanupGrace;
        this.signupMaxPerIp = signupMaxPerIp;
        this.signupWindow = signupWindow;
        this.passwordResetMaxFailuresPerEmail = passwordResetMaxFailuresPerEmail;
        this.passwordResetEmailWindow = passwordResetEmailWindow;
        this.passwordResetMaxPerIp = passwordResetMaxPerIp;
        this.passwordResetIpWindow = passwordResetIpWindow;
    }

    public int loginMaxPerEmailIp() { return loginMaxPerEmailIp; }
    public int loginMaxPerIp() { return loginMaxPerIp; }
    public Duration loginWindow() { return loginWindow; }
    public int recoveryMaxPerEmail() { return recoveryMaxPerEmail; }
    public int recoveryMaxPerIp() { return recoveryMaxPerIp; }
    public Duration recoveryWindow() { return recoveryWindow; }
    public int twoFactorInvalidateAfter() { return twoFactorInvalidateAfter; }
    public int twoFactorBlockAfter() { return twoFactorBlockAfter; }
    public Duration twoFactorWindow() { return twoFactorWindow; }
    public Duration cleanupGrace() { return cleanupGrace; }
    public int signupMaxPerIp() { return signupMaxPerIp; }
    public Duration signupWindow() { return signupWindow; }
    public int passwordResetMaxFailuresPerEmail() { return passwordResetMaxFailuresPerEmail; }
    public Duration passwordResetEmailWindow() { return passwordResetEmailWindow; }
    public int passwordResetMaxPerIp() { return passwordResetMaxPerIp; }
    public Duration passwordResetIpWindow() { return passwordResetIpWindow; }
}
