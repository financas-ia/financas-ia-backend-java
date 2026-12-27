package com.example.financas.pluggy.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.pluggy.domain.dto.AccountResponseDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.service.AccountService;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

class AccountControllerTest {

    @Mock
    private AccountService accountService;

    @InjectMocks
    private AccountController accountController;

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

        mockMvc = MockMvcBuilders.standaloneSetup(accountController)
                .setControllerAdvice(new RestExceptionHandle())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver(), userResolver)
                .build();
    }

    @Test
    void findMyAccounts_authenticatedUser_returnsOk() throws Exception {
        AccountEntity accountEntity = new AccountEntity();
        accountEntity.setId(UUID.randomUUID());
        accountEntity.setPluggyAccountId("pluggy123");
        accountEntity.setType("Corrente");
        accountEntity.setSubtype("Pessoal");
        accountEntity.setNumber("12345-6");
        accountEntity.setBalance(new BigDecimal("1000.00"));
        accountEntity.setCurrencyCode("BRL");
        accountEntity.setName("Conta Principal");
        Item item = new Item();
        item.setInstitutionName("Banco Exemplo");
        item.setInstitutionImageUrl("http://img/banco.png");
        item.setId(UUID.randomUUID());
        item.setPluggyItemId("pluggy-item-123");
        accountEntity.setItem(item);

        when(accountService.findMyAccounts(any(User.class), any()))
                .thenReturn(new PageImpl<>(List.of(new AccountResponseDTO(accountEntity)), org.springframework.data.domain.PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/account"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].pluggyAcountId").value("pluggy123"))
                .andExpect(jsonPath("$.content[0].number").value("12345-6"))
                .andExpect(jsonPath("$.content[0].type").value("Corrente"))
                .andExpect(jsonPath("$.content[0].balance").value(1000.0))
                .andExpect(jsonPath("$.content[0].institutionName").value("Banco Exemplo"))
                .andExpect(jsonPath("$.content[0].institutionImageUrl").value("http://img/banco.png"))
                .andExpect(jsonPath("$.content[0].id").value(accountEntity.getId().toString()))
                .andExpect(jsonPath("$.content[0].subtype").value("Pessoal"))
                .andExpect(jsonPath("$.content[0].currencyCode").value("BRL"))
                .andExpect(jsonPath("$.content[0].name").value("Conta Principal"))
                .andExpect(jsonPath("$.content[0].itemId").value(item.getId().toString()))
                .andExpect(jsonPath("$.content[0].active").value(true));
    }

    @Test
    void findMyAccounts_inactiveAccount_isListedAsInactive() throws Exception {
        Item item = new Item();
        item.setId(UUID.randomUUID());
        AccountEntity accountEntity = new AccountEntity();
        accountEntity.setId(UUID.randomUUID());
        accountEntity.setItem(item);
        accountEntity.setActive(false);

        when(accountService.findMyAccounts(any(User.class), any()))
                .thenReturn(new PageImpl<>(List.of(new AccountResponseDTO(accountEntity)),
                        org.springframework.data.domain.PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/account"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(accountEntity.getId().toString()))
                .andExpect(jsonPath("$.content[0].itemId").value(item.getId().toString()))
                .andExpect(jsonPath("$.content[0].active").value(false));
    }

    @Test
    void findMyAccounts_userIdParam_isIgnored() throws Exception {
        when(accountService.findMyAccounts(any(User.class), any())).thenReturn(new PageImpl<>(List.of(), org.springframework.data.domain.PageRequest.of(0, 10), 0));

        mockMvc.perform(get("/account").param("userId", UUID.randomUUID().toString()))
                .andExpect(status().isOk());

        verify(accountService).findMyAccounts(org.mockito.ArgumentMatchers.eq(user), any());
    }

    @Test
    void findMyAccounts_invalidSort_returnsBadRequest() throws Exception {
        when(accountService.findMyAccounts(any(User.class), any()))
                .thenThrow(new BadRequestException("Ordenacao invalida: item"));

        mockMvc.perform(get("/account").param("sort", "item"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void findByUserId_otherUsersId_returnsNotFound() throws Exception {
        mockMvc.perform(get("/account/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound());

        verify(accountService, never()).findMyAccounts(any(), any());
    }
}
