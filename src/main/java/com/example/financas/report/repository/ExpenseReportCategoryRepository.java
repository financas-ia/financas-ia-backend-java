package com.example.financas.report.repository;

import com.example.financas.report.domain.entity.ExpenseReportCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

/** Toda consulta filtra pelo dono: no contexto de sistema o RLS nao filtra. */
public interface ExpenseReportCategoryRepository extends JpaRepository<ExpenseReportCategory, UUID> {

    List<ExpenseReportCategory> findByReportIdAndUserId(UUID reportId, UUID userId);

    /**
     * Apaga na hora (antes dos novos inserts, que so saem no flush seguinte), para a substituicao nao esbarrar na
     * unicidade por categoria.
     */
    @Modifying(flushAutomatically = true)
    @Query("delete from ExpenseReportCategory c where c.reportId = :reportId and c.userId = :userId")
    int deleteByReportIdAndUserId(@Param("reportId") UUID reportId, @Param("userId") UUID userId);

    @Modifying(flushAutomatically = true)
    @Query("delete from ExpenseReportCategory c where c.userId = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
