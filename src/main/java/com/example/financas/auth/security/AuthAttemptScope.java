package com.example.financas.auth.security;

public enum AuthAttemptScope {
    LOGIN_EMAIL_IP,
    LOGIN_IP,
    RECOVERY_EMAIL,
    RECOVERY_IP,
    TWO_FACTOR,
    ACCOUNT_PASSWORD,
    ACCOUNT_CODE_REQUEST
}
