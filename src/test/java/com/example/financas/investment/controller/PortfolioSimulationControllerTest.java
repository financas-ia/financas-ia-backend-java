package com.example.financas.investment.controller;

import com.example.financas.investment.service.PortfolioSimulationService;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PortfolioSimulationControllerTest {

    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new PortfolioSimulationController(mock(PortfolioSimulationService.class)))
            .setControllerAdvice(new RestExceptionHandle())
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();

    @BeforeEach
    void login() {
        User user = new User();
        user.setId(UUID.randomUUID());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "{\"targets\":[{\"assetClass\":\"EQUITIES\",\"percent\":100}]}; 200",
            "{\"targets\":[]}; 400",
            "{\"targets\":[null]}; 400",
            "{\"targets\":[{\"assetClass\":\"EQUITIES\",\"percent\":101}]}; 400",
            "{\"targets\":[{\"assetClass\":\"EQUITIES\",\"percent\":-1}]}; 400",
            "{\"targets\":[{\"assetClass\":\"CRIPTO\",\"percent\":100}]}; 400",
            "{\"targets\":[{\"assetClass\":\"EQUITIES\",\"percent\":100}],\"totalAmount\":0}; 400"})
    void simulate_requestBody_isValidated(String body, int expected) throws Exception {
        mockMvc.perform(post("/investments/simulation").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().is(expected));
    }
}
