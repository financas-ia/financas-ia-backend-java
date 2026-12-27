package com.example.financas.ia.controller;

import com.example.financas.ia.service.InvestmentRecommendationService;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.shared.exception.TooManyRequestsException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InvestmentRecommendationControllerTest {

    private final InvestmentRecommendationService service = mock(InvestmentRecommendationService.class);
    private final User user = new User();
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new InvestmentRecommendationController(service))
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

    @Test
    void recommend_success_returns201() throws Exception {
        mockMvc.perform(post("/ia/investments/recommendations")).andExpect(status().isCreated());
    }

    @Test
    void recommend_domainErrors_mapToTheContract() throws Exception {
        when(service.recommend(user.getId()))
                .thenThrow(new ConflictException("sem perfil"))
                .thenThrow(new TooManyRequestsException("limite", 60))
                .thenThrow(new ServiceUnavailableException("desligada"));

        mockMvc.perform(post("/ia/investments/recommendations")).andExpect(status().isConflict());
        mockMvc.perform(post("/ia/investments/recommendations")).andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"));
        mockMvc.perform(post("/ia/investments/recommendations")).andExpect(status().isServiceUnavailable());
    }
}
