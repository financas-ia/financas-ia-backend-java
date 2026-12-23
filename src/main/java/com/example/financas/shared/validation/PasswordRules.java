package com.example.financas.shared.validation;

/** Regra unica de senha nova (cadastro, troca e redefinicao). O login nao valida a regra. */
public final class PasswordRules {

    public static final String REGEXP = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d)[\\x21-\\x7E]{8,72}$";

    public static final String MESSAGE = "A senha deve ter de 8 a 72 caracteres ASCII imprimiveis (simbolos permitidos, "
            + "sem espacos), com pelo menos uma letra maiuscula, uma minuscula e um numero";

    private PasswordRules() {
    }
}
