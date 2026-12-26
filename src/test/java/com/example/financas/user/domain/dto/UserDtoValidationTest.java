package com.example.financas.user.domain.dto;

import com.example.financas.auth.domain.dto.ChangePasswordDTO;
import com.example.financas.auth.domain.dto.ResetPasswordDTO;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserDtoValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private CreateUserDTO create(String password) {
        return new CreateUserDTO("a@b.com", "529.982.247-25", "Ana", password, LocalDate.of(1990, 1, 1), "11999999999");
    }

    @Test
    void createUser_passwordWithSymbols_isValid() {
        assertTrue(validator.validate(create("Senha#123!")).isEmpty());
    }

    @Test
    void createUser_passwordLongerThan72_isInvalid() {
        assertEquals(1, validator.validate(create("Aa1" + "x".repeat(70))).size());
    }

    @Test
    void createUser_passwordWithoutUppercase_isInvalid() {
        assertEquals(1, validator.validate(create("senha1234")).size());
    }

    @Test
    void passwordChangeAndReset_withoutUppercase_areInvalid() {
        assertEquals(1, validator.validate(new ChangePasswordDTO("antiga", "senha1234", null)).size());
        assertEquals(1, validator.validate(new ResetPasswordDTO("a@x.com", "123456", "senha1234")).size());
        assertTrue(validator.validate(new ResetPasswordDTO("a@x.com", "123456", "Senha1234")).isEmpty());
    }

    @Test
    void createUser_passwordWithoutDigit_isInvalid() {
        assertEquals(1, validator.validate(create("SomenteLetras!")).size());
    }

    @Test
    void updateUser_invalidFields_areRejected() {
        assertEquals(1, validator.validate(new UpdateUserDTO("x", null, null, null)).size());
        assertEquals(1, validator.validate(new UpdateUserDTO(null, " ", null, null)).size());
        assertEquals(1, validator.validate(new UpdateUserDTO(null, null, LocalDate.now().plusDays(1), null)).size());
        assertEquals(1, validator.validate(new UpdateUserDTO(null, null, null, "12")).size());
        assertTrue(validator.validate(new UpdateUserDTO(null, null, null, null)).isEmpty());
    }
}
