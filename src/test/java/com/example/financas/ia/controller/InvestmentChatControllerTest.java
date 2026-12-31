package com.example.financas.ia.controller;

import com.example.financas.ia.domain.dto.CitedAssetDTO;
import com.example.financas.ia.domain.dto.InvestmentChatResponseDTO;
import com.example.financas.ia.service.InvestmentChatService;
import com.example.financas.investment.domain.dto.AssetHistoryDTO;
import com.example.financas.investment.domain.dto.MentionedAssetsDTO;
import com.example.financas.investment.domain.enums.MarketAssetType;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.shared.exception.ServiceUnavailableException;
import com.example.financas.shared.exception.TooManyRequestsException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InvestmentChatControllerTest {

    @Mock
    private InvestmentChatService chatService;
    @InjectMocks
    private InvestmentChatController controller;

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

    private static InvestmentChatResponseDTO response(String reply) {
        return new InvestmentChatResponseDTO(reply, List.of());
    }

    private org.springframework.test.web.servlet.ResultActions send(String body) throws Exception {
        return mockMvc.perform(post("/ia/investments/chat").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void chat_validMessage_returnsOkWithReply() throws Exception {
        when(chatService.chat("o que é CDB?", user)).thenReturn(response("É um título emitido por bancos"));

        send("{\"message\":\"o que é CDB?\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("É um título emitido por bancos"))
                .andExpect(content().string("{\"reply\":\"É um título emitido por bancos\"}"));
    }

    @Test
    void chat_citedAssets_returnsThemWithNullFieldsAndNoInternalOnes() throws Exception {
        CitedAssetDTO petr4 = new CitedAssetDTO("PETR4", "Petroleo Brasileiro SA Pfd", MarketAssetType.STOCK, null,
                new BigDecimal("41.63"), null, Instant.parse("2026-12-28T21:00:00Z"), false, "brapi.dev",
                MentionedAssetsDTO.History.empty(AssetHistoryDTO.Status.PENDING, "brapi.dev"));
        when(chatService.chat("PETR4", user)).thenReturn(new InvestmentChatResponseDTO("ok", List.of(petr4)));

        send("{\"message\":\"PETR4\"}")
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"reply":"ok","assets":[{"code":"PETR4","name":"Petroleo Brasileiro SA Pfd","type":"STOCK",
                        "sector":null,"price":41.63,"changePercent":null,"consultedAt":"2026-12-28T21:00:00Z",
                        "priceOutdated":false,"source":"brapi.dev","history":{"status":"PENDING","first":null,
                        "last":null,"periodChange":null,"monthChange":null,"min":null,"max":null,"outdated":false,
                        "source":"brapi.dev"}}]}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void chat_conversationIdInBody_isIgnored() throws Exception {
        when(chatService.chat(eq("oi"), eq(user))).thenReturn(response("ola"));

        send("{\"message\":\"oi\",\"conversationId\":\"user:outro\"}")
                .andExpect(status().isOk());
        verify(chatService).chat("oi", user);
    }

    @Test
    void chat_blankMessage_returns400() throws Exception {
        send("{\"message\":\"  \"}").andExpect(status().isBadRequest());

        verify(chatService, never()).chat(any(), any());
    }

    @Test
    void chat_messageTooLong_returns400() throws Exception {
        send("{\"message\":\"" + "a".repeat(1001) + "\"}").andExpect(status().isBadRequest());
    }

    @Test
    void chat_serviceRejectsLength_returns400() throws Exception {
        when(chatService.chat(any(), any())).thenThrow(new BadRequestException("grande"));

        send("{\"message\":\"oi\"}").andExpect(status().isBadRequest());
    }

    @Test
    void chat_rateLimited_returns429WithRetryAfter() throws Exception {
        when(chatService.chat(any(), any())).thenThrow(new TooManyRequestsException("limite", 120));

        send("{\"message\":\"oi\"}")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "120"));
    }

    @Test
    void chat_providerUnavailable_returns503Generic() throws Exception {
        when(chatService.chat(any(), any())).thenThrow(new ServiceUnavailableException("segredo do provedor"));

        send("{\"message\":\"oi\"}")
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Assistente indisponível no momento"));
    }

    @Test
    void clearHistory_authenticatedUser_returns204AndClearsOwnHistory() throws Exception {
        mockMvc.perform(delete("/ia/investments/chat")).andExpect(status().isNoContent());

        verify(chatService).clearHistory(user);
    }

    @Test
    void clearHistory_withoutHistory_returns204() throws Exception {
        mockMvc.perform(delete("/ia/investments/chat")).andExpect(status().isNoContent());
        mockMvc.perform(delete("/ia/investments/chat")).andExpect(status().isNoContent());
    }
}
