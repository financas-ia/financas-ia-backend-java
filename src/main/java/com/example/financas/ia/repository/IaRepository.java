package com.example.financas.ia.repository;

import com.example.financas.ia.domain.Ia;
import com.example.financas.ia.domain.IaSource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface IaRepository extends JpaRepository<Ia, UUID> {

    Optional<Ia> findByUserIdAndMonthYear(UUID userId, String monthYear);

    boolean existsByUserIdAndMonthYear(UUID userId, String monthYear);

    Page<Ia> findByUserId(UUID userId, Pageable pageable);

    long countByUserIdAndMonthYearAndSource(UUID userId, String monthYear, IaSource source);

    /** Geracoes de uma origem criadas em [from, to): base do limite sob demanda por mes de calendario. */
    long countByUserIdAndSourceAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
            UUID userId, IaSource source, Instant from, Instant to);

    @Modifying
    @Query("DELETE FROM Ia i WHERE i.user.id = :userId")
    int deleteByUserId(@Param("userId") UUID userId);
}
