package com.example.financas.user.repository;

import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID>, JpaSpecificationExecutor<User> {
    Optional<User> findByCpf(String cpf);
    Optional<User> findByEmail(String email);
    boolean existsByCpf(String cpf);
    boolean existsByEmail(String email);
    @Query("SELECT u FROM User u WHERE :lastId IS NULL OR u.id > :lastId ORDER BY u.id ASC")
    List<User> find(@Param("lastId") UUID lastId, Pageable pageable);

    @Query("SELECT u.id FROM User u WHERE :lastId IS NULL OR u.id > :lastId ORDER BY u.id ASC")
    List<UUID> findAllIds(@Param("lastId") UUID lastId, Pageable pageable);
}
