package com.example.financas.pluggy.service;

import com.example.financas.category.domain.dto.AutoCategoryRuleDTO;
import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.repository.CategoryRuleRepository;
import com.example.financas.category.service.DescriptionClassifier;
import com.example.financas.category.service.DescriptionNormalizer;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Item;
import com.example.financas.pluggy.domain.entity.TransactionType;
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
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class PluggyTransactionStoreImpl implements PluggyTransactionStore {

    private final TransactionsRepository transactionsRepository;

    private final CategoryRuleRepository ruleRepository;

    private final DescriptionClassifier classifier;

    public PluggyTransactionStoreImpl(TransactionsRepository transactionsRepository,
                                      CategoryRuleRepository ruleRepository,
                                      DescriptionClassifier classifier) {
        this.transactionsRepository = transactionsRepository;
        this.ruleRepository = ruleRepository;
        this.classifier = classifier;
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
        List<Transactions> uncategorized = new ArrayList<>();
        int inserted = 0;
        int updated = 0;
        for (Transactions in : incoming) {
            Transactions current = existing.get(key(in.getAccount().getId(), in.getPluggyTransactionsId()));
            if (current == null) {
                toSave.add(in);
                if (isRuleTarget(in)) {
                    uncategorized.add(in);
                }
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
            if (!current.isCategoryOverridden() && !current.isCategoryByRule()) {
                if (in.getCategoryId() != null) {
                    current.setCategoryId(in.getCategoryId());
                }
            }
            toSave.add(current);
            updated++;
        }
        applyRules(uncategorized);
        transactionsRepository.saveAll(toSave);
        return new UpsertResult(inserted, updated);
    }

    /** Transacao nova que ficaria em "Outros" como candidata a organizacao; so nela a regra automatica age. */
    private static boolean isRuleTarget(Transactions t) {
        return (t.getCategoryId() == null || Category.OTHERS_ID.equals(t.getCategoryId()))
                && t.getCardMovement() == null && !t.isOwnTransfer() && ownerId(t) != null;
    }

    /** As regras automaticas dos donos sao lidas uma unica vez por lote, na transacao da sincronizacao. */
    private void applyRules(List<Transactions> targets) {
        if (targets.isEmpty()) {
            return;
        }
        Set<UUID> owners = targets.stream().map(PluggyTransactionStoreImpl::ownerId).collect(Collectors.toSet());
        Map<String, AutoCategoryRuleDTO> rules = ruleRepository.findAutomaticByUserIds(owners).stream()
                .collect(Collectors.toMap(r -> r.userId() + "|" + r.descriptionKey(), Function.identity()));
        if (rules.isEmpty()) {
            return;
        }
        for (Transactions t : targets) {
            AutoCategoryRuleDTO rule = rules.get(ownerId(t) + "|" + DescriptionNormalizer.normalize(t.getDescription()));
            // Regra autorizada antes de a descricao passar a pedir cuidado (ex.: intermediador novo na lista).
            if (rule == null || classifier.classify(t.getDescription()).isPresent()) {
                continue;
            }
            TransactionType type = TransactionCategoryRules.typeOf(t);
            if (rule.type() == type && TransactionCategoryRules.compatible(rule.categoryKind(), type)) {
                t.setCategoryId(rule.categoryId());
                t.setCategoryByRule(true);
            }
        }
    }

    /** Antes de persistir, o dono pode vir so pela conta. */
    private static UUID ownerId(Transactions t) {
        if (t.getUser() != null) {
            return t.getUser().getId();
        }
        Item item = t.getAccount().getItem();
        return item == null ? null : item.getUser().getId();
    }

    private static String key(UUID accountId, String pluggyId) {
        return accountId + "|" + pluggyId;
    }
}
