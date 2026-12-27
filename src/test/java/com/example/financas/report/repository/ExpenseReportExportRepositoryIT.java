package com.example.financas.report.repository;

import com.example.financas.config.db.UserContext;
import com.example.financas.pluggy.PluggyPostgresBase;
import com.example.financas.pluggy.domain.entity.TransactionSource;
import com.example.financas.report.domain.dto.ReportExportRowDTO;
import com.example.financas.report.service.ExpenseReportExportService;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Consulta da exportacao em PostgreSQL, com RLS ligado e pool como financas_app. */
class ExpenseReportExportRepositoryIT extends PluggyPostgresBase {

    private static final OffsetDateTime START = OffsetDateTime.parse("2026-03-01T00:00:00-03:00");
    private static final OffsetDateTime END = OffsetDateTime.parse("2026-04-01T00:00:00-03:00");

    @Autowired
    private ExpenseReportExportRepository repository;
    @Autowired
    private ExpenseReportExportService service;

    private Person a;
    private Person b;

    @BeforeEach
    void seed() {
        a = seedPerson();
        b = seedPerson();
    }

    @AfterEach
    void clean() {
        cleanSeed();
    }

    /** A: cartao (account2) com compra e estorno, salario, fatura, lancamento manual e transferencia propria. */
    private void seedMonth() {
        owner().update("UPDATE account SET type = 'CREDIT' WHERE id = ?", a.account2());
        seedTransaction(a.account2(), "-100.00", "Food", "2026-03-02T12:00:00Z");
        seedTransaction(a.account2(), "30.00", "Food", "2026-03-03T12:00:00Z");
        seedTransaction(a.account1(), "-100.00", "Food", "2026-03-04T12:00:00Z");
        seedTransaction(a.account1(), "500.00", "Salary", "2026-03-05T12:00:00Z");
        seedTransaction(a.account1(), "-1000.00", "Food", "2026-03-07T12:00:00Z");
        seedTransaction(b.account1(), "-80.00", "Food", "2026-03-03T12:00:00Z");
        owner().update("UPDATE tb_transactions SET card_movement = 'REFUND' WHERE account_id = ? AND amount = 30",
                a.account2());
        owner().update("UPDATE tb_transactions SET card_movement = 'BILL_PAYMENT' WHERE account_id = ? AND amount = -100",
                a.account1());
        owner().update("UPDATE tb_transactions SET own_transfer = true WHERE account_id = ? AND amount = -1000",
                a.account1());
        owner().update("INSERT INTO tb_transactions (id, description, amount, date, month_year, category_id, type, source, user_id) "
                + "VALUES (?, 'manual', -10.00, '2026-03-06T12:00:00Z', '03/2026', ?, 'DEBIT', 'MANUAL', ?)",
                UUID.randomUUID(), defaultCategoryId("Food"), a.userId());
    }

    private List<ReportExportRowDTO> rowsAs(UUID viewer, UUID target) {
        return UserContext.runAs(viewer, () -> inTx(() ->
                repository.findExportRows(target, START, END, PageRequest.of(0, 100))));
    }

    @Test
    void findExportRows_owner_returnsExpenseAndIncomeRowsWithJoins() {
        seedMonth();

        List<ReportExportRowDTO> result = rowsAs(a.userId(), a.userId());

        assertThat(result).extracting(r -> r.amount().toPlainString())
                .containsExactly("-100.00", "30.00", "500.00", "-10.00");
        assertThat(result).extracting(ReportExportRowDTO::expense).containsExactly(true, true, false, true);
        assertThat(result.get(0).category()).isEqualTo("Food");
        assertThat(result.get(0).account()).isEqualTo("Conta");
        assertThat(result.get(0).institution()).isEqualTo("Banco");
        assertThat(result.get(3).source()).isEqualTo(TransactionSource.MANUAL);
        assertThat(result.get(3).account()).isNull();
        assertThat(result.get(3).institution()).isNull();
    }

    @Test
    void findExportRows_otherUserAsksForOwnerId_returnsEmptyByRls() {
        seedMonth();

        assertThat(rowsAs(b.userId(), a.userId())).isEmpty();
    }

    @Test
    void export_insideServiceTransaction_seesOwnRowsUnderRls() {
        seedMonth();
        User user = new User();
        user.setId(a.userId());

        String csv = UserContext.runAs(a.userId(), () ->
                new String(service.export("2026-03", user).content(), StandardCharsets.UTF_8));

        assertThat(csv.lines()).hasSize(5);
    }
}
