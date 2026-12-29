package com.example.financas.category.repository;

import com.example.financas.category.domain.dto.AutoCategoryRuleDTO;
import com.example.financas.category.domain.entity.CategoryRule;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CategoryRuleRepository extends JpaRepository<CategoryRule, UUID> {

    Optional<CategoryRule> findByUserIdAndDescriptionKey(UUID userId, String descriptionKey);

    /** As regras das descricoes informadas, em uma unica consulta. */
    List<CategoryRule> findByUserIdAndDescriptionKeyIn(UUID userId, Collection<String> descriptionKeys);

    /** A regra da descricao, bloqueada ate o fim da transacao para decidir e gravar sem corrida. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM CategoryRule r WHERE r.userId = :userId AND r.descriptionKey = :descriptionKey")
    Optional<CategoryRule> lockByUserIdAndDescriptionKey(@Param("userId") UUID userId,
                                                         @Param("descriptionKey") String descriptionKey);

    /**
     * Cria a sugestao (hits=1) se ainda nao ha regra para a descricao. Devolve 0 quando ja existe, inclusive se criada
     * por uma transacao concorrente, que entao ja esta confirmada e pode ser bloqueada. Nativa, so roda no Postgres.
     */
    @Modifying
    @Query(value = """
            INSERT INTO category_rule (id, user_id, description_key, category_id, hits, created_at, updated_at)
            VALUES (:id, :userId, :descriptionKey, :categoryId, 1, :now, :now)
            ON CONFLICT (user_id, description_key) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") UUID id, @Param("userId") UUID userId,
                       @Param("descriptionKey") String descriptionKey, @Param("categoryId") UUID categoryId,
                       @Param("now") Instant now);

    /** Regras automaticas dos donos informados, so com categoria ativa e visivel ao dono. */
    @Query("""
            SELECT new com.example.financas.category.domain.dto.AutoCategoryRuleDTO(
             r.userId, r.descriptionKey, r.autoType, c.id, c.kind)
            FROM CategoryRule r, Category c
            WHERE c.id = r.categoryId
            AND r.userId IN :userIds
            AND r.autoType IS NOT NULL
            AND c.active = true
            AND (c.ownerId IS NULL OR c.ownerId = r.userId)
            """)
    List<AutoCategoryRuleDTO> findAutomaticByUserIds(@Param("userIds") Collection<UUID> userIds);

    Page<CategoryRule> findByUserId(UUID userId, Pageable pageable);

    Page<CategoryRule> findByUserIdAndAutoTypeIsNotNull(UUID userId, Pageable pageable);

    Page<CategoryRule> findByUserIdAndAutoTypeIsNull(UUID userId, Pageable pageable);

    @Modifying
    @Query("DELETE FROM CategoryRule r WHERE r.id = :id AND r.userId = :userId")
    int deleteByIdAndUserId(@Param("id") UUID id, @Param("userId") UUID userId);

    @Modifying
    @Query("DELETE FROM CategoryRule r WHERE r.userId = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
