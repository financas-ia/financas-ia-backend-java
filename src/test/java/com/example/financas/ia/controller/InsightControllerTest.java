package com.example.financas.ia.controller;

import com.example.financas.ia.domain.IaSource;
import com.example.financas.ia.domain.dto.InsightResponseDTO;
import com.example.financas.ia.service.InsightService;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.shared.exception.TooManyRequestsException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InsightControllerTest {

    @Mock
    private InsightService insightService;
    @InjectMocks
    private InsightController controller;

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
                .setCustomArgumentResolvers(userResolver, new PageableHandlerMethodArgumentResolver())
                .build();
    }

    private InsightResponseDTO dto() {
        return new InsightResponseDTO(UUID.randomUUID(), "11/2026", "Texto", IaSource.ON_DEMAND,
                Instant.parse("2026-12-02T10:00:00Z"));
    }

    @Test
    void list_ownerWithInsights_returnsPageFilteredByAuthenticatedUser() throws Exception {
        when(insightService.list(eq(user.getId()), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(dto()), org.springframework.data.domain.PageRequest.of(0, 12), 1));

        mockMvc.perform(get("/ia/insights"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].monthYear").value("11/2026"))
                .andExpect(jsonPath("$.content[0].insight").value("Texto"))
                .andExpect(jsonPath("$.content[0].source").value("ON_DEMAND"));

        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(insightService).list(eq(user.getId()), page.capture());
        assertEquals(12, page.getValue().getPageSize());
        assertEquals(Sort.Direction.DESC, page.getValue().getSort().getOrderFor("createdAt").getDirection());
    }

    @Test
    void generate_available_returns201WithInsight() throws Exception {
        when(insightService.generateOnDemand(user.getId())).thenReturn(dto());

        mockMvc.perform(post("/ia/insights"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.monthYear").value("11/2026"))
                .andExpect(jsonPath("$.insight").value("Texto"));
    }

    @Test
    void generate_monthAlreadyHasInsight_returns409() throws Exception {
        when(insightService.generateOnDemand(user.getId())).thenThrow(new ConflictException("O insight de 11/2026 já existe"));

        mockMvc.perform(post("/ia/insights")).andExpect(status().isConflict());
    }

    @Test
    void generate_limitExceeded_returns429WithRetryAfter() throws Exception {
        when(insightService.generateOnDemand(user.getId())).thenThrow(new TooManyRequestsException("limite", 3600));

        mockMvc.perform(post("/ia/insights"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "3600"));
    }

    @Test
    void generate_geminiFails_returns503() throws Exception {
        when(insightService.generateOnDemand(user.getId())).thenThrow(new ServiceUnavailableException("indisponível"));

        mockMvc.perform(post("/ia/insights")).andExpect(status().isServiceUnavailable());
    }
}
