package com.example.financas.category.repository;

import com.example.financas.category.domain.entity.Category;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface CategoryRepository extends JpaRepository<Category, UUID>, JpaSpecificationExecutor<Category> {

    @Query("""
            SELECT COUNT(c) > 0 FROM Category c
            WHERE c.ownerId = :ownerId AND c.active = true AND LOWER(c.name) = LOWER(:name)
            AND (:excludeId IS NULL OR c.id <> :excludeId)
            """)
    boolean existsActiveName(@Param("ownerId") UUID ownerId, @Param("name") String name,
                             @Param("excludeId") UUID excludeId);

    @org.springframework.data.jpa.repository.Modifying
    @Query("DELETE FROM Category c WHERE c.ownerId = :ownerId")
    int deleteAllByOwnerId(@Param("ownerId") UUID ownerId);
}
