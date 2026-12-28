package com.example.financas.investment.controller;

import com.example.financas.investment.client.MarketCatalogProvider;
import com.example.financas.investment.domain.dto.AssetHistoryDTO;
import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.enums.MarketAssetType;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.investment.repository.MarketAssetRepository;
import com.example.financas.investment.service.AssetHistoryService;
import com.example.financas.investment.service.MarketAssetService;
import com.example.financas.investment.service.MarketCatalogService;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Rotas com o service real e repositorios simulados. */
class MarketAssetControllerTest {

    private static final String URL = "/investments/market/assets";
    private static final Instant SYNC = Instant.parse("2026-03-10T22:30:05Z");

    private final MarketAssetRepository assets = mock(MarketAssetRepository.class);
    private final InvestmentPositionRepository positions = mock(InvestmentPositionRepository.class);
    private final AssetHistoryService history = mock(AssetHistoryService.class);
    private final MarketCatalogProvider provider = mock(MarketCatalogProvider.class);
    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new MarketAssetController(new MarketAssetService(assets, positions,
                    mock(MarketCatalogService.class), provider, mock(PlatformTransactionManager.class)), history))
            .setControllerAdvice(new RestExceptionHandle())
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();

    private static MarketAsset asset() {
        return new MarketAsset("PETR4", "Petrobras", "PETR4 PETROBRAS", MarketAssetType.STOCK, null,
                new BigDecimal("41.14"), new BigDecimal("0.24"), true, SYNC, null);
    }

    @BeforeEach
    void setUp() {
        User user = new User();
        user.setId(UUID.randomUUID());
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
        when(provider.source()).thenReturn("brapi.dev");
        when(assets.search(anyString(), any(), any())).thenReturn(new PageImpl<>(List.of(asset()), PageRequest.of(0, 20), 1));
        when(assets.findByCodeAndActiveTrue("PETR4")).thenReturn(Optional.of(asset()));
        when(assets.findLastCompleteSync()).thenReturn(SYNC);
    }

    @AfterEach
    void logout() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void list_defaults_returnsTheContractFields() throws Exception {
        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].code").value("PETR4"))
                .andExpect(jsonPath("$.content[0].name").value("Petrobras"))
                .andExpect(jsonPath("$.content[0].type").value("STOCK"))
                .andExpect(jsonPath("$.content[0].sector").value((Object) null))
                .andExpect(jsonPath("$.content[0].price").value(41.14))
                .andExpect(jsonPath("$.content[0].changePercent").value(0.24))
                .andExpect(jsonPath("$.content[0].length()").value(6))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.syncedAt").value("2026-03-10T22:30:05Z"))
                .andExpect(jsonPath("$.source").value("brapi.dev"))
                .andExpect(jsonPath("$.disclaimer").value("Informação educativa. Não é recomendação de compra ou venda."))
                .andExpect(jsonPath("$.length()").value(8));
    }

    @Test
    void list_sortParameter_isIgnored() throws Exception {
        mockMvc.perform(get(URL).param("sort", "price,desc")).andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(assets).search(anyString(), any(), pageable.capture());
        assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by("code"));
    }

    @Test
    void list_emptyType_meansNoFilter() throws Exception {
        mockMvc.perform(get(URL).param("type", "")).andExpect(status().isOk());

        verify(assets).search("%%", List.of(MarketAssetType.values()), PageRequest.of(0, 20, Sort.by("code")));
    }

    @ParameterizedTest
    @CsvSource({"size,0", "size,51", "size,abc", "page,-1", "page,10001", "page,99999999999", "type,CRYPTO", "type,stock"})
    void list_invalidParameter_isBadRequest(String name, String value) throws Exception {
        mockMvc.perform(get(URL).param(name, value)).andExpect(status().isBadRequest());

        verifyNoInteractions(assets);
    }

    @ParameterizedTest
    @CsvSource({"60,200", "61,400"})
    void list_searchLength_isLimited(int length, int expected) throws Exception {
        mockMvc.perform(get(URL).param("search", "a".repeat(length))).andExpect(status().is(expected));
    }

    @Test
    void detail_lowerCaseCode_returnsTheContractFields() throws Exception {
        mockMvc.perform(get(URL + "/petr4"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("PETR4"))
                .andExpect(jsonPath("$.name").value("Petrobras"))
                .andExpect(jsonPath("$.type").value("STOCK"))
                .andExpect(jsonPath("$.sector").value((Object) null))
                .andExpect(jsonPath("$.price").value(41.14))
                .andExpect(jsonPath("$.changePercent").value(0.24))
                .andExpect(jsonPath("$.syncedAt").value("2026-03-10T22:30:05Z"))
                .andExpect(jsonPath("$.typeDescription").value(MarketAssetType.STOCK.description()))
                .andExpect(jsonPath("$.typeRisks").value(MarketAssetType.STOCK.risks()))
                .andExpect(jsonPath("$.owned").value(false))
                .andExpect(jsonPath("$.source").value("brapi.dev"))
                .andExpect(jsonPath("$.disclaimer").exists())
                .andExpect(jsonPath("$.length()").value(12));
    }

    @Test
    void detail_unknownAsset_isNotFound() throws Exception {
        mockMvc.perform(get(URL + "/XXXX3")).andExpect(status().isNotFound());
    }

    @Test
    void history_returnsPointsAndNotFound() throws Exception {
        when(history.history("PETR4")).thenReturn(new AssetHistoryDTO("PETR4", AssetHistoryDTO.Status.READY,
                List.of(new AssetHistoryDTO.Point(LocalDate.of(2026, 3, 9), new BigDecimal("9.01"))), SYNC, "brapi.dev"));
        when(history.history("XXXX3")).thenThrow(new NotFoundException("Ativo não encontrado"));

        mockMvc.perform(get(URL + "/PETR4/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("PETR4"))
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.points[0].date").value("2026-03-09"))
                .andExpect(jsonPath("$.points[0].close").value(9.01))
                .andExpect(jsonPath("$.fetchedAt").value("2026-03-10T22:30:05Z"))
                .andExpect(jsonPath("$.source").value("brapi.dev"));
        mockMvc.perform(get(URL + "/XXXX3/history")).andExpect(status().isNotFound());
    }
}
