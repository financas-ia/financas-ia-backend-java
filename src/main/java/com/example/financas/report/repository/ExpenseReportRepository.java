package com.example.financas.report.repository;

import com.example.financas.report.domain.entity.ExpenseReport;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Toda consulta filtra pelo dono: no contexto de sistema o RLS nao filtra. */
public interface ExpenseReportRepository extends JpaRepository<ExpenseReport, UUID> {

    Optional<ExpenseReport> findByUserIdAndReferenceMonth(UUID userId, LocalDate referenceMonth);

    /** Trava a linha ate o fim da transacao, para que duas substituicoes do mesmo mes nao se misturem. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ExpenseReport r where r.userId = :userId and r.referenceMonth = :month")
    Optional<ExpenseReport> findForUpdate(@Param("userId") UUID userId, @Param("month") LocalDate month);

    /** Fechamentos a partir do mes dado, travados para revisao. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from ExpenseReport r where r.userId = :userId and r.referenceMonth >= :from "
            + "order by r.referenceMonth")
    List<ExpenseReport> findForReview(@Param("userId") UUID userId, @Param("from") LocalDate from);

    boolean existsByUserIdAndReferenceMonth(UUID userId, LocalDate referenceMonth);

    Page<ExpenseReport> findByUserIdOrderByReferenceMonthDesc(UUID userId, Pageable pageable);

    @Modifying(flushAutomatically = true)
    @Query("delete from ExpenseReport r where r.userId = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
