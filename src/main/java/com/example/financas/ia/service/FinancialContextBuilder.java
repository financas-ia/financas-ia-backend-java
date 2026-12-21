package com.example.financas.ia.service;

import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.pluggy.domain.entity.Forecast;
import com.example.financas.pluggy.repository.BudgetRepository;
import com.example.financas.pluggy.repository.ForecastRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Resumo financeiro anonimizado enviado ao modelo: so mes, valores agregados e nomes de categoria.
 * Recebe apenas o id do usuario para filtrar a consulta; nenhum dado pessoal nem id entra no texto.
 */
@Service
public class FinancialContextBuilder {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter MONTH_YEAR_FORMAT = DateTimeFormatter.ofPattern("MM/yyyy");
    private static final int TOP_CATEGORIES = 5;
    private static final int MAX_CATEGORY_NAME = 40;
    private static final int TOP_FORECAST_CATEGORIES = 3;

    private final TransactionsRepository transactionsRepository;
    private final BudgetRepository budgetRepository;
    private final ForecastRepository forecastRepository;
    private final Clock clock;

    public FinancialContextBuilder(TransactionsRepository transactionsRepository,
                                   BudgetRepository budgetRepository,
                                   ForecastRepository forecastRepository,
                                   Clock clock) {
        this.transactionsRepository = transactionsRepository;
        this.budgetRepository = budgetRepository;
        this.forecastRepository = forecastRepository;
        this.clock = clock;
    }

    /** Transacao somente leitura, fechada ao retornar (antes de qualquer chamada ao Gemini). */
    @Transactional(readOnly = true)
    public String build(UUID userId) {
        return this.buildFor(userId, YearMonth.now(this.clock.withZone(SAO_PAULO)), "Mês atual");
    }

    /**
     * Variante para o insight mensal: o mes de referencia e um mes fechado informado (sem consultar o relogio).
     * Mesmo formato do chat, so muda o rotulo do mes principal.
     */
    @Transactional(readOnly = true)
    public String build(UUID userId, YearMonth reference) {
        return this.buildFor(userId, reference, "Mês de referência");
    }

    private String buildFor(UUID userId, YearMonth current, String monthLabel) {
        YearMonth previous = current.minusMonths(1);

        BigDecimal expenses = money(this.transactionsRepository.sumExpensesByUserAndPeriod(
                userId, start(current), start(current.plusMonths(1))));
        BigDecimal income = money(this.transactionsRepository.sumIncomeByUserAndPeriod(
                userId, start(current), start(current.plusMonths(1))));
        BigDecimal balance = income.subtract(expenses);
        BigDecimal budget = this.budgetRepository
                .findBudgetByUserAndMonthYear(userId, current.format(MONTH_YEAR_FORMAT))
                .map(Budget::getMonthBudget)
                .orElse(null);

        StringBuilder sb = new StringBuilder();
        sb.append(monthLabel).append(": ").append(current.format(MONTH_YEAR_FORMAT)).append('\n');
        sb.append("Receitas do mês: ").append(format(income)).append('\n');
        sb.append("Despesas do mês: ").append(format(expenses)).append('\n');
        sb.append("Saldo do mês (receitas - despesas): ").append(format(balance)).append('\n');
        sb.append("Orçamento do mês: ")
                .append(budget == null ? "não definido" : format(money(budget))).append('\n');
        appendTop(sb, "Maiores categorias de despesa em " + current.format(MONTH_YEAR_FORMAT), userId, current);
        appendTop(sb, "Maiores categorias de despesa em " + previous.format(MONTH_YEAR_FORMAT), userId, previous);
        appendForecast(sb, "Previsão de gastos do mês", userId, current);
        appendForecast(sb, "Previsão de gastos do próximo mês", userId, current.plusMonths(1));
        return sb.toString();
    }

    /** Le a previsao ja gravada (sem recalcular): total e as maiores categorias previstas. */
    private void appendForecast(StringBuilder sb, String title, UUID userId, YearMonth month) {
        List<Forecast> rows = this.forecastRepository.findByUserIdAndMonthYear(userId, month.format(MONTH_YEAR_FORMAT));
        sb.append(title).append(" (").append(month.format(MONTH_YEAR_FORMAT)).append("): ");
        Forecast total = rows == null ? null : rows.stream()
                .filter(f -> f.getCategory() == null)
                .findFirst()
                .orElse(null);
        if (total == null || total.getPredictedAmount() == null) {
            sb.append("sem dados suficientes para previsão\n");
            return;
        }
        sb.append(format(money(total.getPredictedAmount()))).append('\n');
        List<Forecast> top = rows.stream()
                .filter(f -> f.getCategory() != null && f.getPredictedAmount() != null)
                .sorted(Comparator.comparing(Forecast::getPredictedAmount).reversed())
                .limit(TOP_FORECAST_CATEGORIES)
                .toList();
        for (Forecast f : top) {
            sb.append("- ").append(sanitize(f.getCategory().getName())).append(": ")
                    .append(format(money(f.getPredictedAmount()))).append('\n');
        }
    }

    private void appendTop(StringBuilder sb, String title, UUID userId, YearMonth month) {
        List<TransactionalCategoryAmountDTO> top = this.transactionsRepository.topExpenseCategories(
                userId, start(month), start(month.plusMonths(1)), PageRequest.of(0, TOP_CATEGORIES));
        sb.append(title).append(":");
        if (top == null || top.isEmpty()) {
            sb.append(" sem despesas\n");
            return;
        }
        sb.append('\n');
        int i = 1;
        for (TransactionalCategoryAmountDTO dto : top) {
            sb.append(i++).append(". ").append(sanitize(dto.category())).append(": ")
                    .append(format(money(dto.SUM()))).append('\n');
        }
    }

    private static OffsetDateTime start(YearMonth month) {
        return month.atDay(1).atStartOfDay(SAO_PAULO).toOffsetDateTime();
    }

    private static BigDecimal money(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    private static String format(BigDecimal value) {
        return "R$ " + value.toPlainString();
    }

    /** Nome de categoria e texto livre: remove quebras de linha, delimitadores e chaves, e limita o tamanho. */
    static String sanitize(String name) {
        if (name == null) {
            return "Sem categoria";
        }
        String clean = name.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}<>{}]", " ").replaceAll("\\s+", " ").trim();
        if (clean.length() > MAX_CATEGORY_NAME) {
            clean = clean.substring(0, MAX_CATEGORY_NAME);
        }
        return clean.isEmpty() ? "Sem categoria" : clean;
    }
}
