package com.example.financas.ia.service;

import com.example.financas.investment.domain.dto.MentionedAssetsDTO;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO.Topic;
import com.example.financas.shared.money.BrFormat;

import java.time.Instant;
import java.time.ZoneId;

/**
 * Texto que substitui a resposta barrada pelo filtro, sem julgamento e sem nome de emissor (o texto fica na memoria e volta
 * ao modelo). Se a ultima pergunta cita ativo, mostra preco e variacao dele e resume a carteira em uma frase; senao, mostra
 * os numeros da carteira. O filtro nao o confere, entao toda versao precisa passar nele.
 */
final class InvestmentReplacementText {

    private static final String REFUSAL = "Não indico investimentos nem digo o que comprar ou vender. ";
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private InvestmentReplacementText() {
    }

    /** {@code cited}: os ativos da ultima pergunta; vazio, sem indisponibilidade, da o texto so da carteira. */
    static String of(PortfolioAnalysisDTO analysis, MentionedAssetsDTO cited, boolean marketUnavailable) {
        return cited.assets().isEmpty() && !marketUnavailable ? portfolio(analysis)
                : withAssets(analysis, cited, marketUnavailable);
    }

    private static String withAssets(PortfolioAnalysisDTO analysis, MentionedAssetsDTO cited, boolean marketUnavailable) {
        StringBuilder sb = new StringBuilder(REFUSAL).append("Dados dos ativos que você citou:\n");
        if (marketUnavailable) {
            sb.append("Os dados de mercado estão indisponíveis agora.\n");
        } else {
            cited.assets().forEach(a -> sb.append(line(a)).append('\n'));
            if (cited.truncated()) {
                sb.append("Mostro só os ").append(cited.assets().size()).append(" primeiros.\n");
            }
            cited.assets().stream().filter(MentionedAssetsDTO.Asset::found).findFirst().ifPresent(a ->
                    sb.append("Fonte: ").append(a.source()).append(", que não informa a data do preço.\n"));
        }
        if (analysis.topPositions().isEmpty()) {
            return sb.append("Ainda não há investimentos importados na sua carteira.").toString();
        }
        return sb.append("Na sua carteira, a maior posição representa ")
                .append(BrFormat.number(analysis.topPositions().getFirst().percent())).append("% do total de R$ ")
                .append(BrFormat.number(analysis.total())).append(", com dados de ").append(date(analysis.updatedAt()))
                .append('.').toString();
    }

    private static String line(MentionedAssetsDTO.Asset a) {
        if (!a.found()) {
            return "- " + a.code() + ": não encontrado no catálogo";
        }
        StringBuilder sb = new StringBuilder("- ").append(a.code()).append(": ");
        if (a.price() == null) {
            sb.append("preço não informado");
        } else {
            sb.append("R$ ").append(BrFormat.number(a.price()));
            if (a.changePercent() != null) {
                sb.append(", variação do dia de ").append(BrFormat.number(a.changePercent())).append('%');
            }
        }
        sb.append(", consulta em ").append(date(a.consultedAt()));
        return sb.append(a.priceOutdated() ? " (desatualizado)" : "").toString();
    }

    private static String date(Instant instant) {
        return BrFormat.date(instant.atZone(SAO_PAULO).toLocalDate());
    }

    private static String portfolio(PortfolioAnalysisDTO analysis) {
        if (analysis.topPositions().isEmpty()) {
            return REFUSAL + "Ainda não há investimentos importados na sua carteira. Posso explicar conceitos, como liquidez, "
                    + "prazo, risco e diversificação.";
        }
        StringBuilder sb = new StringBuilder(REFUSAL).append("Os números da sua carteira, com dados de ")
                .append(date(analysis.updatedAt())).append(", são:\n");
        sb.append("- Total: R$ ").append(BrFormat.number(analysis.total())).append('\n');
        PortfolioAnalysisDTO.Slice top = analysis.topPositions().getFirst();
        sb.append("- Maior posição: ").append(PromptSanitizer.cleanMasked(top.label(), 60, "Sem nome")).append(", com ")
                .append(BrFormat.number(top.percent())).append("% da carteira\n");
        if (!analysis.topIssuers().isEmpty()) {
            sb.append("- Maior emissor: ").append(BrFormat.number(analysis.topIssuers().getFirst().percent()))
                    .append("% da carteira\n");
        }
        // A analise so traz a observacao de vencimentos quando alguma posicao tem vencimento.
        if (analysis.observations().stream().anyMatch(o -> o.code() == Topic.MATURITIES)) {
            sb.append("- Vencimentos: ").append(String.join("; ", analysis.maturities().stream()
                    .map(m -> m.label() + ": " + BrFormat.number(m.percent()) + "%").toList())).append('\n');
        }
        return sb.append("Posso explicar o que significam concentração, prazo e liquidez. A opção \"Analisar minha carteira\" "
                + "traz os detalhes.").toString();
    }
}
