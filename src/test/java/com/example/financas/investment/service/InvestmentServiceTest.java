package com.example.financas.investment.service;

import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InvestmentServiceTest {

    private final InvestmentPositionRepository repository = mock(InvestmentPositionRepository.class);
    private final InvestmentService service = new InvestmentService(repository);
    private final UUID user = UUID.randomUUID();

    private static InvestmentPosition position(String type, String balance, String syncedAt) {
        InvestmentPosition p = new InvestmentPosition();
        p.setType(type);
        p.setName("x");
        p.setBalance(new BigDecimal(balance));
        p.setSyncedAt(Instant.parse(syncedAt));
        return p;
    }

    @Test
    void summary_positions_groupsByTypeWithPercent() {
        when(repository.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(user)).thenReturn(List.of(
                position("FIXED_INCOME", "500.00", "2026-03-01T00:00:00Z"),
                position("EQUITY", "250.00", "2026-03-02T00:00:00Z"),
                position("FIXED_INCOME", "250.00", "2026-03-01T00:00:00Z")));

        var summary = service.summary(user);

        assertThat(summary.total()).isEqualTo("1000.00");
        assertThat(summary.updatedAt()).isEqualTo("2026-03-02T00:00:00Z");
        assertThat(summary.byType()).extracting(t -> t.type() + "=" + t.amount() + "/" + t.percent())
                .containsExactly("FIXED_INCOME=750.00/75.00", "EQUITY=250.00/25.00");
    }

    @Test
    void summary_emptyPortfolio_returnsZero() {
        when(repository.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(user)).thenReturn(List.of());

        var summary = service.summary(user);

        assertThat(summary.total()).isEqualTo("0.00");
        assertThat(summary.updatedAt()).isNull();
        assertThat(summary.byType()).isEmpty();
    }

    @Test
    void list_clientSort_isReplacedByFixedOrder() {
        when(repository.findByUserIdAndDeletedAtIsNull(eq(user), any())).thenReturn(Page.empty());

        service.list(user, PageRequest.of(1, 5, Sort.by("userId")));

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findByUserIdAndDeletedAtIsNull(eq(user), pageable.capture());
        assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by(Sort.Order.desc("balance"), Sort.Order.asc("id")));
        assertThat(pageable.getValue().getPageNumber()).isEqualTo(1);
    }
}
