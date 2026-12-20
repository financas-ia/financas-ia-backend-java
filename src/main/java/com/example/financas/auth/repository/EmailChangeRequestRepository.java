package com.example.financas.auth.repository;

import com.example.financas.auth.domain.entity.EmailChangeRequest;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Todos os metodos exigem transacao ativa (RLS): o service chama dentro de {@code TransactionTemplate}. */
public interface EmailChangeRequestRepository extends JpaRepository<EmailChangeRequest, UUID> {

    List<EmailChangeRequest> findByUserAndValidTrue(User user);

    /** Purga da conta: o pedido guarda o novo e-mail (PII). */
    @Modifying(flushAutomatically = true)
    @Query("delete from EmailChangeRequest r where r.user.id = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);

    /** Consome o pedido de forma atomica: so uma requisicao concorrente recebe 1. */
    @Modifying(flushAutomatically = true)
    @Query("update EmailChangeRequest r set r.valid = false, r.updatedAt = :now where r.id = :id and r.valid = true")
    int consume(@Param("id") UUID id, @Param("now") Instant now);
}
