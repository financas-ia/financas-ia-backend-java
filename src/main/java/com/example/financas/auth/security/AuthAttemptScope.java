package com.example.financas.auth.security;

public enum AuthAttemptScope {
    LOGIN_EMAIL_IP,
    LOGIN_IP,
    RECOVERY_EMAIL,
    RECOVERY_IP,
    TWO_FACTOR,
    ACCOUNT_PASSWORD,
    ACCOUNT_CODE_REQUEST,
    VERIFICATION_EMAIL,
    VERIFICATION_IP,
    SIGNUP_IP,
    PASSWORD_RESET_EMAIL,
    PASSWORD_RESET_IP
}
