package com.example.financas.category.repository;

import com.example.financas.category.domain.entity.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID>, JpaSpecificationExecutor<Category> {

    @Query("""
            SELECT COUNT(c) > 0 FROM Category c
            WHERE c.ownerId = :ownerId AND c.active = true AND LOWER(c.name) = LOWER(:name)
            AND (:excludeId IS NULL OR c.id <> :excludeId)
            """)
    boolean existsActiveName(@Param("ownerId") UUID ownerId, @Param("name") String name,
                             @Param("excludeId") UUID excludeId);

    @Query("""
            SELECT c FROM Category c
            WHERE LOWER(c.name) IN :names AND (c.ownerId IS NULL OR c.ownerId = :ownerId)
            """)
    List<Category> findVisibleByLowerNames(@Param("names") Collection<String> names, @Param("ownerId") UUID ownerId);

    /** Categorias ativas visiveis ao usuario (padrao + proprias), por nome. Em transacao curta de leitura. */
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    @Query("""
            SELECT c FROM Category c
            WHERE c.active = true AND (c.ownerId IS NULL OR c.ownerId = :ownerId)
            ORDER BY c.name ASC
            """)
    List<Category> findActiveVisible(@Param("ownerId") UUID ownerId);

    @org.springframework.data.jpa.repository.Modifying
    @Query("DELETE FROM Category c WHERE c.ownerId = :ownerId")
    int deleteAllByOwnerId(@Param("ownerId") UUID ownerId);
}
