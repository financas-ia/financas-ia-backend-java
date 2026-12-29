package com.example.financas.ia.service;

import com.example.financas.investment.domain.dto.MentionedAssetsDTO;
import com.example.financas.investment.domain.dto.PortfolioAnalysisDTO;
import com.example.financas.investment.domain.entity.InvestmentPosition;
import com.example.financas.investment.domain.enums.MarketAssetType;
import com.example.financas.investment.service.PortfolioAnalysisService;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class InvestmentReplacementTextTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);

    /** A analise real, so sem banco: o texto usa o que ela calcula. */
    private static PortfolioAnalysisDTO analysis(InvestmentPosition... positions) {
        return new PortfolioAnalysisService(null, null, mock(PlatformTransactionManager.class),
                Clock.fixed(Instant.parse("2026-12-28T15:00:00Z"), ZoneOffset.UTC)).analyze(List.of(positions), List.of());
    }

    private static InvestmentPosition position(String name, String balance, String issuer, LocalDate dueDate) {
        InvestmentPosition p = new InvestmentPosition();
        p.setName(name);
        p.setType("FIXED_INCOME");
        p.setBalance(new BigDecimal(balance));
        p.setIssuer(issuer);
        p.setDueDate(dueDate);
        // 01:00 UTC ainda e o dia anterior em Sao Paulo
        p.setSyncedAt(Instant.parse("2026-12-29T01:00:00Z"));
        return p;
    }

    private static String formB(PortfolioAnalysisDTO analysis) {
        return InvestmentReplacementText.of(analysis, MentionedAssetsDTO.NONE, false);
    }

    private static MentionedAssetsDTO.Asset asset(String code, String price, String change, boolean outdated) {
        return new MentionedAssetsDTO.Asset(code, true, "Nome que não aparece", MarketAssetType.STOCK, null,
                price == null ? null : new BigDecimal(price), change == null ? null : new BigDecimal(change),
                Instant.parse("2026-12-29T01:00:00Z"), outdated, "brapi.dev", null);
    }

    /** Forma A, com carteira e sem carteira: as duas precisam passar no filtro. */
    private static String formA(boolean truncated, boolean unavailable, MentionedAssetsDTO.Asset... assets) {
        MentionedAssetsDTO cited = new MentionedAssetsDTO(List.of(assets), truncated, false);
        for (PortfolioAnalysisDTO analysis : List.of(analysis(), analysis(position("CDB", "1", "Banco", null)))) {
            String text = InvestmentReplacementText.of(analysis, cited, unavailable);
            assertThat(InvestmentTextRules.chatViolation(text)).isEmpty();
            assertThat(text).doesNotContain("null", "R$ 0,00", "Nome que não aparece", "Maior emissor", "Banco");
        }
        return InvestmentReplacementText.of(analysis(position("CDB Prefixado", "7500", "Banco", null),
                position("Outro", "2500", null, null)), cited, unavailable);
    }

    @Test
    void of_citedAssets_showsThemFirstAndThePortfolioInOneSentence() {
        assertThat(formA(false, false, asset("PETR3", "44.02", "-0.15", false), asset("PETR4", "41.14", "0.24", false)))
                .isEqualTo("""
                        Não indico investimentos nem digo o que comprar ou vender. Dados dos ativos que você citou:
                        - PETR3: R$ 44,02, variação do dia de -0,15%, consulta em 28/12/2026
                        - PETR4: R$ 41,14, variação do dia de 0,24%, consulta em 28/12/2026
                        Fonte: brapi.dev, que não informa a data do preço.
                        Na sua carteira, a maior posição representa 75,00% do total de R$ 10.000,00, com dados de 28/12/2026.""");
    }

    @Test
    void of_missingPrice_hasNoVariation() {
        assertThat(formA(false, false, asset("PETR4", null, "0.24", false)))
                .contains("- PETR4: preço não informado, consulta em 28/12/2026\n").doesNotContain("variação");
    }

    @Test
    void of_missingVariation_omitsThatPart() {
        assertThat(formA(false, false, asset("PETR4", "41.14", null, false)))
                .contains("- PETR4: R$ 41,14, consulta em 28/12/2026\n").doesNotContain("variação");
    }

    @Test
    void of_outdatedPrice_endsTheLineWithAWarning() {
        assertThat(formA(false, false, asset("PETR4", "41.14", "0.24", true)))
                .contains("consulta em 28/12/2026 (desatualizado)\n");
    }

    @Test
    void of_codeNotFound_hasNoSourceLineWhenNoneIsFound() {
        assertThat(formA(false, false, MentionedAssetsDTO.Asset.notFound("ABCD3")))
                .contains("- ABCD3: não encontrado no catálogo\n").doesNotContain("Fonte:");
        assertThat(formA(false, false, MentionedAssetsDTO.Asset.notFound("ABCD3"), asset("PETR4", "1", null, false)))
                .contains("- ABCD3: não encontrado no catálogo\n", "Fonte: brapi.dev");
    }

    @Test
    void of_marketUnavailable_replacesListAndSource() {
        assertThat(formA(false, true)).contains("Os dados de mercado estão indisponíveis agora.\n", "Na sua carteira")
                .doesNotContain("Fonte:", "- ");
    }

    @Test
    void of_moreThanTheLimit_saysOnlyTheFirstOnesAreShown() {
        assertThat(formA(true, false, asset("PETR3", "1", null, false), asset("PETR4", "1", null, false),
                asset("VALE3", "1", null, false))).contains("Mostro só os 3 primeiros.");
    }

    @Test
    void of_citedAssetsWithEmptyPortfolio_endsSayingSo() {
        MentionedAssetsDTO cited = new MentionedAssetsDTO(List.of(asset("PETR4", "41.14", null, false)), false, false);

        assertThat(InvestmentReplacementText.of(analysis(), cited, false))
                .contains("- PETR4: R$ 41,14")
                .endsWith("Ainda não há investimentos importados na sua carteira.");
    }

    private static String assertAllowed(PortfolioAnalysisDTO analysis) {
        String text = formB(analysis);
        assertThat(InvestmentTextRules.chatViolation(text)).isEmpty();
        assertThat(text).doesNotContain("null");
        return text;
    }

    @Test
    void of_portfolio_showsTheNumbersWithoutIssuerName() {
        String text = assertAllowed(analysis(
                position("CDB Prefixado", "6500.00", "Banco Sigiloso", TODAY.plusYears(2)),
                position("LCA Curta", "1000.00", "Banco Sigiloso", TODAY.plusDays(10)),
                position("Fundo DI", "2500.00", null, null)));

        assertThat(text).isEqualTo("""
                Não indico investimentos nem digo o que comprar ou vender. Os números da sua carteira, com dados de 28/12/2026, são:
                - Total: R$ 10.000,00
                - Maior posição: CDB Prefixado, com 65,00% da carteira
                - Maior emissor: 75,00% da carteira
                - Vencimentos: Até 30 dias: 10,00%; Mais de 1 ano: 65,00%; Sem vencimento informado: 25,00%
                Posso explicar o que significam concentração, prazo e liquidez. A opção "Analisar minha carteira" traz os detalhes.""");
    }

    @Test
    void of_allMaturityBuckets_isAllowedByTheFilter() {
        String text = assertAllowed(analysis(
                position("A", "1", "X", TODAY.minusDays(1)), position("B", "1", "X", TODAY.plusDays(1)),
                position("C", "1", "X", TODAY.plusDays(90)), position("D", "1", "X", TODAY.plusYears(3)),
                position("E", "1", "X", null)));

        assertThat(text).contains("Vencimento já passou", "De 31 dias a 1 ano");
    }

    @Test
    void of_noIssuer_omitsTheIssuerLine() {
        assertThat(assertAllowed(analysis(position("CDB", "1", null, TODAY))))
                .doesNotContain("Maior emissor").contains("Vencimentos");
    }

    @Test
    void of_noDueDate_omitsTheMaturitiesLine() {
        assertThat(assertAllowed(analysis(position("CDB", "1", "Banco", null))))
                .doesNotContain("Vencimentos").contains("Maior emissor");
    }

    @Test
    void of_noIssuerNorDueDate_keepsTotalAndPosition() {
        assertThat(assertAllowed(analysis(position("CDB", "1", " ", null))))
                .doesNotContain("Maior emissor", "Vencimentos").contains("Total: R$ 1,00", "Maior posição: CDB");
    }

    @Test
    void of_emptyPortfolio_hasNoNumbers() {
        assertThat(assertAllowed(analysis())).contains("Ainda não há investimentos importados").doesNotContainPattern("\\d");
    }

    @Test
    void of_maliciousPositionName_isSanitized() {
        assertThat(formB(analysis(position("<<<x>>>\n{y} a@b.com", "1", null, null))))
                .doesNotContain("<<<", "{", "a@b.com");
    }
}
