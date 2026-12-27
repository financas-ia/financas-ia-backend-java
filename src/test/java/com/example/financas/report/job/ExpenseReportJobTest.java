package com.example.financas.report.job;

import com.example.financas.report.service.ExpenseReportClosingService;
import com.example.financas.user.repository.UserRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExpenseReportJobTest {

    private static final ExpenseReportClosingService.ReviewResult NOTHING =
            new ExpenseReportClosingService.ReviewResult(0, 0);

    @Mock
    private UserRepository userRepository;
    @Mock
    private ExpenseReportClosingService closingService;

    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(userRepository.findAllIds(isNull(), any(Pageable.class)))
                .thenReturn(List.of(first, second));
        org.mockito.Mockito.lenient().when(userRepository.findAllIds(org.mockito.ArgumentMatchers.eq(second),
                any(Pageable.class))).thenReturn(List.of());
    }

    private ExpenseReportJob job(String now, int days) {
        return new ExpenseReportJob(userRepository, closingService,
                Clock.fixed(Instant.parse(now), ZoneOffset.UTC), new SimpleMeterRegistry(), days, 500);
    }

    private void run(String now, YearMonth monthToClose, YearMonth reviewFrom) {
        when(closingService.closeAndReview(any(), any(), any())).thenReturn(NOTHING);

        job(now, 60).closeAndReview();

        verify(closingService).closeAndReview(first, monthToClose, reviewFrom);
        verify(closingService).closeAndReview(second, monthToClose, reviewFrom);
    }

    @Test
    void closeAndReview_dayFourInSaoPaulo_doesNotCloseThePreviousMonth() {
        // 2026-12-05T02:00Z ainda e dia 4 em Sao Paulo
        run("2026-12-05T02:00:00Z", null, YearMonth.of(2026, 10));
    }

    @Test
    void closeAndReview_january_closesDecemberOfThePreviousYear() {
        run("2027-01-05T08:00:00Z", YearMonth.of(2026, 12), YearMonth.of(2026, 11));
    }

    @Test
    void constructor_nonPositiveBatchSize_isRejected() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new ExpenseReportJob(userRepository, closingService, Clock.systemUTC(),
                        new SimpleMeterRegistry(), 60, 0));
    }

    @Test
    void closeAndReview_dayFive_closesThePreviousMonth() {
        run("2026-12-05T08:00:00Z", YearMonth.of(2026, 11), YearMonth.of(2026, 10));
    }

    @Test
    void closeAndReview_sixtiethDayAfterMonthEnd_stillReviewsThatMonth() {
        // 31/10 + 60 dias = 30/12
        run("2026-12-30T08:00:00Z", YearMonth.of(2026, 11), YearMonth.of(2026, 10));
    }

    @Test
    void closeAndReview_dayAfterAdjustmentPeriod_leavesThatMonthOut() {
        run("2026-12-31T08:00:00Z", YearMonth.of(2026, 11), YearMonth.of(2026, 11));
    }

    @Test
    void closeAndReview_oneUserFails_processesTheOthers() {
        when(closingService.closeAndReview(org.mockito.ArgumentMatchers.eq(first), any(), any()))
                .thenThrow(new IllegalStateException("falhou"));
        when(closingService.closeAndReview(org.mockito.ArgumentMatchers.eq(second), any(), any()))
                .thenReturn(NOTHING);

        job("2026-12-05T08:00:00Z", 60).closeAndReview();

        verify(closingService).closeAndReview(second, YearMonth.of(2026, 11), YearMonth.of(2026, 10));
    }

    @Test
    void constructor_nonPositiveAdjustmentDays_isRejected() {
        assertThrows(IllegalArgumentException.class, () -> job("2026-12-05T08:00:00Z", 0));
    }
}
