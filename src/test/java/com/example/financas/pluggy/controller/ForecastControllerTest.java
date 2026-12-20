package com.example.financas.pluggy.controller;

import com.example.financas.pluggy.domain.dto.ForecastResponseDTO;
import com.example.financas.pluggy.service.forecast.ForecastService;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.MethodParameter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ForecastControllerTest {

    @Mock
    private ForecastService forecastService;

    @InjectMocks
    private ForecastController controller;

    private MockMvc mockMvc;
    private User user;

    @BeforeEach
    void setup() {
        MockitoAnnotations.openMocks(this);
        user = new User();
        user.setId(UUID.randomUUID());
        HandlerMethodArgumentResolver userResolver = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                return User.class.equals(parameter.getParameterType());
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                          NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                return user;
            }
        };
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new RestExceptionHandle())
                .setCustomArgumentResolvers(userResolver)
                .build();
    }

    @Test
    void getForecast_withHistory_returnsOkWithAuthenticatedUserId() throws Exception {
        UUID cat = UUID.randomUUID();
        when(forecastService.findForUser(user.getId(), "2026-12")).thenReturn(new ForecastResponseDTO(
                "2026-12", new BigDecimal("300.00"),
                List.of(new ForecastResponseDTO.CategoryForecast(cat, "Food", new BigDecimal("120.00"))), false));

        mockMvc.perform(get("/forecast").param("month", "2026-12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(300.00))
                .andExpect(jsonPath("$.insufficientData").value(false))
                .andExpect(jsonPath("$.categories[0].categoryName").value("Food"));
        verify(forecastService).findForUser(user.getId(), "2026-12");
    }

    @Test
    void getForecast_insufficientData_returnsOkWithNullTotal() throws Exception {
        when(forecastService.findForUser(user.getId(), null)).thenReturn(ForecastResponseDTO.empty("2026-12"));

        mockMvc.perform(get("/forecast"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").doesNotExist())
                .andExpect(jsonPath("$.insufficientData").value(true));
    }

    @Test
    void getForecast_invalidMonth_returnsBadRequest() throws Exception {
        when(forecastService.findForUser(user.getId(), "2026-13")).thenThrow(new BadRequestException("Mes invalido"));

        mockMvc.perform(get("/forecast").param("month", "2026-13"))
                .andExpect(status().isBadRequest());
    }
}
