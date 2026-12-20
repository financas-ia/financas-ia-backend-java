package com.example.financas.pluggy.service;

import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Transactions;

import java.util.List;
import java.util.Set;

/** Ponto de contato com a trilha Pluggy: persistencia das transacoes importadas, implementada pela trilha C. */
public interface PluggyTransactionStore {

    /** Ids Pluggy ja gravados para as contas informadas. */
    Set<String> findKnownPluggyIds(List<AccountEntity> accounts);

    /**
     * Upsert por {@code (account, pluggyTransactionsId)}: insere as novas e atualiza descricao, valor, data, tipo e
     * mes das existentes; a categoria so e atualizada se o usuario nao a trocou ({@code categoryOverridden}).
     * Deve ser chamado dentro de uma transacao.
     */
    UpsertResult upsert(List<Transactions> incoming);

    record UpsertResult(int inserted, int updated) {
    }
}
