package com.example.financas.ia.service;

import com.example.financas.investment.domain.dto.AssetHistoryDTO;
import com.example.financas.investment.domain.dto.InvestorAnswersDTO;
import com.example.financas.investment.domain.dto.MentionedAssetsDTO;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.entity.MarketIndicator;
import com.example.financas.investment.domain.enums.MarketAssetType;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.investment.repository.InvestorProfileRepository;
import com.example.financas.investment.service.EconomicIndicatorService;
import com.example.financas.investment.service.InvestmentService;
import com.example.financas.investment.service.MentionedAssetService;
import com.example.financas.investment.service.PortfolioAnalysisService;
import com.example.financas.shared.money.BrFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Contexto do agente de investimentos: total, percentuais, nome tratado, tipo, taxa e vencimento das posicoes, os fatos da
 * analise, o nivel de experiencia respondido no perfil, os indicadores gravados e os dados dos ativos citados. Nunca titular,
 * instituicao, emissor, numero, codigo interno nem dado de conta ou transacao.
 *
 * <p>Sem {@code @Transactional}: os indicadores e o historico usam {@code SystemContext}, que exige estar fora de transacao.
 * A falta de um dado de mercado vira aviso no contexto; falha ao ler a carteira e erro.
 */
@Service
public class InvestmentContextBuilder {

    static final int MAX_POSITIONS = 20;
    private static final int MAX_NAME = 60;
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private static final String MARKET_UNAVAILABLE = "dados de mercado indisponíveis";
    private static final Logger log = LoggerFactory.getLogger(InvestmentContextBuilder.class);

    private final InvestmentPositionRepository positionRepository;
    private final InvestorProfileRepository profileRepository;
    private final PortfolioAnalysisService analysisService;
    private final EconomicIndicatorService indicatorService;
    private final MentionedAssetService assetService;
    private final TransactionTemplate readOnly;

    public InvestmentContextBuilder(InvestmentPositionRepository positionRepository,
                                    InvestorProfileRepository profileRepository, PortfolioAnalysisService analysisService,
                                    EconomicIndicatorService indicatorService, MentionedAssetService assetService,
                                    PlatformTransactionManager transactionManager) {
        this.positionRepository = positionRepository;
        this.profileRepository = profileRepository;
        this.analysisService = analysisService;
        this.indicatorService = indicatorService;
        this.assetService = assetService;
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
    }

    /**
     * {@code text} vai ao modelo. O resto e para o texto fixo, com os mesmos dados ja lidos: {@code portfolio}; {@code cited},
     * os ativos da ultima pergunta (os herdados de uma anterior ficam de fora); e {@code citedUnavailable}, quando ela cita
     * ativo e o dado de mercado nao pode ser lido.
     */
    public record InvestmentContext(String text, PortfolioAnalysisDTO portfolio, MentionedAssetsDTO cited,
                                    boolean citedUnavailable) {
    }

    /** {@code previousQuestions}: perguntas anteriores a este agente, da mais antiga para a mais recente. */
    public InvestmentContext build(UUID userId, String question, List<String> previousQuestions) {
        // Transacao curta, fechada antes dos dados de mercado e da chamada ao modelo.
        UserData data = Objects.requireNonNull(readOnly.execute(status -> new UserData(
                profileRepository.findByUserIdAndDeletedAtIsNull(userId).map(p -> experience(p.getExperience()))
                        .orElse(experience(null)),
                positionRepository.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(userId))));

        Optional<List<MarketIndicator>> indicators = market(indicatorService::stored);
        PortfolioAnalysisDTO analysis = analysisService.analyze(data.positions(), indicators.orElse(List.of()));

        StringBuilder sb = new StringBuilder();
        sb.append("Experiência com investimentos: ").append(data.experience()).append('\n');
        appendPortfolio(sb, data.positions());
        appendAnalysis(sb, analysis);
        appendIndicators(sb, indicators.isPresent() ? analysis.indicators() : null);
        Optional<MentionedAssetsDTO> mentioned = market(() -> assetService.find(question, previousQuestions));
        mentioned.ifPresentOrElse(assets -> appendAssets(sb, assets),
                () -> sb.append("Dados de mercado dos ativos: ").append(MARKET_UNAVAILABLE).append('\n'));
        return new InvestmentContext(sb.toString(), analysis,
                mentioned.filter(m -> !m.fromPreviousQuestion()).orElse(MentionedAssetsDTO.NONE),
                mentioned.isEmpty() && MentionedAssetService.cites(question));
    }

    /** Vazio: a leitura falhou. So o tipo da falha vai ao log. */
    private static <T> Optional<T> market(Supplier<T> read) {
        try {
            return Optional.of(read.get());
        } catch (RuntimeException e) {
            log.warn("Dado de mercado nao lido para o chat: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** Serve so para adaptar a linguagem; o perfil de risco calculado nao vai ao modelo. */
    static String experience(InvestorAnswersDTO.Experience experience) {
        return switch (experience) {
            case null -> "não informada; trate como iniciante";
            case NONE -> "iniciante";
            case SOME -> "alguma experiência";
            case EXPERIENCED -> "experiente";
        };
    }

    static void appendPortfolio(StringBuilder sb, List<InvestmentPosition> positions) {
        if (positions.isEmpty()) {
            sb.append("Carteira: vazia (nenhum investimento importado)\n");
            return;
        }
        BigDecimal total = positions.stream().map(InvestmentPosition::getBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
        Instant syncedAt = positions.stream().map(InvestmentPosition::getSyncedAt).max(Comparator.naturalOrder()).orElseThrow();
        sb.append("Total da carteira: R$ ").append(BrFormat.number(total)).append('\n');
        sb.append("Atualizada em: ").append(BrFormat.date(syncedAt.atZone(SAO_PAULO).toLocalDate())).append('\n');
        sb.append("Posições (percentual da carteira):\n");
        positions.stream().limit(MAX_POSITIONS).forEach(p -> appendPosition(sb, p, total));
        if (positions.size() > MAX_POSITIONS) {
            BigDecimal rest = positions.stream().skip(MAX_POSITIONS).map(InvestmentPosition::getBalance)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            sb.append("- Outros (").append(positions.size() - MAX_POSITIONS).append(" posições): ")
                    .append(BrFormat.number(InvestmentService.percent(rest, total))).append("%\n");
        }
    }

    private static void appendPosition(StringBuilder sb, InvestmentPosition p, BigDecimal total) {
        sb.append("- ").append(PromptSanitizer.cleanMasked(p.getName(), MAX_NAME, "Sem nome"));
        sb.append(" [").append(PromptSanitizer.clean(p.getSubtype() == null ? p.getType() : p.getSubtype(), 40, "OTHER")).append("]: ");
        sb.append(BrFormat.number(InvestmentService.percent(p.getBalance(), total))).append('%');
        if (p.getRate() != null && p.getRateType() != null) {
            sb.append(", taxa ").append(BrFormat.number(p.getRate())).append("% do ").append(PromptSanitizer.clean(p.getRateType(), 20, "índice"));
        }
        if (p.getFixedAnnualRate() != null) {
            sb.append(", taxa fixa ").append(BrFormat.number(p.getFixedAnnualRate())).append("% ao ano");
        }
        if (p.getDueDate() != null) {
            sb.append(", vence em ").append(BrFormat.date(p.getDueDate()));
        }
        sb.append('\n');
    }

    private static void appendAnalysis(StringBuilder sb, PortfolioAnalysisDTO analysis) {
        if (analysis.observations().isEmpty()) {
            return;
        }
        sb.append("Análise da carteira:\n");
        analysis.observations().forEach(o -> sb.append("- ").append(o.title()).append(": ").append(o.fact()).append('\n'));
    }

    /** {@code null}: a leitura falhou. Valor com as casas da serie (o CDI ao dia some com 2). */
    private static void appendIndicators(StringBuilder sb, List<PortfolioAnalysisDTO.Indicator> indicators) {
        sb.append("Indicadores econômicos gravados: ");
        if (indicators == null) {
            sb.append(MARKET_UNAVAILABLE).append('\n');
            return;
        }
        if (indicators.isEmpty()) {
            sb.append("nenhum\n");
            return;
        }
        sb.append('\n');
        DecimalFormat value = new DecimalFormat("#,##0.00####", DecimalFormatSymbols.getInstance(Locale.of("pt", "BR")));
        indicators.forEach(i -> sb.append("- ").append(i.label()).append(": ").append(value.format(i.value()))
                .append(", referência ").append(BrFormat.date(i.referenceDate()))
                .append(", fonte ").append(i.source()).append('\n'));
    }

    private static void appendAssets(StringBuilder sb, MentionedAssetsDTO mentioned) {
        if (mentioned.assets().isEmpty()) {
            return;
        }
        sb.append("Dados de mercado dos ativos citados:\n");
        if (mentioned.fromPreviousQuestion()) {
            sb.append("Citado em pergunta anterior; use só se a última mensagem for sobre ele.\n");
        }
        mentioned.assets().forEach(a -> appendAsset(sb, a));
        if (mentioned.truncated()) {
            sb.append("Há mais ativos citados do que o limite por pergunta; parte ficou de fora.\n");
        }
    }

    private static void appendAsset(StringBuilder sb, MentionedAssetsDTO.Asset a) {
        sb.append("Ativo ").append(PromptSanitizer.clean(a.code(), 12, "sem código"));
        if (!a.found()) {
            sb.append(": código não encontrado no catálogo\n");
            return;
        }
        sb.append("\n- Nome: ").append(PromptSanitizer.cleanMasked(a.name(), MAX_NAME, "Sem nome"))
                .append("; tipo: ").append(type(a.type()))
                .append("; setor: ").append(PromptSanitizer.clean(a.sector(), 80, "não informado")).append('\n');
        String consulted = " (consultado em " + BrFormat.date(a.consultedAt().atZone(SAO_PAULO).toLocalDate()) + ", fonte "
                + a.source() + "; a fonte não informa a data do preço" + (a.priceOutdated() ? "; desatualizado" : "") + ")\n";
        sb.append("- Preço: ").append(a.price() == null ? "não informado" : "R$ " + BrFormat.number(a.price())).append(consulted);
        sb.append("- Variação do dia: ").append(percent(a.changePercent())).append(consulted);
        appendHistory(sb, a.history());
    }

    private static void appendHistory(StringBuilder sb, MentionedAssetsDTO.History h) {
        if (h.first() == null) {
            sb.append(h.status() == AssetHistoryDTO.Status.PENDING
                    ? "- Histórico: sendo buscado; pode estar disponível em instantes\n"
                    : "- Histórico: indisponível agora\n");
            return;
        }
        sb.append("- Histórico de fechamentos (fonte ").append(h.source()).append(h.outdated() ? "; desatualizado" : "")
                .append("): primeiro ").append(point(h.first())).append("; último ").append(point(h.last()));
        if (h.periodChange() != null) {
            sb.append("; variação no período ").append(percent(h.periodChange()));
        }
        if (h.monthChange() != null) {
            sb.append("; variação em cerca de 30 dias ").append(percent(h.monthChange()));
        }
        sb.append("; mínima ").append(point(h.min())).append("; máxima ").append(point(h.max())).append('\n');
        sb.append("- Os fechamentos não são ajustados: desdobramentos e proventos podem distorcer a variação.\n");
    }

    private static String point(AssetHistoryDTO.Point point) {
        return "R$ " + BrFormat.number(point.close()) + " em " + BrFormat.date(point.date());
    }

    private static String percent(BigDecimal value) {
        return value == null ? "não informado" : BrFormat.number(value) + "%";
    }

    private static String type(MarketAssetType type) {
        return switch (type) {
            case STOCK -> "Ação";
            case REAL_ESTATE_FUND -> "Fundo imobiliário";
            case ETF -> "ETF";
            case BDR -> "BDR";
        };
    }

    private record UserData(String experience, List<InvestmentPosition> positions) {
    }
}
