package com.example.financas.investment.domain.dto;

import com.example.financas.investment.domain.enums.AssetClass;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/** Percentuais escolhidos pela pessoa; classe omitida vale zero. {@code totalAmount} e opcional: sem ele, usa o total da carteira. */
public record SimulationRequestDTO(
        @NotEmpty(message = "Informe ao menos uma classe") @Size(max = 4, message = "São no máximo 4 classes")
        List<@NotNull(message = "Classe inválida") @Valid Target> targets,
        @DecimalMin(value = "0.01", message = "O valor deve ser maior que zero")
        @Digits(integer = 13, fraction = 2, message = "Valor inválido") BigDecimal totalAmount) {

    public record Target(
            @NotNull(message = "A classe é obrigatória") AssetClass assetClass,
            @NotNull(message = "O percentual é obrigatório")
            @DecimalMin(value = "0", message = "O percentual deve ser de 0 a 100")
            @DecimalMax(value = "100", message = "O percentual deve ser de 0 a 100")
            @Digits(integer = 3, fraction = 2, message = "Use no máximo 2 casas decimais") BigDecimal percent) {
    }
}
