package com.example.financas.auth.domain.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record VerifyEmailDTO(@NotBlank @Size(max = 100) String token) {
}
