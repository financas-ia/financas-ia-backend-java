package com.example.financas.user.repository;

import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID>, JpaSpecificationExecutor<User> {
    // Query declarada no repositorio nao ganha transacao sozinha. Chamada em SystemContext (autenticacao, unicidade,
    // jobs) precisa de uma: o contexto de RLS so e gravado no inicio da transacao; sem ela o RLS devolve zero linhas.
    // As consultas por e-mail/CPF olham so usuarios NAO excluidos: a unicidade e parcial (V13) e uma conta excluida
    // pode dividir o e-mail/CPF com uma conta nova.
    @Transactional(readOnly = true)
    @Query("SELECT u FROM User u WHERE u.cpf = :cpf AND u.deletedAt IS NULL")
    Optional<User> findByCpf(@Param("cpf") String cpf);

    @Transactional(readOnly = true)
    @Query("SELECT u FROM User u WHERE u.email = :email AND u.deletedAt IS NULL")
    Optional<User> findByEmail(@Param("email") String email);

    @Transactional(readOnly = true)
    @Query("SELECT COUNT(u) > 0 FROM User u WHERE u.cpf = :cpf AND u.deletedAt IS NULL")
    boolean existsByCpf(@Param("cpf") String cpf);

    @Transactional(readOnly = true)
    @Query("SELECT COUNT(u) > 0 FROM User u WHERE u.email = :email AND u.deletedAt IS NULL")
    boolean existsByEmail(@Param("email") String email);

    /** Contas em carencia (exclusao pedida, ainda reativaveis) com o e-mail; a mais recente primeiro. */
    @Transactional(readOnly = true)
    @Query("SELECT u FROM User u WHERE u.email = :email AND u.deletedAt IS NOT NULL AND u.anonymizedAt IS NULL "
            + "AND u.purgeAfter > :now ORDER BY u.deletedAt DESC")
    List<User> findReactivableByEmail(@Param("email") String email, @Param("now") Instant now);

    /** Ids de contas com a carencia vencida e ainda nao anonimizadas (keyset por id). */
    @Transactional(readOnly = true)
    @Query("SELECT u.id FROM User u WHERE u.deletedAt IS NOT NULL AND u.anonymizedAt IS NULL AND u.purgeAfter <= :now "
            + "AND (:lastId IS NULL OR u.id > :lastId) ORDER BY u.id ASC")
    List<UUID> findPurgeableIds(@Param("now") Instant now, @Param("lastId") UUID lastId, Pageable pageable);

    /** UPDATE direto (nao mexe em updated_at). Roda dentro da transacao de login, verify-2fa ou refresh. */
    @Transactional
    @Modifying
    @Query("UPDATE User u SET u.lastLoginAt = :now WHERE u.id = :id")
    int updateLastLoginAt(@Param("id") UUID id, @Param("now") Instant now);

    // Estatisticas do painel admin (#133): contas em exclusao nao entram.
    long countByDeletedAtIsNull();

    long countByDeletedAtIsNullAndLastLoginAtGreaterThanEqual(Instant since);

    // Jobs de budget: so usuarios nao excluidos.
    @Transactional(readOnly = true)
    @Query("SELECT u FROM User u WHERE u.deletedAt IS NULL AND (:lastId IS NULL OR u.id > :lastId) ORDER BY u.id ASC")
    List<User> find(@Param("lastId") UUID lastId, Pageable pageable);

    @Transactional(readOnly = true)
    @Query("SELECT u.id FROM User u WHERE u.deletedAt IS NULL AND (:lastId IS NULL OR u.id > :lastId) ORDER BY u.id ASC")
    List<UUID> findAllIds(@Param("lastId") UUID lastId, Pageable pageable);
}
