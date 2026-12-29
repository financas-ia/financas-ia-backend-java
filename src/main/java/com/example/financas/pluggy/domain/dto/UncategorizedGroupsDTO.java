package com.example.financas.pluggy.domain.dto;

import java.util.List;

/**
 * Pagina de grupos, com os nomes de campo de {@code Page}. {@code truncated}: havia mais candidatas do que o limite
 * analisado e os grupos cobrem so as mais recentes.
 */
public record UncategorizedGroupsDTO(List<UncategorizedGroupDTO> content, int number, int size, long totalElements,
                                     int totalPages, boolean truncated) {
}
