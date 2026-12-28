package com.example.financas.report.repository;

import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.report.domain.dto.ReportExportRowDTO;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static com.example.financas.pluggy.repository.TransactionsRepository.COUNTS_AS_EXPENSE;
import static com.example.financas.pluggy.repository.TransactionsRepository.COUNTS_AS_INCOME;

public interface ExpenseReportExportRepository extends Repository<Transactions, UUID> {

    /**
     * Lancamentos do usuario em [start, end) que compoem a despesa ou a receita, por data e id; limite via
     * {@code Pageable}.
     */
    @Query("""
            SELECT new com.example.financas.report.domain.dto.ReportExportRowDTO(
             t.date,
             CASE WHEN """ + COUNTS_AS_EXPENSE + """
                 THEN true ELSE false END,
             t.description,
             c.name,
             a.name,
             i.institutionName,
             t.source,
             t.amount
            )
            FROM Transactions t
            LEFT JOIN t.account a
            LEFT JOIN a.item i
            LEFT JOIN t.categoryRef c
            WHERE t.user.id = :userId
            AND t.date >= :start
            AND t.date < :end
            AND (""" + COUNTS_AS_EXPENSE + " OR " + COUNTS_AS_INCOME + """
            )
            ORDER BY t.date ASC, t.id ASC
            """)
    List<ReportExportRowDTO> findExportRows(@Param("userId") UUID userId,
                                            @Param("start") OffsetDateTime start,
                                            @Param("end") OffsetDateTime end,
                                            Pageable pageable);
}
