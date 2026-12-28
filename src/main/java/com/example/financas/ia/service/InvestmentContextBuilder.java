package com.example.financas.ia.service;

import com.example.financas.investment.domain.dto.InvestorAnswersDTO;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.repository.InvestmentPositionRepository;
import com.example.financas.investment.repository.InvestorProfileRepository;
import com.example.financas.investment.service.InvestmentService;
import com.example.financas.shared.money.BrFormat;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Contexto do agente de investimentos: total, percentuais, nome tratado, tipo, taxa e vencimento das posicoes, e o
 * nivel de experiencia respondido no perfil. Nunca titular, instituicao, numero, codigo interno nem dado de conta ou transacao.
 */
@Service
public class InvestmentContextBuilder {

    static final int MAX_POSITIONS = 20;
    private static final int MAX_NAME = 60;
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private final InvestmentPositionRepository positionRepository;
    private final InvestorProfileRepository profileRepository;

    public InvestmentContextBuilder(InvestmentPositionRepository positionRepository,
                                    InvestorProfileRepository profileRepository) {
        this.positionRepository = positionRepository;
        this.profileRepository = profileRepository;
    }

    /** Transacao somente leitura, fechada ao retornar (antes de qualquer chamada ao modelo). */
    @Transactional(readOnly = true)
    public String build(UUID userId) {
        StringBuilder sb = new StringBuilder();
        sb.append("Experiência com investimentos: ").append(profileRepository.findByUserIdAndDeletedAtIsNull(userId)
                .map(p -> experience(p.getExperience())).orElse(experience(null))).append('\n');
        appendPortfolio(sb, positionRepository.findByUserIdAndDeletedAtIsNullOrderByBalanceDescIdAsc(userId));
        return sb.toString();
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
}
