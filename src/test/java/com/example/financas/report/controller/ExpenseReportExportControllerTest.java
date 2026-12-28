package com.example.financas.report.controller;

import com.example.financas.report.service.ExpenseReportExportService;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ExpenseReportExportControllerTest {

    @Mock
    private ExpenseReportExportService exportService;

    @InjectMocks
    private ExpenseReportExportController controller;

    private MockMvc mockMvc;
    private User user;

    @BeforeEach
    void setUp() {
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
    void export_validMonth_returnsCsvAttachment() throws Exception {
        byte[] csv = "\uFEFFData;Tipo\r\n".getBytes(StandardCharsets.UTF_8);
        when(exportService.export("2026-11", user))
                .thenReturn(new ExpenseReportExportService.ExportFile("gastos-e-ganhos-2026-11.csv", csv));

        mockMvc.perform(get("/reports/expenses/export").param("month", "2026-11"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/csv;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"gastos-e-ganhos-2026-11.csv\""))
                .andExpect(content().bytes(csv));
    }

    @Test
    void export_rejectedByService_returns400WithoutFile() throws Exception {
        when(exportService.export("2026-11", user)).thenThrow(new BadRequestException("acima do limite"));

        mockMvc.perform(get("/reports/expenses/export").param("month", "2026-11"))
                .andExpect(status().isBadRequest())
                .andExpect(header().doesNotExist(HttpHeaders.CONTENT_DISPOSITION));
    }

    @Test
    void export_rejectedWithCsvAccept_returns400InJson() throws Exception {
        when(exportService.export("2026-11", user)).thenThrow(new BadRequestException("acima do limite"));

        mockMvc.perform(get("/reports/expenses/export").param("month", "2026-11").accept("text/csv"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.message").value("acima do limite"));
    }
}
