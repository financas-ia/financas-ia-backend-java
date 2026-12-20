package com.example.financas.pluggy.service;

import ai.pluggy.client.response.Account;
import ai.pluggy.client.response.Connector;
import ai.pluggy.client.response.ItemResponse;
import ai.pluggy.client.response.ItemStatus;
import com.example.financas.config.db.UserContext;
import com.example.financas.pluggy.PluggyPostgresBase;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Idempotencia e unicidade de item e conta (V14) em PostgreSQL real com RLS. */
class PluggySyncIdempotencyIT extends PluggyPostgresBase {

    @Autowired
    private WebhookService webhookService;

    @AfterEach
    void clean() {
        cleanSeed();
    }

    private static ItemResponse itemResponse(String pluggyId) {
        ItemResponse item = mock(ItemResponse.class);
        Connector connector = mock(Connector.class);
        when(item.getId()).thenReturn(pluggyId);
        when(item.getStatus()).thenReturn(ItemStatus.UPDATED);
        when(item.getConnector()).thenReturn(connector);
        when(connector.getName()).thenReturn("Banco");
        when(connector.getImageUrl()).thenReturn("http://img");
        return item;
    }

    private static Account account(String id, double balance) {
        Account account = mock(Account.class);
        when(account.getId()).thenReturn(id);
        when(account.getBalance()).thenReturn(balance);
        when(account.getType()).thenReturn("BANK");
        when(account.getSubtype()).thenReturn("CHECKING");
        when(account.getNumber()).thenReturn("1");
        when(account.getName()).thenReturn("Conta");
        when(account.getCurrencyCode()).thenReturn("BRL");
        return account;
    }

    private User userOf(UUID id) {
        User user = new User();
        user.setId(id);
        return user;
    }

    @Test
    void saveItem_repeated_doesNotDuplicateItemNorAccounts() {
        UUID userId = seedPerson().userId();
        String pluggyId = "pl-" + UUID.randomUUID();
        ItemResponse response = itemResponse(pluggyId);
        List<Account> accounts = List.of(account("acc-" + UUID.randomUUID(), 10.0));

        for (int i = 0; i < 2; i++) {
            UserContext.runAs(userId, () -> inTx(() -> {
                var item = webhookService.saveItem(response, userOf(userId));
                webhookService.saveAccounts(accounts, item);
                return null;
            }));
        }

        assertThat(owner().queryForObject("SELECT count(*) FROM tb_items WHERE pluggy_item_id = ?", Integer.class, pluggyId))
                .isEqualTo(1);
        assertThat(owner().queryForObject("SELECT count(*) FROM account a JOIN tb_items i ON i.id = a.item_id "
                + "WHERE i.pluggy_item_id = ?", Integer.class, pluggyId)).isEqualTo(1);
    }

    @Test
    void saveItem_itemOfAnotherUser_violatesUniqueAndResolvesToConflict() {
        UUID owner = seedPerson().userId();
        UUID other = seedPerson().userId();
        String pluggyId = "pl-" + UUID.randomUUID();
        ItemResponse response = itemResponse(pluggyId);
        UserContext.runAs(owner, () -> inTx(() -> webhookService.saveItem(response, userOf(owner))));

        assertThatThrownBy(() -> UserContext.runAs(other, () -> inTx(() -> webhookService.saveItem(response, userOf(other)))))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> UserContext.runAs(other, () -> webhookService.resolveItemAfterConflict(pluggyId)))
                .isInstanceOf(ConflictException.class);
        UserContext.runAs(owner, () -> {
            webhookService.resolveItemAfterConflict(pluggyId);
            return null;
        });
    }
}
