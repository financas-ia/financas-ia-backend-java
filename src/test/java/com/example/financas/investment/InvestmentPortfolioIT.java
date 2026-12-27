package com.example.financas.investment;

import com.example.financas.config.db.UserContext;
import com.example.financas.investment.client.PluggyInvestment;
import com.example.financas.investment.client.PluggyInvestmentClient;
import com.example.financas.investment.service.InvestmentService;
import com.example.financas.investment.service.InvestmentSyncService;
import com.example.financas.investment.service.InvestmentUserDataEraser;
import com.example.financas.pluggy.PluggyPostgresBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** Carteira em PostgreSQL real com RLS: importacao, isolamento entre usuarios, desconexao e purga com soft delete. */
class InvestmentPortfolioIT extends PluggyPostgresBase {

    @MockitoBean
    private PluggyInvestmentClient client;
    @Autowired
    private InvestmentSyncService syncService;
    @Autowired
    private InvestmentService investmentService;
    @Autowired
    private InvestmentUserDataEraser eraser;
    @Autowired
    private JdbcTemplate jdbc;

    private Person a;
    private Person b;

    @BeforeEach
    void seed() {
        a = seedPerson();
        b = seedPerson();
        when(client.isSandbox(any())).thenReturn(true);
    }

    @AfterEach
    void clean() {
        owner().update("DELETE FROM investment_position");
        cleanSeed();
    }

    private Map<String, Object> item(Person p) {
        return owner().queryForMap("SELECT id, pluggy_item_id FROM tb_items WHERE users_id = ?", p.userId());
    }

    private void sync(Person p, String investmentId) {
        PluggyInvestment i = new PluggyInvestment();
        i.setId(investmentId);
        i.setType("EQUITY");
        i.setName("Ativo");
        i.setCurrencyCode("BRL");
        i.setBalance(new BigDecimal("100"));
        when(client.fetchAll(any())).thenReturn(List.of(i));
        String pluggyItemId = (String) item(p).get("pluggy_item_id");
        UserContext.runAs(p.userId(), () -> syncService.sync(pluggyItemId));
    }

    private BigDecimal total(Person p) {
        BigDecimal[] total = new BigDecimal[1];
        UserContext.runAs(p.userId(), () -> {
            total[0] = investmentService.summary(p.userId()).total();
        });
        return total[0];
    }

    @Test
    void sync_twice_isIdempotentAndIsolatedByRls() {
        sync(a, "inv-a");
        sync(a, "inv-a");

        assertThat(owner().queryForObject("SELECT count(*) FROM investment_position", Integer.class)).isEqualTo(1);
        assertThat(total(a)).isEqualTo("100.00");
        assertThat(total(b)).isEqualTo("0.00");
        UserContext.runAs(b.userId(), () -> {
            Integer visible = inTx(() -> jdbc.queryForObject("SELECT count(*) FROM investment_position", Integer.class));
            assertThat(visible).isZero();
        });
    }

    @Test
    void insert_pointingToAnotherUsersItem_isRejectedByRls() {
        UUID itemOfB = (UUID) item(b).get("id");

        UserContext.runAs(a.userId(), () -> assertThatThrownBy(() -> inTx(() -> jdbc.update(
                "INSERT INTO investment_position (id, user_id, item_id, type, name, balance, synced_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'EQUITY', 'x', 1, now(), now(), now())", UUID.randomUUID(), a.userId(), itemOfB)))
                .isInstanceOf(DataAccessException.class));
    }

    @Test
    void deactivateItem_hidesPositionsWithoutDeletingRows() {
        sync(a, "inv-a");
        UUID itemId = (UUID) item(a).get("id");

        UserContext.runAs(a.userId(), () -> inTx(() -> {
            syncService.deactivateItem(itemId);
            return null;
        }));

        assertThat(total(a)).isEqualTo("0.00");
        assertThat(owner().queryForObject("SELECT count(*) FROM investment_position WHERE deleted_at IS NOT NULL", Integer.class)).isEqualTo(1);
    }

    @Test
    void erase_keepsAnonymousRowAndIsIdempotent() {
        sync(a, "inv-a");
        sync(b, "inv-b");

        for (int i = 0; i < 2; i++) {
            asSystem(() -> {
                eraser.erase(a.userId());
                return null;
            });
        }

        assertThat(owner().queryForObject("SELECT count(*) FROM investment_position WHERE user_id IS NULL AND item_id IS NULL "
                + "AND pluggy_investment_id IS NULL AND deleted_at IS NOT NULL", Integer.class)).isEqualTo(1);
        assertThat(total(b)).isEqualTo("100.00");
    }
}
