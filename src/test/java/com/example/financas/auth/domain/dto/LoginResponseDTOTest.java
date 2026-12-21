package com.example.financas.auth.domain.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class LoginResponseDTOTest {

    @Test
    void serialize_loginResponse_keepsLegacyAcessTokenJsonName() throws Exception {
        JsonNode json = new ObjectMapper().readTree(
                new ObjectMapper().writeValueAsString(new LoginResponseDTO("acc", "ref")));

        // "acessToken" (grafia antiga) e contrato com o front (D7): nao renomear no JSON.
        assertEquals("acc", json.get("acessToken").asText());
        assertEquals("ref", json.get("refreshToken").asText());
        assertFalse(json.has("accessToken"));
    }
}
