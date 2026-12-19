package com.example.financas.user.repository;

import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID>, JpaSpecificationExecutor<User> {
    // Query declarada no repositorio nao ganha transacao sozinha. Chamada em SystemContext (autenticacao, unicidade,
    // jobs) precisa de uma: o contexto de RLS so e gravado no inicio da transacao; sem ela o RLS devolve zero linhas.
    @Transactional(readOnly = true)
    Optional<User> findByCpf(String cpf);
    @Transactional(readOnly = true)
    Optional<User> findByEmail(String email);
    @Transactional(readOnly = true)
    boolean existsByCpf(String cpf);
    @Transactional(readOnly = true)
    boolean existsByEmail(String email);

    @Transactional(readOnly = true)
    @Query("SELECT u FROM User u WHERE :lastId IS NULL OR u.id > :lastId ORDER BY u.id ASC")
    List<User> find(@Param("lastId") UUID lastId, Pageable pageable);

    @Transactional(readOnly = true)
    @Query("SELECT u.id FROM User u WHERE :lastId IS NULL OR u.id > :lastId ORDER BY u.id ASC")
    List<UUID> findAllIds(@Param("lastId") UUID lastId, Pageable pageable);
}
