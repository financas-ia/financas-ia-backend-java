package com.example.financas.category.service;

import com.example.financas.category.domain.entity.Category;

/** Ponto de contato com a trilha Pluggy: traduz o nome da categoria Pluggy na categoria padrao do sistema. */
public interface PluggyCategoryResolver {

    /**
     * @param pluggyCategory nome da categoria na Pluggy (qualquer caixa); pode ser nulo ou vazio
     * @return a categoria padrao mapeada; "Outros" se nao houver correspondencia
     */
    Category resolve(String pluggyCategory);
}
