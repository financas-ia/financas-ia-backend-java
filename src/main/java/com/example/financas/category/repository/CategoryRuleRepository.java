package com.example.financas.category.repository;

import com.example.financas.category.domain.entity.CategoryRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface CategoryRuleRepository extends JpaRepository<CategoryRule, UUID> {

    Optional<CategoryRule> findByUserIdAndDescriptionKey(UUID userId, String descriptionKey);

    /**
     * Upsert atomico (a UNIQUE pode disputar em corrida): insere com hits=1 ou, no conflito, troca a categoria
     * pela ultima escolha e soma 1 em hits. Nativa, so roda no Postgres (coberta pelos testes IT).
     */
    @Modifying
    @Query(value = """
            INSERT INTO category_rule (id, user_id, description_key, category_id, hits, created_at, updated_at)
            VALUES (:id, :userId, :descriptionKey, :categoryId, 1, :now, :now)
            ON CONFLICT (user_id, description_key) DO UPDATE
            SET category_id = EXCLUDED.category_id, hits = category_rule.hits + 1, updated_at = EXCLUDED.updated_at
            """, nativeQuery = true)
    int upsert(@Param("id") UUID id, @Param("userId") UUID userId, @Param("descriptionKey") String descriptionKey,
               @Param("categoryId") UUID categoryId, @Param("now") Instant now);

    @Modifying
    @Query("DELETE FROM CategoryRule r WHERE r.userId = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
