package com.example.financas.investment.repository;

import com.example.financas.investment.domain.entity.InvestmentPosition;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** As consultas do usuario so devolvem posicoes ativas ({@code deletedAt} nulo). */
public interface InvestmentPositionRepository extends JpaRepository<InvestmentPosition, UUID> {

    Page<InvestmentPosition> findByUserIdAndDeletedAtIsNull(UUID userId, Pageable pageable);

    List<InvestmentPosition> findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(UUID userId);

    boolean existsByUserIdAndCodeAndDeletedAtIsNull(UUID userId, String code);

    /** Inclui as removidas: uma posicao que volta a aparecer e reativada em vez de duplicada. */
    List<InvestmentPosition> findByPluggyInvestmentIdIn(Collection<String> pluggyIds);

    List<InvestmentPosition> findByItemIdAndDeletedAtIsNull(UUID itemId);

    /** Codigos das carteiras ativas de todos os usuarios, sem dizer de quem sao. So no contexto de sistema. */
    @Query("select distinct p.type as type, p.subtype as subtype, p.code as code from InvestmentPosition p "
            + "where p.deletedAt is null and p.code is not null")
    List<HeldAsset> findHeldAssets();

    interface HeldAsset {
        String getType();

        String getSubtype();

        String getCode();
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update InvestmentPosition p set p.deletedAt = :now, p.updatedAt = :now "
            + "where p.itemId = :itemId and p.deletedAt is null")
    int softDeleteByItemId(@Param("itemId") UUID itemId, @Param("now") Instant now);

    /** Purga da conta: mantem a linha sem nada que a ligue a pessoa. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update InvestmentPosition p set p.userId = null, p.itemId = null, p.pluggyInvestmentId = null, "
            + "p.deletedAt = coalesce(p.deletedAt, :now), p.updatedAt = :now where p.userId = :userId")
    int anonymizeByUserId(@Param("userId") UUID userId, @Param("now") Instant now);
}
