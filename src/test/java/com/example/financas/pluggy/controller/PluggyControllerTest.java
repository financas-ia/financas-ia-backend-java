package com.example.financas.pluggy.controller;

import ai.pluggy.client.PluggyApiService;
import ai.pluggy.client.PluggyClient;
import ai.pluggy.client.request.CreateConnectTokenRequest;
import ai.pluggy.client.response.ConnectTokenResponse;
import com.example.financas.pluggy.domain.dto.SaveItemDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.service.PluggyService;
import com.example.financas.user.domain.entity.User;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import retrofit2.Call;
import retrofit2.Response;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PluggyControllerTest {

    @Mock
    private PluggyClient pluggyClient;

    @Mock
    private PluggyService pluggyService;

    @Mock
    private com.example.financas.pluggy.service.PluggyItemService itemService;

    @Mock
    private com.example.financas.pluggy.service.PluggyWebhookService webhookService;

    private PluggyController pluggyController;

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;
    private User mockUser; // Usuário padrão para injetar nos testes

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        pluggyController = new PluggyController(pluggyClient, pluggyService, itemService, webhookService,
                "https://example.test/pluggy/webhook", "segredo-de-teste");

        // 1. Criamos um usuário válido com ID preenchido
        mockUser = new User();
        mockUser.setId(UUID.randomUUID());

        // 2. Criamos um resolver fake para o Spring injetar este user no controller durante os testes
        HandlerMethodArgumentResolver userArgumentResolver = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter parameter) {
                // Se o parâmetro do controller for do tipo User ou anotado com @AuthenticationPrincipal
                return parameter.getParameterType().isAssignableFrom(User.class);
            }

            @Override
            public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                          NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                return mockUser; // Injeta sempre nosso mockUser com ID preenchido
            }
        };

        // 3. Registramos o resolver no MockMvc
        mockMvc = MockMvcBuilders.standaloneSetup(pluggyController)
                .setCustomArgumentResolvers(new org.springframework.data.web.PageableHandlerMethodArgumentResolver(), userArgumentResolver)
                .setControllerAdvice(new com.example.financas.shared.exception.RestExceptionHandle())
                .build();

        objectMapper = new ObjectMapper();
    }

    @Test
    void getConnectToken_Success() throws Exception {
        PluggyApiService apiServiceMock = mock(PluggyApiService.class);
        ConnectTokenResponse tokenResponse = mock(ConnectTokenResponse.class);
        when(tokenResponse.getAccessToken()).thenReturn("token");

        Call<ConnectTokenResponse> callMock = mock(Call.class);

        when(pluggyClient.service()).thenReturn(apiServiceMock);
        when(apiServiceMock.createConnectToken(any(CreateConnectTokenRequest.class))).thenReturn(callMock);
        when(callMock.execute()).thenReturn(Response.success(tokenResponse));

        mockMvc.perform(get("/pluggy/connect-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("token"));
    }

    @Test
    void getConnectToken_webhookUrlVazia_enviaRequestSemWebhook() throws Exception {
        PluggyController semWebhook = new PluggyController(pluggyClient, pluggyService, itemService, webhookService, "", "segredo-de-teste");
        MockMvc mvc = MockMvcBuilders.standaloneSetup(semWebhook)
                .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                    @Override
                    public boolean supportsParameter(MethodParameter parameter) {
                        return parameter.getParameterType().isAssignableFrom(User.class);
                    }

                    @Override
                    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                                  NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                        return mockUser;
                    }
                })
                .build();
        PluggyApiService apiServiceMock = mock(PluggyApiService.class);
        ConnectTokenResponse tokenResponse = mock(ConnectTokenResponse.class);
        when(tokenResponse.getAccessToken()).thenReturn("token");
        Call<ConnectTokenResponse> callMock = mock(Call.class);
        when(pluggyClient.service()).thenReturn(apiServiceMock);
        when(apiServiceMock.createConnectToken(any(CreateConnectTokenRequest.class))).thenReturn(callMock);
        when(callMock.execute()).thenReturn(Response.success(tokenResponse));

        mvc.perform(get("/pluggy/connect-token")).andExpect(status().isOk());

        org.mockito.ArgumentCaptor<CreateConnectTokenRequest> captor =
                org.mockito.ArgumentCaptor.forClass(CreateConnectTokenRequest.class);
        verify(apiServiceMock).createConnectToken(captor.capture());
        // Sem webhook configurado, nenhum campo do request carrega a URL nem o segredo.
        for (java.lang.reflect.Field campo : CreateConnectTokenRequest.class.getDeclaredFields()) {
            campo.setAccessible(true);
            Object valor = campo.get(captor.getValue());
            if (valor instanceof String texto) {
                org.junit.jupiter.api.Assertions.assertFalse(texto.contains("token=") || texto.contains("segredo-de-teste"),
                        "campo " + campo.getName() + " nao deveria carregar webhook");
            }
        }
    }

    @Test
    void getConnectToken_Error() throws Exception {
        PluggyApiService apiServiceMock = mock(PluggyApiService.class);
        Call<ConnectTokenResponse> callMock = mock(Call.class);

        when(pluggyClient.service()).thenReturn(apiServiceMock);
        when(apiServiceMock.createConnectToken(any(CreateConnectTokenRequest.class))).thenReturn(callMock);
        when(callMock.execute()).thenThrow(new IOException("Connection error"));

        mockMvc.perform(get("/pluggy/connect-token"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("Servico de Open Finance indisponivel no momento"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Connection error"))));
    }

    @Test
    void saveItem_Success() throws Exception {
        SaveItemDTO saveItemDTO = new SaveItemDTO("itemId");

        doNothing().when(pluggyService).startAccount(any(SaveItemDTO.class), any(User.class));

        mockMvc.perform(post("/pluggy/save-item")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(saveItemDTO)))
                .andExpect(status().isOk());
    }

    @Test
    void saveItem_Error() throws Exception {
        SaveItemDTO saveItemDTO = new SaveItemDTO("itemId");

        doThrow(new RuntimeException("Error saving item")).when(pluggyService).startAccount(any(SaveItemDTO.class), any(User.class));

        mockMvc.perform(post("/pluggy/save-item")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(saveItemDTO)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Internal server error"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Error saving item"))));
    }

    @Test
    void saveItem_badRequestException_returns400() throws Exception {
        doThrow(new com.example.financas.shared.exception.dto.BadRequestException("Invalid item"))
                .when(pluggyService).startAccount(any(SaveItemDTO.class), any(User.class));

        mockMvc.perform(post("/pluggy/save-item")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SaveItemDTO("itemId"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid item"));
    }

    @Test
    void saveItem_notFoundException_returns404() throws Exception {
        doThrow(new com.example.financas.shared.exception.NotFoundException("Item not found"))
                .when(pluggyService).startAccount(any(SaveItemDTO.class), any(User.class));

        mockMvc.perform(post("/pluggy/save-item")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SaveItemDTO("itemId"))))
                .andExpect(status().isNotFound());
    }

    @Test
    void saveItem_forbiddenException_returns403() throws Exception {
        doThrow(new com.example.financas.shared.exception.ForbiddenException("Acess denied"))
                .when(pluggyService).startAccount(any(SaveItemDTO.class), any(User.class));

        mockMvc.perform(post("/pluggy/save-item")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SaveItemDTO("itemId"))))
                .andExpect(status().isForbidden());
    }

    private static final String WEBHOOK_BODY = "{\"eventId\":\"e-1\",\"event\":\"item/updated\",\"itemId\":\"i-1\"}";

    @Test
    void update_InvalidToken() throws Exception {
        mockMvc.perform(post("/pluggy/webhook")
                        .param("token", "errado")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(WEBHOOK_BODY))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(webhookService);
    }

    @Test
    void update_semToken_401() throws Exception {
        mockMvc.perform(post("/pluggy/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(WEBHOOK_BODY))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(webhookService);
    }

    @Test
    void update_Success() throws Exception {
        mockMvc.perform(post("/pluggy/webhook")
                        .param("token", "segredo-de-teste")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(WEBHOOK_BODY))
                .andExpect(status().isOk());

        verify(webhookService).receive(any(com.example.financas.pluggy.domain.dto.PluggyWebhookRequest.class));
    }

    @Test
    void update_transactionsDeleted_leContaEIds() throws Exception {
        mockMvc.perform(post("/pluggy/webhook")
                        .param("token", "segredo-de-teste")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"event\":\"transactions/deleted\",\"eventId\":\"e-1\",\"itemId\":\"i-1\","
                                + "\"accountId\":\"a-1\",\"transactionIds\":[\"t-1\",\"t-2\"]}"))
                .andExpect(status().isOk());

        verify(webhookService).receive(new com.example.financas.pluggy.domain.dto.PluggyWebhookRequest(
                "e-1", "transactions/deleted", "i-1", "a-1", java.util.List.of("t-1", "t-2")));
    }

    @Test
    void update_semEvent_400() throws Exception {
        mockMvc.perform(post("/pluggy/webhook")
                        .param("token", "segredo-de-teste")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemId\":\"i-1\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(webhookService);
    }

    @Test
    void update_Error() throws Exception {
        doThrow(new RuntimeException("Error updating")).when(webhookService)
                .receive(any(com.example.financas.pluggy.domain.dto.PluggyWebhookRequest.class));

        mockMvc.perform(post("/pluggy/webhook")
                        .param("token", "segredo-de-teste")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(WEBHOOK_BODY))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Internal server error"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Error updating"))));
    }

    @Test
    void listItems_ok_returnsPage() throws Exception {
        var dto = new com.example.financas.pluggy.domain.dto.ItemResponseDTO(UUID.randomUUID(), "UPDATED", "Banco", "http://img", null, null);
        when(itemService.list(eq(mockUser), any())).thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(dto), org.springframework.data.domain.PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/pluggy/items"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].institutionName").value("Banco"));
    }

    @Test
    void disconnectItem_ok_returns204() throws Exception {
        UUID id = UUID.randomUUID();
        mockMvc.perform(delete("/pluggy/items/" + id)).andExpect(status().isNoContent());
        verify(itemService).disconnect(id, mockUser.getId());
    }

    @Test
    void disconnectItem_alheio_returns404() throws Exception {
        UUID id = UUID.randomUUID();
        doThrow(new com.example.financas.shared.exception.NotFoundException("Item nao encontrado"))
                .when(itemService).disconnect(id, mockUser.getId());
        mockMvc.perform(delete("/pluggy/items/" + id)).andExpect(status().isNotFound());
    }

    @Test
    void syncItem_repetido_returns429ComRetryAfter() throws Exception {
        UUID id = UUID.randomUUID();
        when(itemService.sync(id, mockUser.getId()))
                .thenThrow(new com.example.financas.shared.exception.TooManyRequestsException("recente", 120));
        mockMvc.perform(post("/pluggy/items/" + id + "/sync"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "120"));
    }

    @Test
    void reconnectItem_itemAtivo_returnsTokenAndPluggyItemId() throws Exception {
        java.util.UUID id = java.util.UUID.randomUUID();
        when(itemService.reconnectToken(id, mockUser))
                .thenReturn(new com.example.financas.pluggy.domain.dto.ReconnectItemResponseDTO("tok-1", "pl-1"));
        mockMvc.perform(post("/pluggy/items/" + id + "/reconnect"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("tok-1"))
                .andExpect(jsonPath("$.pluggyItemId").value("pl-1"));
    }

    @Test
    void reconnectItem_desconectado_returns409() throws Exception {
        java.util.UUID id = java.util.UUID.randomUUID();
        when(itemService.reconnectToken(id, mockUser))
                .thenThrow(new com.example.financas.shared.exception.ConflictException("Item desconectado"));
        mockMvc.perform(post("/pluggy/items/" + id + "/reconnect")).andExpect(status().isConflict());
    }

    @Test
    void reconnectItem_alheio_returns404() throws Exception {
        UUID id = UUID.randomUUID();
        when(itemService.reconnectToken(id, mockUser))
                .thenThrow(new com.example.financas.shared.exception.NotFoundException("Item nao encontrado"));
        mockMvc.perform(post("/pluggy/items/" + id + "/reconnect")).andExpect(status().isNotFound());
    }
}
