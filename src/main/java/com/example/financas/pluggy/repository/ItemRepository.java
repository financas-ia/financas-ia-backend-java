package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.Item;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ItemRepository extends JpaRepository<Item, UUID> {
    // Query derivada nao ganha transacao sozinha. O passo 1 do webhook chama em SystemContext e precisa de uma:
    // o contexto de RLS so e gravado no inicio da transacao; sem ela o RLS devolve zero linhas.
    @Transactional(readOnly = true)
    Optional<Item> findByPluggyItemId(String id);

    @Transactional(readOnly = true)
    @Query(value = "SELECT i FROM Item i WHERE i.user.id = :userId",
            countQuery = "SELECT COUNT(i) FROM Item i WHERE i.user.id = :userId")
    Page<Item> findByUserId(@Param("userId") UUID userId, Pageable pageable);

    @Transactional(readOnly = true)
    @Query("SELECT i FROM Item i WHERE i.id = :id AND i.user.id = :userId")
    Optional<Item> findByIdAndUserId(@Param("id") UUID id, @Param("userId") UUID userId);

    @Transactional(readOnly = true)
    @Query("SELECT i.id FROM Item i WHERE i.user.id = :userId AND i.disconnectedAt IS NULL AND i.disconnectPendingAt IS NULL")
    List<UUID> findActiveIdsByUserId(@Param("userId") UUID userId);

    /** Ids dos itens com desconexao pendente e tentativas restantes (uso do job, em SystemContext). */
    @Transactional(readOnly = true)
    @Query("SELECT i.id FROM Item i WHERE i.disconnectedAt IS NULL AND i.disconnectPendingAt IS NOT NULL "
            + "AND i.disconnectAttempts < :maxAttempts ORDER BY i.disconnectPendingAt")
    List<UUID> findPendingDisconnectIds(@Param("maxAttempts") int maxAttempts, Pageable pageable);

    /** Dono bloqueado pelo ADMIN: a sincronizacao fica suspensa. */
    @Transactional(readOnly = true)
    @Query("SELECT COUNT(i) > 0 FROM Item i WHERE i.pluggyItemId = :pluggyItemId "
            + "AND i.user.status = com.example.financas.user.domain.enums.UserStatus.BLOCKED")
    boolean isOwnerBlocked(@Param("pluggyItemId") String pluggyItemId);

    // Purga da conta (apaga o item depois de contas e transacoes).
    @Modifying
    @Query("DELETE FROM Item i WHERE i.user.id = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);

}
