package com.example.financas.ia.controller;

import com.example.financas.ia.domain.dto.ChatActionDTO;
import com.example.financas.ia.domain.dto.ChatResponseDTO;
import com.example.financas.ia.service.ChatService;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ChatControllerTest {

    @Mock
    private ChatService chatService;
    @InjectMocks
    private ChatController controller;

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

    private org.springframework.test.web.servlet.ResultActions send(String body) throws Exception {
        return mockMvc.perform(post("/ia/chat").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void chat_validMessage_returnsOkWithReply() throws Exception {
        when(chatService.chat("quanto gastei?", user)).thenReturn(new ChatResponseDTO("Você gastou R$ 10,00"));

        send("{\"message\":\"quanto gastei?\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Você gastou R$ 10,00"))
                .andExpect(jsonPath("$.action").doesNotHaveJsonPath());
    }

    @Test
    void chat_withReviewAction_returnsTypeAndCount() throws Exception {
        when(chatService.chat("organize outros", user))
                .thenReturn(new ChatResponseDTO("ok", ChatActionDTO.reviewUncategorized(12)));

        send("{\"message\":\"organize outros\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("ok"))
                .andExpect(jsonPath("$.action.type").value("REVIEW_UNCATEGORIZED"))
                .andExpect(jsonPath("$.action.count").value(12));
    }

    @Test
    void chat_conversationIdInBody_isIgnored() throws Exception {
        when(chatService.chat(eq("oi"), eq(user))).thenReturn(new ChatResponseDTO("ola"));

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
        mockMvc.perform(delete("/ia/chat")).andExpect(status().isNoContent());

        verify(chatService).clearHistory(user);
    }

    @Test
    void clearHistory_withoutHistory_returns204() throws Exception {
        mockMvc.perform(delete("/ia/chat")).andExpect(status().isNoContent());
        mockMvc.perform(delete("/ia/chat")).andExpect(status().isNoContent());
    }
}
