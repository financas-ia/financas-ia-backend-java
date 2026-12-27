package com.example.financas.pluggy.service;

import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.TransactionsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class PluggyTransactionStoreImpl implements PluggyTransactionStore {

    private final TransactionsRepository transactionsRepository;

    public PluggyTransactionStoreImpl(TransactionsRepository transactionsRepository) {
        this.transactionsRepository = transactionsRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> findKnownPluggyIds(List<AccountEntity> accounts) {
        if (accounts == null || accounts.isEmpty()) {
            return Set.of();
        }
        return transactionsRepository.findByAccount(accounts);
    }

    @Override
    @Transactional
    public UpsertResult upsert(List<Transactions> incoming) {
        if (incoming == null || incoming.isEmpty()) {
            return new UpsertResult(0, 0);
        }
        // Lote repetido por (conta, id Pluggy): fica o ultimo.
        Map<String, Transactions> dedup = new LinkedHashMap<>();
        for (Transactions t : incoming) {
            dedup.put(key(t.getAccount().getId(), t.getPluggyTransactionsId()), t);
        }
        incoming = new ArrayList<>(dedup.values());
        List<AccountEntity> accounts = incoming.stream().map(Transactions::getAccount).distinct().toList();
        List<String> pluggyIds = incoming.stream().map(Transactions::getPluggyTransactionsId).distinct().toList();

        Map<String, Transactions> existing = new HashMap<>();
        for (Transactions t : transactionsRepository.findByAccountInAndPluggyTransactionsIdIn(accounts, pluggyIds)) {
            existing.put(key(t.getAccount().getId(), t.getPluggyTransactionsId()), t);
        }

        List<Transactions> toSave = new ArrayList<>();
        int inserted = 0;
        int updated = 0;
        for (Transactions in : incoming) {
            Transactions current = existing.get(key(in.getAccount().getId(), in.getPluggyTransactionsId()));
            if (current == null) {
                toSave.add(in);
                existing.put(key(in.getAccount().getId(), in.getPluggyTransactionsId()), in);
                inserted++;
                continue;
            }
            current.setDescription(in.getDescription());
            current.setAmount(in.getAmount());
            current.setDate(in.getDate());
            current.setMonthYear(in.getMonthYear());
            current.setType(in.getType());
            current.setCardMovement(in.getCardMovement());
            current.setOwnTransfer(in.isOwnTransfer());
            current.setRemovedAt(null);
            if (!current.isCategoryOverridden()) {
                if (in.getCategoryId() != null) {
                    current.setCategoryId(in.getCategoryId());
                }
            }
            toSave.add(current);
            updated++;
        }
        transactionsRepository.saveAll(toSave);
        return new UpsertResult(inserted, updated);
    }

    private static String key(UUID accountId, String pluggyId) {
        return accountId + "|" + pluggyId;
    }
}
