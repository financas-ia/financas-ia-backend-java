package com.example.financas.investment.repository;

import com.example.financas.investment.domain.entity.MarketAsset;
import com.example.financas.investment.domain.enums.MarketAssetType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MarketAssetRepository extends JpaRepository<MarketAsset, String> {

    Optional<MarketAsset> findByCodeAndActiveTrue(String code);

    /** Ativos de uma empresa pela raiz do codigo (PETR: PETR3 e PETR4). */
    List<MarketAsset> findByCodeStartingWithAndTypeAndActiveTrue(String root, MarketAssetType type);

    /** {@code pattern}: ver {@code SearchText.likePattern}, que escapa os curingas com {@code !}. */
    @Query("select a from MarketAsset a where a.active = true and a.type in :types and a.searchText like :pattern escape '!'")
    Page<MarketAsset> search(@Param("pattern") String pattern, @Param("types") Collection<MarketAssetType> types, Pageable pageable);

    /**
     * Momento da ultima carga completa: ela deixa todos os ativos visiveis com o mesmo horario ou mais novo, e uma carga
     * parcial deixa parte deles com o horario antigo. Nulo: nenhuma carga completa ainda.
     */
    @Query("select min(a.syncedAt) from MarketAsset a where a.active = true")
    Instant findLastCompleteSync();
}
