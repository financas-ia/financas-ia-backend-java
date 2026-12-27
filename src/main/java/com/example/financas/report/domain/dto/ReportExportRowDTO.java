package com.example.financas.report.domain.dto;

import com.example.financas.pluggy.domain.entity.TransactionSource;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Lancamento de um mes para a planilha. {@code expense} indica que entra na despesa (senao, na receita);
 * {@code account} e {@code institution} sao nulos no lancamento manual.
 */
public record ReportExportRowDTO(
        OffsetDateTime date,
        boolean expense,
        String description,
        String category,
        String account,
        String institution,
        TransactionSource source,
        BigDecimal amount
) {
}
