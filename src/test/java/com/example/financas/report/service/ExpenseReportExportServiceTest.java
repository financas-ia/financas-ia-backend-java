package com.example.financas.report.service;

import com.example.financas.pluggy.domain.entity.TransactionSource;
import com.example.financas.report.domain.dto.ReportExportRowDTO;
import com.example.financas.report.repository.ExpenseReportExportRepository;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExpenseReportExportServiceTest {

    private static final String HEADER = "\uFEFFData;Tipo;Descrição;Categoria;Conta;Instituição;Origem;Valor\r\n";

    @Mock
    private ExpenseReportExportRepository repository;

    private ExpenseReportExportService service;
    private User user;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-15T12:00:00Z"), ZoneOffset.UTC);
        service = new ExpenseReportExportService(repository, clock, 2);
        user = new User();
        user.setId(UUID.randomUUID());
    }

    private static ReportExportRowDTO row(boolean expense, String amount, TransactionSource source,
                                          String account, String institution) {
        return new ReportExportRowDTO(OffsetDateTime.parse("2026-12-01T02:59:59Z"), expense, "Mercado", "Compras",
                account, institution, source, new BigDecimal(amount));
    }

    private void returning(ReportExportRowDTO... rows) {
        when(repository.findExportRows(eq(user.getId()), any(), any(), any())).thenReturn(List.of(rows));
    }

    private static String text(ExpenseReportExportService.ExportFile file) {
        return new String(file.content(), StandardCharsets.UTF_8);
    }

    @Test
    void constructor_invalidMaxRows_fails() {
        for (int invalid : new int[]{-1, 0, Integer.MAX_VALUE}) {
            assertThatThrownBy(() -> new ExpenseReportExportService(repository, Clock.systemUTC(), invalid))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void export_withRows_writesHeaderAndFormattedLines() {
        returning(row(true, "-10", TransactionSource.PLUGGY, "Conta", "Banco"),
                row(true, "10.00", TransactionSource.PLUGGY, "Cartão", "Banco"));

        ExpenseReportExportService.ExportFile file = service.export("2026-11", user);

        assertThat(file.filename()).isEqualTo("gastos-e-ganhos-2026-11.csv");
        assertThat(text(file)).isEqualTo(HEADER
                + "30/11/2026;Gasto;\"Mercado\";\"Compras\";\"Conta\";\"Banco\";Open Finance;-10,00\r\n"
                + "30/11/2026;Gasto;\"Mercado\";\"Compras\";\"Cartão\";\"Banco\";Open Finance;10,00\r\n");
    }

    @Test
    void export_manualIncome_leavesAccountAndInstitutionEmpty() {
        returning(row(false, "50.00", TransactionSource.MANUAL, null, null));

        assertThat(text(service.export("2026-11", user)))
                .isEqualTo(HEADER + "30/11/2026;Ganho;\"Mercado\";\"Compras\";;;Manual;50,00\r\n");
    }

    @Test
    void export_monthWithoutRows_returnsOnlyHeader() {
        returning();

        assertThat(text(service.export("2026-11", user))).isEqualTo(HEADER);
    }

    @Test
    void export_withoutMonth_usesCurrentMonth() {
        returning();

        assertThat(service.export(null, user).filename()).isEqualTo("gastos-e-ganhos-2026-12.csv");
    }

    @Test
    void export_moreRowsThanLimit_throwsBadRequest() {
        ReportExportRowDTO row = row(true, "-1.00", TransactionSource.MANUAL, null, null);
        returning(row, row, row);

        assertThatThrownBy(() -> service.export("2026-11", user))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("limite");

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findExportRows(eq(user.getId()), any(), any(), pageable.capture());
        assertThat(pageable.getValue().getPageSize()).isEqualTo(3);
    }

    @Test
    void export_admin_queriesOnlyOwnIdAndMonthInSaoPaulo() {
        user.setRole(RoleUser.ADMIN);
        returning();

        service.export("2026-11", user);

        verify(repository).findExportRows(eq(user.getId()),
                eq(OffsetDateTime.parse("2026-11-01T00:00:00-03:00")),
                eq(OffsetDateTime.parse("2026-12-01T00:00:00-03:00")),
                any());
    }

    @Test
    void export_invalidMonth_throwsBadRequestWithoutQuery() {
        assertThatThrownBy(() -> service.export("2026-13", user)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.export("2027-01", user)).isInstanceOf(BadRequestException.class);

        verifyNoInteractions(repository);
    }
}
