package com.example.financas.report.service;

import com.example.financas.shared.exception.dto.BadRequestException;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

/** Mes de um relatorio e o intervalo [start, end) dele em America/Sao_Paulo. */
public record ReportPeriod(YearMonth month, OffsetDateTime start, OffsetDateTime end, boolean current) {

    public static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final YearMonth FIRST_MONTH = YearMonth.of(2000, 1);

    /** Mes no formato yyyy-MM; ausente ou em branco significa o mes atual. Malformado, anterior a 2000-01 ou futuro: 400. */
    public static ReportPeriod parse(String month, Clock clock) {
        YearMonth currentMonth = YearMonth.now(clock.withZone(SAO_PAULO));
        YearMonth target = currentMonth;
        if (month != null && !month.isBlank()) {
            try {
                target = YearMonth.parse(month.trim());
            } catch (DateTimeParseException e) {
                throw new BadRequestException("month deve estar no formato yyyy-MM");
            }
        }
        if (target.isBefore(FIRST_MONTH) || target.isAfter(currentMonth)) {
            throw new BadRequestException("month deve estar entre 2000-01 e o mês atual");
        }
        return new ReportPeriod(target, startOf(target), startOf(target.plusMonths(1)), target.equals(currentMonth));
    }

    private static OffsetDateTime startOf(YearMonth month) {
        return month.atDay(1).atStartOfDay(SAO_PAULO).toOffsetDateTime();
    }
}
