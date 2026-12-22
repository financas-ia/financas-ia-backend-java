package com.example.financas.pluggy.service;

import com.example.financas.pluggy.domain.dto.AccountResponseDTO;
import com.example.financas.pluggy.repository.AccountRepository;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Set;

@Service
public class AccountService {

    /** Nome aceito no parametro {@code sort} para a propriedade da entidade. */
    private static final Map<String, String> SORTABLE = Map.ofEntries(
            Map.entry("id", "id"),
            Map.entry("name", "name"),
            Map.entry("type", "type"),
            Map.entry("subtype", "subtype"),
            Map.entry("number", "number"),
            Map.entry("balance", "balance"),
            Map.entry("currencyCode", "currencyCode"),
            Map.entry("createdAt", "createdAt"),
            Map.entry("created_at", "createdAt"),
            Map.entry("updatedAt", "updatedAt"),
            Map.entry("updated_at", "updatedAt"));

    private static final Set<String> TEXT_PROPERTIES = Set.of("name", "type", "subtype", "number", "currencyCode");

    private final AccountRepository accountRepository;

    public AccountService(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Transactional(readOnly = true)
    public Page<AccountResponseDTO> findMyAccounts(User user, Pageable pageable) {
        return this.accountRepository.findByUser(user.getId(), withSafeSort(pageable))
                .map(AccountResponseDTO::new);
    }

    /** Aceita so propriedades da whitelist (senao 400) e garante {@code id desc} como desempate. */
    private Pageable withSafeSort(Pageable pageable) {
        if (pageable.isUnpaged()) {
            return pageable;
        }
        Sort sort = Sort.by(pageable.getSort().stream().map(this::toEntityOrder).toList());
        if (sort.getOrderFor("id") == null) {
            sort = sort.and(Sort.by(Sort.Direction.DESC, "id"));
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }

    private Sort.Order toEntityOrder(Sort.Order order) {
        String property = SORTABLE.get(order.getProperty());
        if (property == null) {
            throw new BadRequestException("Ordenacao invalida: " + order.getProperty()
                    + ". Use id, name, type, subtype, number, balance, currencyCode, createdAt ou updatedAt.");
        }
        Sort.Order mapped = new Sort.Order(order.getDirection(), property, order.getNullHandling());
        return order.isIgnoreCase() && TEXT_PROPERTIES.contains(property) ? mapped.ignoreCase() : mapped;
    }
}
