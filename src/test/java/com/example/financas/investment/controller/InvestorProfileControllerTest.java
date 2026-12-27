package com.example.financas.investment.controller;

import com.example.financas.investment.service.InvestorProfileService;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InvestorProfileControllerTest {

    private static final String VALID = "{\"objective\":\"GROWTH\",\"horizon\":\"LONG\",\"lossReaction\":\"HOLD\","
            + "\"experience\":\"SOME\",\"capacity\":\"LOW\",\"emergencyReserve\":true}";

    private final InvestorProfileService service = mock(InvestorProfileService.class);
    private final User user = new User();
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new InvestorProfileController(service))
            .setControllerAdvice(new RestExceptionHandle())
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();

    @BeforeEach
    void login() {
        user.setId(UUID.randomUUID());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    private void save(String body, int expected) throws Exception {
        mockMvc.perform(put("/investments/profile").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected));
    }

    @Test
    void save_validAnswers_returns200ForOwnUser() throws Exception {
        save(VALID, 200);

        verify(service).save(eq(user.getId()), any());
    }

    @Test
    void save_missingOrUnknownAnswer_returns400() throws Exception {
        save(VALID.replace("\"emergencyReserve\":true", "\"emergencyReserve\":null"), 400);
        save(VALID.replace("GROWTH", "FICAR_RICO"), 400);

        verify(service, never()).save(any(), any());
    }

    @Test
    void get_notAnswered_returns404() throws Exception {
        when(service.get(user.getId())).thenThrow(new NotFoundException("nao respondido"));

        mockMvc.perform(get("/investments/profile")).andExpect(status().isNotFound());
    }
}
