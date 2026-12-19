package com.example.financas.shared.exception.dto;

import org.springframework.http.HttpStatus;

import java.util.List;

public record RestValidationErrorMessage(HttpStatus status, String message, List<FieldErrorDTO> errors) {
}
