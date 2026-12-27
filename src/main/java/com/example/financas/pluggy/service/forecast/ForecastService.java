package com.example.financas.pluggy.service.forecast;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.pluggy.domain.dto.MonthlyExpenseDTO;
import com.example.financas.pluggy.domain.entity.Forecast;
import com.example.financas.pluggy.repository.ForecastRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.example.financas.pluggy.domain.dto.ForecastResponseDTO;
import com.example.financas.shared.exception.dto.BadRequestException;
import java.time.format.DateTimeParseException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Calcula (via {@link ForecastProvider}) e grava (upsert) a previsao de gastos do usuario para um mes. */
@Service
public class ForecastService {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter MONTH_YEAR_FORMAT = DateTimeFormatter.ofPattern("MM/yyyy");
    /** Historico lido: janela da media e o mesmo mes do ano anterior (no minimo 12 meses). */
    private static final int MIN_LOOKBACK_MONTHS = 12;
    private static final YearMonth EARLIEST_MONTH = YearMonth.of(2000, 1);
    private static final int MAX_MONTHS_AHEAD = 12;

    private final ForecastProvider provider;
    private final ForecastRepository forecastRepository;
    private final TransactionsRepository transactionsRepository;
    private final UserRepository userRepository;
    private final CategoryRepository categoryRepository;
    private final Clock clock;
    private final int lookbackMonths;

    public ForecastService(ForecastProvider provider,
                           ForecastRepository forecastRepository,
                           TransactionsRepository transactionsRepository,
                           UserRepository userRepository,
                           CategoryRepository categoryRepository,
                           Clock clock,
                           @Value("${financas.forecast.window-months:6}") int windowMonths) {
        this.provider = provider;
        this.forecastRepository = forecastRepository;
        this.transactionsRepository = transactionsRepository;
        this.userRepository = userRepository;
        this.categoryRepository = categoryRepository;
        this.clock = clock;
        this.lookbackMonths = Math.max(windowMonths, MIN_LOOKBACK_MONTHS);
    }

    /**
     * Gera ou atualiza as previsoes (total e por categoria) do usuario para o mes. Lista vazia, sem gravar nada,
     * quando nao ha dados suficientes. Quem chama sem usuario logado (job) deve abrir o contexto do usuario.
     */
    @Transactional
    public List<Forecast> generateForUser(UUID userId, YearMonth month) {
        OffsetDateTime first = this.transactionsRepository.findFirstDateByUserId(userId);
        if (first == null) {
            return List.of();
        }
        YearMonth currentMonth = YearMonth.now(this.clock.withZone(SAO_PAULO));
        YearMonth firstMonth = YearMonth.from(first.atZoneSameInstant(SAO_PAULO));
        OffsetDateTime start = month.minusMonths(this.lookbackMonths).atDay(1).atStartOfDay(SAO_PAULO).toOffsetDateTime();
        OffsetDateTime end = month.atDay(1).atStartOfDay(SAO_PAULO).toOffsetDateTime();

        Map<YearMonth, BigDecimal> total = new HashMap<>();
        Map<UUID, Map<YearMonth, BigDecimal>> byCategory = new HashMap<>();
        for (MonthlyExpenseDTO row : this.transactionsRepository.sumMonthlyExpensesByCategory(userId, start, end)) {
            YearMonth m = YearMonth.parse(row.monthYear(), MONTH_YEAR_FORMAT);
            total.merge(m, row.total(), BigDecimal::add);
            byCategory.computeIfAbsent(row.categoryId(), k -> new HashMap<>()).merge(m, row.total(), BigDecimal::add);
        }
        // Estornos podem superar as compras do grupo: limita a zero so depois de somar as categorias do mes.
        total.replaceAll((m, value) -> value.max(BigDecimal.ZERO));
        byCategory.values().forEach(months -> months.replaceAll((m, value) -> value.max(BigDecimal.ZERO)));
        ExpenseHistory history = new ExpenseHistory(firstMonth, currentMonth.minusMonths(1), total, byCategory);

        String monthYear = month.format(MONTH_YEAR_FORMAT);
        List<Forecast> current = this.forecastRepository.findByUserIdAndMonthYear(userId, monthYear);
        Optional<ForecastResult> result = this.provider.forecast(history, month);
        if (result.isEmpty()) {
            // Sem dados suficientes agora: previsoes antigas do mes deixam de valer.
            if (!current.isEmpty()) {
                this.forecastRepository.deleteAll(current);
            }
            return List.of();
        }
        return this.upsert(userId, monthYear, result.get(), current);
    }

    /**
     * Forecast gravado do usuario para o mes (yyyy-MM; nulo = mes atual em Sao Paulo). Sem linha gravada, gera sob
     * demanda (so consulta o banco, sem HTTP). Sem dados suficientes: total nulo e insufficientData=true.
     * Mes invalido, anterior a 2000 ou mais de 12 meses no futuro: 400.
     */
    @Transactional
    public ForecastResponseDTO findForUser(UUID userId, String month) {
        YearMonth currentMonth = YearMonth.now(this.clock.withZone(SAO_PAULO));
        YearMonth target = this.parseMonth(month, currentMonth);
        String monthYear = target.format(MONTH_YEAR_FORMAT);
        List<Forecast> rows = this.forecastRepository.findByUserIdAndMonthYear(userId, monthYear);
        if (rows.isEmpty()) {
            rows = this.generateForUser(userId, target);
        }
        return ForecastResponseDTO.of(target.toString(), rows);
    }

    private YearMonth parseMonth(String month, YearMonth currentMonth) {
        if (month == null || month.isBlank()) {
            return currentMonth;
        }
        YearMonth target;
        try {
            target = YearMonth.parse(month.trim());
        } catch (DateTimeParseException e) {
            throw new BadRequestException("Mes invalido: use o formato yyyy-MM");
        }
        if (target.isBefore(EARLIEST_MONTH) || target.isAfter(currentMonth.plusMonths(MAX_MONTHS_AHEAD))) {
            throw new BadRequestException("Mes fora do intervalo permitido");
        }
        return target;
    }

    /**
     * Total previsto do mes para o orcamento (job mensal). Roda em transacao propria (REQUIRES_NEW): se o calculo
     * falhar, so ela e revertida e o lote do chamador segue. Vazio quando nao ha dados suficientes.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<BigDecimal> generateTotalForUser(UUID userId, YearMonth month) {
        return this.generateForUser(userId, month).stream()
                .filter(f -> f.getCategory() == null)
                .map(Forecast::getPredictedAmount)
                .findFirst();
    }

    private List<Forecast> upsert(UUID userId, String monthYear, ForecastResult result, List<Forecast> current) {
        User user = this.userRepository.getReferenceById(userId);
        Map<UUID, Forecast> existing = new HashMap<>();
        Forecast existingTotal = null;
        for (Forecast f : current) {
            if (f.getCategory() == null) {
                existingTotal = f;
            } else {
                existing.put(f.getCategory().getId(), f);
            }
        }

        // Categoria que saiu do resultado (lancamentos apagados ou recategorizados) nao fica com valor velho.
        List<Forecast> stale = existing.entrySet().stream()
                .filter(e -> !result.byCategory().containsKey(e.getKey()))
                .map(Map.Entry::getValue)
                .toList();
        if (!stale.isEmpty()) {
            this.forecastRepository.deleteAll(stale);
        }

        List<Forecast> toSave = new ArrayList<>();
        toSave.add(this.fill(existingTotal, user, null, monthYear, result.total(), result.historyMonths()));
        result.byCategory().forEach((categoryId, line) -> {
            Category category = this.categoryRepository.getReferenceById(categoryId);
            toSave.add(this.fill(existing.get(categoryId), user, category, monthYear, line, result.historyMonths()));
        });
        return this.forecastRepository.saveAll(toSave);
    }

    private Forecast fill(Forecast current, User user, Category category, String monthYear,
                          ForecastResult.Line line, int historyMonths) {
        Forecast f = current != null ? current : new Forecast();
        f.setUser(user);
        f.setCategory(category);
        f.setMonthYear(monthYear);
        f.setPredictedAmount(line.amount());
        f.setMethod(line.method());
        f.setHistoryMonths(historyMonths);
        return f;
    }
}
