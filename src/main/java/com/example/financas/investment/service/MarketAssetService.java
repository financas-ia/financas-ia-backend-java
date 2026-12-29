package com.example.financas.investment.service;

import com.example.financas.investment.client.MarketCatalogProvider;
import com.example.financas.investment.domain.dto.Disclaimer;
import com.example.financas.investment.domain.dto.MarketAssetDetailDTO;
import com.example.financas.investment.domain.dto.MarketAssetPageDTO;
import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.enums.MarketAssetType;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.investment.repository.MarketAssetRepository;
import com.example.financas.shared.exception.NotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Busca e pagina dos ativos da B3. Le so o banco: a atualizacao do catalogo roda em segundo plano, fora da transacao. */
@Service
public class MarketAssetService {

    /** Sempre pelo codigo: ordenar por preco ou variacao seria uma forma de recomendar. */
    private static final Sort BY_CODE = Sort.by("code");

    private final MarketAssetRepository assetRepository;
    private final InvestmentPositionRepository positionRepository;
    private final MarketCatalogService catalogService;
    private final MarketCatalogProvider provider;
    private final TransactionTemplate readOnly;

    public MarketAssetService(MarketAssetRepository assetRepository, InvestmentPositionRepository positionRepository,
                              MarketCatalogService catalogService, MarketCatalogProvider provider,
                              PlatformTransactionManager transactionManager) {
        this.assetRepository = assetRepository;
        this.positionRepository = positionRepository;
        this.catalogService = catalogService;
        this.provider = provider;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
    }

    /** {@code search} e {@code type} nulos: sem filtro. */
    public MarketAssetPageDTO list(String search, MarketAssetType type, int page, int size) {
        List<MarketAssetType> types = type == null ? List.of(MarketAssetType.values()) : List.of(type);
        String pattern = SearchText.likePattern(search);
        MarketAssetPageDTO result = Objects.requireNonNull(readOnly.execute(status -> {
            Page<MarketAsset> assets = assetRepository.search(pattern, types, PageRequest.of(page, size, BY_CODE));
            return new MarketAssetPageDTO(assets.stream().map(MarketAssetPageDTO.Item::new).toList(), page, size,
                    assets.getTotalElements(), assets.getTotalPages(), assetRepository.findLastCompleteSync(),
                    provider.source(), Disclaimer.MARKET);
        }));
        catalogService.refreshIfStale(result.syncedAt());
        return result;
    }

    public MarketAssetDetailDTO detail(String rawCode, UUID userId) {
        String code = B3Ticker.normalize(rawCode);
        Detail result = Objects.requireNonNull(readOnly.execute(status -> new Detail(
                assetRepository.findByCodeAndActiveTrue(code).map(asset -> new MarketAssetDetailDTO(asset,
                        positionRepository.existsByUserIdAndCodeAndDeletedAtIsNull(userId, code), provider.source())),
                assetRepository.findLastCompleteSync())));
        // Antes do 404: com o catalogo vazio, abrir um ativo tambem dispara a primeira carga.
        catalogService.refreshIfStale(result.lastSync());
        return result.asset().orElseThrow(() -> new NotFoundException("Ativo não encontrado"));
    }

    private record Detail(Optional<MarketAssetDetailDTO> asset, Instant lastSync) {
    }
}
