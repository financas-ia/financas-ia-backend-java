package com.example.financas.pluggy.domain.dto;

import com.example.financas.category.domain.entity.CategoryRule;
import com.example.financas.category.service.CautionReason;
import com.example.financas.pluggy.domain.entity.TransactionType;

import java.util.UUID;

/**
 * Se a transacao pode virar regra automatica ({@code eligible}), o motivo quando nao e oferecida ({@code reason}) e a
 * regra atual da descricao, nula se nao ha. Com {@code categoryActive} falso a regra e ignorada na sincronizacao.
 */
public record AutoApplyDTO(boolean eligible, CautionReason reason, Rule rule) {

    public record Rule(UUID id, UUID categoryId, TransactionType type, boolean active, boolean conflict,
                       boolean categoryActive) {

        public Rule(CategoryRule rule, boolean categoryActive) {
            this(rule.getId(), rule.getCategoryId(), rule.getAutoType(), rule.getAutoType() != null,
                    rule.getConflictAt() != null, categoryActive);
        }
    }
}
