package com.example.financas.ia.domain.dto;

import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO;

import java.util.List;

/** {@code explanations} pode trazer menos itens que {@code analysis.observations}: texto reprovado na validacao fica de fora. */
public record PortfolioExplanationDTO(PortfolioAnalysisDTO analysis, List<Explanation> explanations) {

    /** {@code code} e o da observacao explicada. */
    public record Explanation(PortfolioAnalysisDTO.Topic code, String text) {
    }
}
