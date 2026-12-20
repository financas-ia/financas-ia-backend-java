package com.example.financas.pluggy.service;

import ai.pluggy.client.response.Transaction;
import com.example.financas.category.service.PluggyCategoryResolver;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Transactions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/** Converte a transacao da Pluggy na entidade local. Unico lugar da regra de {@code monthYear}. */
@Component
public class PluggyTransactionMapper {

    private static final Logger log = LoggerFactory.getLogger(PluggyTransactionMapper.class);
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter MONTH_YEAR = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final String DEFAULT_CATEGORY = "Others";

    private final PluggyCategoryResolver categoryResolver;

    public PluggyTransactionMapper(PluggyCategoryResolver categoryResolver) {
        this.categoryResolver = categoryResolver;
    }

    /** Vazio (com log sem dados pessoais) quando data ou valor estao ausentes. */
    public Optional<Transactions> toEntity(Transaction dto, AccountEntity account) {
        if (dto.getDate() == null || dto.getAmount() == null) {
            log.warn("Transacao {} ignorada: data ou valor ausente", dto.getId());
            return Optional.empty();
        }
        OffsetDateTime date = OffsetDateTime.parse(dto.getDate());

        Transactions entity = new Transactions();
        entity.setPluggyTransactionsId(dto.getId());
        entity.setDescription(dto.getDescription());
        entity.setAmount(BigDecimal.valueOf(dto.getAmount()));
        entity.setDate(date);
        entity.setCategory(dto.getCategory() == null || dto.getCategory().isBlank() ? DEFAULT_CATEGORY : dto.getCategory());
        entity.setCategoryId(categoryResolver.resolve(dto.getCategory()).getId());
        entity.setType(dto.getType() != null ? dto.getType().getValue() : null);
        entity.setAccount(account);
        entity.setMonthYear(monthYear(date));
        return Optional.of(entity);
    }

    /** Mes de referencia no fuso America/Sao_Paulo, formato MM/yyyy. */
    public static String monthYear(OffsetDateTime date) {
        return date.atZoneSameInstant(SAO_PAULO).format(MONTH_YEAR);
    }
}
