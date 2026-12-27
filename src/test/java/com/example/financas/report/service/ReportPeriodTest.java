package com.example.financas.report.service;

import com.example.financas.shared.exception.dto.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReportPeriodTest {

    /** 1o de dezembro em UTC, ainda 30 de novembro em Sao Paulo. */
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-01T02:59:59Z"), ZoneOffset.UTC);

    @Test
    void parse_absentMonth_usesCurrentMonthInSaoPaulo() {
        assertThat(ReportPeriod.parse(null, clock).month()).isEqualTo(YearMonth.of(2026, 11));
        assertThat(ReportPeriod.parse(" ", clock).current()).isTrue();
    }

    @Test
    void parse_pastMonth_returnsSaoPauloBounds() {
        ReportPeriod period = ReportPeriod.parse("2026-10", clock);

        assertThat(period.start().toInstant()).isEqualTo(Instant.parse("2026-10-01T03:00:00Z"));
        assertThat(period.end().toInstant()).isEqualTo(Instant.parse("2026-11-01T03:00:00Z"));
        assertThat(period.current()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-13", "11/2026", "abc", "1999-12", "2026-12"})
    void parse_invalidMonth_throwsBadRequest(String month) {
        assertThatThrownBy(() -> ReportPeriod.parse(month, clock)).isInstanceOf(BadRequestException.class);
    }
}
