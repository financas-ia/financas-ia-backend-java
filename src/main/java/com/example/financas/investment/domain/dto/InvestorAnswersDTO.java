package com.example.financas.investment.domain.dto;

import jakarta.validation.constraints.NotNull;

/** Respostas do questionario. Em cada pergunta, a ordem das opcoes e a pontuacao (0, 1 e 2). */
public record InvestorAnswersDTO(
        @NotNull(message = "O objetivo é obrigatório") Objective objective,
        @NotNull(message = "O prazo é obrigatório") Horizon horizon,
        @NotNull(message = "A reação a perdas é obrigatória") LossReaction lossReaction,
        @NotNull(message = "A experiência é obrigatória") Experience experience,
        @NotNull(message = "A capacidade de investir é obrigatória") Capacity capacity,
        @NotNull(message = "Informe se há reserva de emergência") Boolean emergencyReserve) {

    public enum Objective { PRESERVE_CAPITAL, INCOME, GROWTH }

    /** Ate 2 anos, de 2 a 5 anos, mais de 5 anos. */
    public enum Horizon { SHORT, MEDIUM, LONG }

    public enum LossReaction { SELL, HOLD, BUY_MORE }

    public enum Experience { NONE, SOME, EXPERIENCED }

    /** Parte da renda que sobra para investir: ate 10%, de 10% a 30%, mais de 30%. */
    public enum Capacity { LOW, MEDIUM, HIGH }
}
