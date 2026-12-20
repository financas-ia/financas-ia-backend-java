package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AccountRepository extends JpaRepository<AccountEntity, UUID> {
    Optional<AccountEntity> findByPluggyAccountId(String pluggyAccountId);
    List<AccountEntity> findByItem(Item item);
    @Query("SELECT t FROM AccountEntity t WHERE t.pluggyAccountId IN :ids")
    List<AccountEntity> findByIds(@Param("ids") List<String> ids);

    @Query(value = "SELECT t FROM AccountEntity t WHERE t.item.user.id = :id",
            countQuery = "SELECT COUNT(t) FROM AccountEntity t WHERE t.item.user.id = :id")
    Page<AccountEntity> findByUser(@Param("id") UUID id, Pageable pageable);
}
