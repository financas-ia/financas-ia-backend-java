package com.example.financas.investment.controller;

import com.example.financas.investment.domain.dto.AssetHistoryDTO;
import com.example.financas.investment.domain.dto.MarketAssetDetailDTO;
import com.example.financas.investment.domain.dto.MarketAssetPageDTO;
import com.example.financas.investment.domain.enums.MarketAssetType;
import com.example.financas.investment.service.AssetHistoryService;
import com.example.financas.investment.service.MarketAssetService;
import com.example.financas.user.domain.entity.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/investments/market/assets")
@Tag(name = "Explorar ativos", description = "Ações, FIIs, ETFs e BDRs da B3: busca e informação, sem recomendação")
public class MarketAssetController {

    /** Muito acima do tamanho do catalogo, e impede que o deslocamento da consulta estoure um inteiro. */
    private static final int MAX_PAGE = 10_000;

    private final MarketAssetService assetService;
    private final AssetHistoryService historyService;

    public MarketAssetController(MarketAssetService assetService, AssetHistoryService historyService) {
        this.assetService = assetService;
        this.historyService = historyService;
    }

    @GetMapping
    @Operation(summary = "Busca ativos da B3",
            description = "Procura em qualquer parte do código ou do nome, sem diferenciar acento ou maiúscula. A ordem é sempre "
                    + "pelo código. syncedAt é o momento da última consulta completa à fonte; nulo indica que o catálogo ainda "
                    + "não foi carregado")
    @ApiResponse(responseCode = "200", description = "Ativos retornados")
    @ApiResponse(responseCode = "400", description = "Parâmetro inválido")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    public ResponseEntity<MarketAssetPageDTO> list(@RequestParam(required = false) @Size(max = 60) String search,
                                                   @RequestParam(required = false) MarketAssetType type,
                                                   @RequestParam(defaultValue = "0") @Min(0) @Max(MAX_PAGE) int page,
                                                   @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return ResponseEntity.ok(assetService.list(search, type, page, size));
    }

    @GetMapping("/{code}")
    @Operation(summary = "Detalha um ativo",
            description = "Preço gravado, explicação e riscos do tipo e se a pessoa já tem o ativo na carteira. O código é aceito "
                    + "em minúsculas")
    @ApiResponse(responseCode = "200", description = "Ativo retornado")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "404", description = "Ativo não encontrado")
    public ResponseEntity<MarketAssetDetailDTO> detail(@PathVariable String code, @AuthenticationPrincipal User user) {
        return ResponseEntity.ok(assetService.detail(code, user.getId()));
    }

    @GetMapping("/{code}/history")
    @Operation(summary = "Histórico de preços de um ativo",
            description = "Fechamentos diários dos últimos 3 meses. PENDING indica que a busca está em andamento: consulte de novo "
                    + "em alguns segundos. UNAVAILABLE indica que não há pontos nem como buscá-los agora")
    @ApiResponse(responseCode = "200", description = "Histórico retornado")
    @ApiResponse(responseCode = "401", description = "Usuário não autenticado")
    @ApiResponse(responseCode = "404", description = "Ativo não encontrado")
    public ResponseEntity<AssetHistoryDTO> history(@PathVariable String code) {
        return ResponseEntity.ok(historyService.history(code));
    }
}
