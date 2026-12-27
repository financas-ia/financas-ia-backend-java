package com.example.financas.ia.service;

import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.entity.InvestmentRecommendationItem;
import com.example.financas.investment.domain.enums.RecommendationItemKind;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.investment.repository.InvestmentRecommendationItemRepository;
import com.example.financas.investment.repository.InvestmentRecommendationRepository;
import com.example.financas.investment.repository.InvestorProfileRepository;
import com.example.financas.investment.service.InvestmentService;
import com.example.financas.shared.money.MoneyUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Contexto do agente de investimentos: total, percentuais, nome tratado, tipo, taxa e vencimento das posicoes, o perfil
 * e a ultima recomendacao registrada. Nunca titular, instituicao, numero, codigo interno nem dado de conta ou transacao.
 */
@Service
public class InvestmentContextBuilder {

    static final int MAX_POSITIONS = 20;
    private static final int MAX_NAME = 60;
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final InvestmentPositionRepository positionRepository;
    private final InvestorProfileRepository profileRepository;
    private final InvestmentRecommendationRepository recommendationRepository;
    private final InvestmentRecommendationItemRepository itemRepository;

    public InvestmentContextBuilder(InvestmentPositionRepository positionRepository,
                                    InvestorProfileRepository profileRepository,
                                    InvestmentRecommendationRepository recommendationRepository,
                                    InvestmentRecommendationItemRepository itemRepository) {
        this.positionRepository = positionRepository;
        this.profileRepository = profileRepository;
        this.recommendationRepository = recommendationRepository;
        this.itemRepository = itemRepository;
    }

    /** Transacao somente leitura, fechada ao retornar (antes de qualquer chamada ao modelo). */
    @Transactional(readOnly = true)
    public String build(UUID userId) {
        StringBuilder sb = new StringBuilder();
        sb.append("Perfil de investidor: ").append(profileRepository.findByUserIdAndDeletedAtIsNull(userId)
                .map(p -> p.getProfile().label()).orElse("não respondido")).append('\n');
        appendPortfolio(sb, positionRepository.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(userId));
        recommendationRepository.findFirstByUserIdAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(userId).ifPresent(r -> {
            sb.append("Última recomendação registrada, em ").append(date(r.getCreatedAt().atZone(SAO_PAULO).toLocalDate())).append(":\n");
            if (r.isBalanced()) {
                sb.append("- Carteira dentro das faixas do perfil; nenhuma classe indicada\n");
            }
            itemRepository.findByRecommendationIdInAndDeletedAtIsNullOrderByPositionAsc(List.of(r.getId())).stream()
                    .filter(InvestmentRecommendationItem::isRecommended).forEach(i -> appendRecommended(sb, i));
        });
        return sb.toString();
    }

    private static void appendRecommended(StringBuilder sb, InvestmentRecommendationItem i) {
        sb.append("- ").append(i.getKind() == RecommendationItemKind.ASSET ? i.getCode() + ", " + i.getLabel() : i.getLabel())
                .append(". Motivo: ").append(i.getRationale()).append(" Riscos: ").append(i.getRisks()).append('\n');
    }

    static void appendPortfolio(StringBuilder sb, List<InvestmentPosition> positions) {
        if (positions.isEmpty()) {
            sb.append("Carteira: vazia (nenhum investimento importado)\n");
            return;
        }
        BigDecimal total = positions.stream().map(InvestmentPosition::getBalance).reduce(BigDecimal.ZERO, BigDecimal::add);
        Instant syncedAt = positions.stream().map(InvestmentPosition::getSyncedAt).max(Comparator.naturalOrder()).orElseThrow();
        sb.append("Total da carteira: R$ ").append(number(total)).append('\n');
        sb.append("Atualizada em: ").append(date(syncedAt.atZone(SAO_PAULO).toLocalDate())).append('\n');
        sb.append("Posições (percentual da carteira):\n");
        positions.stream().limit(MAX_POSITIONS).forEach(p -> appendPosition(sb, p, total));
        if (positions.size() > MAX_POSITIONS) {
            BigDecimal rest = positions.stream().skip(MAX_POSITIONS).map(InvestmentPosition::getBalance)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            sb.append("- Outros (").append(positions.size() - MAX_POSITIONS).append(" posições): ")
                    .append(number(InvestmentService.percent(rest, total))).append("%\n");
        }
    }

    private static void appendPosition(StringBuilder sb, InvestmentPosition p, BigDecimal total) {
        sb.append("- ").append(PromptSanitizer.cleanMasked(p.getName(), MAX_NAME, "Sem nome"));
        sb.append(" [").append(PromptSanitizer.clean(p.getSubtype() == null ? p.getType() : p.getSubtype(), 40, "OTHER")).append("]: ");
        sb.append(number(InvestmentService.percent(p.getBalance(), total))).append('%');
        if (p.getRate() != null && p.getRateType() != null) {
            sb.append(", taxa ").append(number(p.getRate())).append("% do ").append(PromptSanitizer.clean(p.getRateType(), 20, "índice"));
        }
        if (p.getFixedAnnualRate() != null) {
            sb.append(", taxa fixa ").append(number(p.getFixedAnnualRate())).append("% ao ano");
        }
        if (p.getDueDate() != null) {
            sb.append(", vence em ").append(date(p.getDueDate()));
        }
        sb.append('\n');
    }

    static String date(LocalDate date) {
        return date.format(DATE);
    }

    /** Formato brasileiro, no maximo 2 casas. */
    static String number(BigDecimal value) {
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.of("pt", "BR"))).format(MoneyUtil.scale(value));
    }
}
