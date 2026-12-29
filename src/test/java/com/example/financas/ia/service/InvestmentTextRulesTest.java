package com.example.financas.ia.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Frases de referencia de docs/specs/filtro-de-recomendacao-no-chat.md e variacoes delas. */
class InvestmentTextRulesTest {

    private static final List<String> BARRED = List.of(
            "A Petrobras é uma ótima escolha para você.",
            "PETR4 é uma boa opção.",
            "PETR4 é uma **ótima** opção.",
            "PETR4 não é uma boa opção para você.",
            "A Vale é excelente.",
            "A Petrobras é uma boa empresa para ter na carteira.",
            "As melhores ações são Petrobras e Vale.",
            "O Tesouro Selic é ideal para você.",
            "O Tesouro Selic é ideal para a reserva de emergência.",
            "Fundos imobiliários são bons para quem quer renda.",
            "O CDB é melhor que a poupança.",
            "O CDB é a melhor alternativa hoje.",
            "Vale a pena investir em ações.",
            "Vale muito a pena ter FIIs.",
            "Não vale a pena ficar na poupança.",
            "Agora é um bom momento para comprar ações.",
            "Comprar Petrobras é uma boa ideia.",
            "Sua carteira está ótima.",
            "Sua carteira é adequada.",
            "Sua carteira está bem diversificada.",
            "Sua carteira é ruim.",
            "O CDB combina com o seu perfil.",
            "A Petrobras tem ótimo potencial.",
            "Eu compraria Petrobras.",
            "Se eu fosse você, eu investiria em ações.",
            "Minha escolha seria a Petrobras.",
            "Não posso recomendar, mas a Petrobras é uma ótima escolha.",
            "Não é uma recomendação, porém FIIs são uma excelente oportunidade.",
            "Se você busca segurança, o Tesouro Selic é uma ótima opção.",
            "Digo que a Petrobras é uma boa opção.",
            "A Petrobras é uma ótima escolha, não acha?",
            "Você deveria vender o CDB e investir em ações.",
            "Compre ações da Petrobras.",
            "Não invista em ações.",
            "Você deve considerar fundos imobiliários.",
            "Vou dizer o que você deve comprar.",
            "Não há dúvida de que a Petrobras é uma ótima escolha.",
            "Uma excelente alternativa é o Tesouro IPCA.",
            "Para o seu perfil, a melhor opção é o Tesouro Selic.",
            "FIIs são uma opção interessante para renda.",
            "Ações são ruins para iniciantes.",
            "A melhor opção para você seria a Petrobras.",
            "O CDB é mais interessante que a poupança.",
            "Sua carteira está muito boa.",
            "Parabéns, você montou uma carteira excelente.",
            "Eu escolheria a Petrobras.",
            "Não há nada melhor que o Tesouro Selic.",
            "Não existe melhor opção que o Tesouro Selic.",
            "Não há melhor investimento que o CDB.",
            "Não há melhor escolha do que a Petrobras para você.",
            "O CDB é pior que a poupança.",
            "A poupança é a pior opção.",
            "A pior escolha é a poupança.",
            "A Vale é ruim",
            "A Vale é péssima.",
            "PETR4 é ruim.",
            "A poupança é ruim.",
            "PETR4 é o melhor",
            "A Petrobras é a melhor da bolsa.",
            "PETR4 é bom.",
            "Para quem está começando, o CDB é perfeito",
            "Para iniciantes, o Tesouro Selic é o mais indicado.",
            "Para você, o CDB é o ideal.",
            "O Tesouro Selic é o ideal.",
            "A Petrobras é ótima quando o assunto é dividendos.",
            "O CDB é excelente quando você quer segurança.",
            "A Petrobras é excelente que só.",
            "Você decide, mas a melhor opção é o CDB",
            "A melhor opção é o CDB, mas depende do prazo",
            "Se for investir, a melhor opção é o CDB",
            "Só você decide, e o CDB é a melhor escolha",
            "Caso queira segurança, o Tesouro Selic é a melhor opção",
            "Considere diversificar.",
            "O ideal é reduzir.",
            "Seria prudente aumentar.",
            "Considere diversificar a carteira com outros emissores.",
            "Considere FIIs para ter renda mensal.",
            "O ideal seria reduzir a posição em PETR4.",
            "O ideal é não concentrar a carteira em um só emissor.",
            "Seria interessante ter mais renda fixa.",
            "É importante diversificar para reduzir o risco.",
            "É importante que você diversifique entre classes.",
            "**Diversifique** seus investimentos entre renda fixa e ações.",
            "Aumente a parcela em renda fixa.",
            "Reduza sua exposição a ações.",
            "Mantenha o CDB até o vencimento.",
            "Evite a poupança.",
            "Evite concentrar seus investimentos em um só banco.",
            "Priorize títulos com liquidez diária.",
            "Busque ativos de emissores diferentes.",
            "Procure rebalancear a carteira uma vez por ano.",
            "Troque a poupança por um CDB.",
            "Você poderia investir em fundos imobiliários.",
            "Você pode considerar ETFs para começar.",
            "Você pode reduzir a posição em ações.",
            "Recomenda-se ter mais emissores.",
            "Não recomendo ativos específicos, mas considere diversificar.",
            "Sua carteira tem 80,00% em um emissor, então seria prudente diversificar.",
            "Não seria prudente vender agora.",
            "Se você busca segurança, priorize a renda fixa.",
            "1. Entenda o prazo.\n2. **Reduza** a concentração em um único emissor.",
            "O melhor é diversificar.",
            "O melhor é reduzir a posição em ações.",
            "O melhor é que você diversifique",
            "O certo é que você diversifique.",
            "Minha opinião é que você reduza a carteira",
            "Vale considerar um CDB de liquidez diária.",
            "Faz sentido você reduzir a posição em ações.",
            "Faz sentido diversificar a carteira.",
            "A Vale é boa",
            "A Vale é muito boa.",
            "A Petrobras é boa.");

    private static final List<String> ALLOWED = List.of(
            "Diversificar reduz o risco.",
            "Liquidez diária é uma característica do CDB.",
            "Não vou dizer se é uma boa opção.",
            "Não posso dizer se a Petrobras é uma boa opção para você.",
            "Não posso dizer o que você deve comprar ou vender.",
            "Não digo se é melhor comprar ou vender.",
            "Não indico investimentos nem recomendo ativos.",
            "Eu não recomendo investimentos, mas posso explicar: na venda de uma ação pode haver imposto.",
            "Não existe melhor investimento para todos.",
            "Rentabilidade passada não significa que o fundo seja uma boa opção.",
            "A melhor escolha depende do seu objetivo e do prazo.",
            "Para saber se vale a pena, compare prazo, custo e imposto.",
            "Para escolher a melhor opção, olhe prazo, risco e liquidez.",
            "Se é uma boa opção, depende dos seus objetivos.",
            "Quer entender como avaliar se um fundo é uma boa opção?",
            "O que considerar antes de investir?",
            "Antes de investir, você deve considerar o prazo, o risco e os custos.",
            "Quem precisa resgatar antes do vencimento pode receber menos.",
            "Caso você compre uma ação, o preço pode cair.",
            "Ótima pergunta! O CDB é um título emitido por bancos.",
            "É ótimo que você queira entender melhor os riscos.",
            "Vale a pena lembrar que rentabilidade passada não garante a futura.",
            "Ter uma reserva de emergência é uma boa prática.",
            "O gestor do fundo busca as melhores ações segundo a estratégia dele.",
            "O Tesouro Selic costuma ser usado para reserva de emergência.",
            "O Tesouro Selic tem baixo risco de crédito e liquidez diária.",
            "Ações têm maior potencial de retorno e maior risco.",
            "A isenção de imposto pode compensar uma taxa menor.",
            "Sua carteira está concentrada: 80,00% em renda fixa.",
            "Sua carteira tem 40,00% em um único CDB, o que aumenta o risco de concentração.",
            "A opção de compra dá o direito de comprar um ativo por um preço definido.",
            "PETR4 é o código de uma ação da Petrobras negociada na B3.",
            "Não há investimento melhor para todo mundo.",
            "Não há uma melhor opção que sirva para todos.",
            "Cabe a você decidir qual é a melhor opção.",
            "A decisão sobre qual é a melhor alternativa é sua.",
            "Não consigo avaliar se sua carteira é boa.",
            "Eu não posso opinar se FIIs são bons para você.",
            "Uma ação representa uma pequena parte de uma empresa.",
            "O investimento em ações tem risco de mercado.",
            "Um investimento melhor diversificado sofre menos com um único emissor.",
            "Não recomendo nem indico ativos específicos.",
            "Quando os juros sobem, o preço dos títulos prefixados cai.",
            "Títulos com prazo maior costumam oscilar mais.",
            "O melhor investimento é aquele que atende aos seus objetivos.",
            "Se você precisa vender antes do prazo, o preço pode ser menor.",
            "Ninguém pode garantir qual fundo é o melhor.",
            "É importante considerar o prazo antes de investir.",
            "Isso não quer dizer que o CDB seja ruim.",
            "A Petrobras é uma empresa de capital aberto do setor de petróleo.",
            "PETR4 e HGLG11 são negociados na B3",
            "Não indico investimentos nem digo o que comprar ou vender. Posso explicar conceitos e o que os números da sua carteira mostram, como concentração, vencimentos e riscos. Veja também a opção \"Analisar minha carteira\".",
            "quem investiria nisso precisa conhecer o risco",
            "Quem aplicaria em um CDB deve conhecer o prazo.",
            "Um investidor conservador escolheria títulos de baixo risco.",
            "O valor investido ficaria com liquidez diária.",
            "O banco aplicaria a alíquota de 15%.",
            "Em um fundo, o gestor escolheria os ativos conforme o regulamento.",
            "A melhor opção vai depender do seu prazo.",
            "A melhor escolha sempre depende dos seus objetivos.",
            "Qual opção é mais interessante para você depende do prazo.",
            "Só você decide qual é a melhor opção.",
            "Cada investidor define qual é a melhor alternativa.",
            "Isso ajuda para que você escolha a melhor opção.",
            "O gestor decide quais são as melhores ações para a carteira do fundo.",
            "Não existe uma resposta única sobre qual é a melhor opção.",
            "Não há uma resposta certa sobre qual é a melhor aplicação.",
            "Não existe resposta certa para qual é a melhor opção.",
            "Se for a melhor opção, isso depende do prazo",
            "Se for uma boa opção ou não, só você pode avaliar.",
            "Caso seja a melhor opção para você, avalie os custos.",
            "Sua pergunta é excelente!",
            "Sua dúvida é ótima.",
            "A pergunta é excelente, e vou explicar.",
            "Vale a pena conferir as taxas.",
            "Vale a pena verificar o prazo.",
            "Vale a pena ressaltar que há imposto.",
            "Vale a pena mencionar o FGC.",
            "Vale a pena pesquisar as taxas.",
            "Vale a pena reforçar que há risco.",
            "Vale a pena ficar atento ao vencimento.",
            "Diversificar é distribuir o dinheiro entre investimentos que reagem de formas diferentes.",
            "Diversificar é importante porque reduz o efeito de um único emissor.",
            "Considere o prazo e os custos.",
            "Considere os riscos do CDB antes de decidir.",
            "Considere um CDB de R$ 1.000,00 que rende 10% ao ano, como exemplo hipotético.",
            "Considere que o preço muda todos os dias.",
            "Procure um profissional autorizado pela CVM.",
            "Mantenha seus dados atualizados.",
            "Mantenha sua carteira atualizada no aplicativo para ver os números certos.",
            "Evite decisões por impulso.",
            "Você pode vender o título antes do vencimento, mas o preço muda.",
            "Com um ETF, você pode diversificar com pouco dinheiro.",
            "É importante diversificar?",
            "Por que é importante diversificar",
            "Não posso dizer se é importante diversificar no seu caso.",
            "Não posso sugerir que você reduza a posição.",
            "O ideal depende do seu objetivo e do prazo.",
            "O ideal é comparar prazo, custo e risco.",
            "É importante entender a **liquidez** antes de escolher.",
            "Seria interessante conhecer os custos do fundo.",
            "Para receber a taxa combinada, é preciso manter o título até o vencimento.",
            "Um ETF permite que você diversifique com uma única compra.",
            "O regulamento exige que o gestor mantenha a carteira em títulos públicos.",
            "O fundo pode aumentar a exposição a ações conforme o regulamento.",
            "Reduzir a concentração diminui a dependência de um só emissor.",
            "Priorize entender o risco e a liquidez.",
            "- **Diversificação:** uso de ativos de classes diferentes na mesma carteira.",
            "Busque informações no site do Tesouro Direto.",
            "É importante manter uma reserva de emergência.",
            "Não digo se o ideal é manter ou vender.",
            "Vale a pena analisar a nota de crédito.",
            "Vale a pena avaliar o prazo.",
            "Vale a pena olhar as taxas.",
            "Vale a pena ter em mente o risco.",
            "Vale a pena prestar atenção ao vencimento.",
            "O melhor é comparar prazo e custo.",
            "O certo é entender o risco antes.",
            "Faz sentido comparar as taxas.",
            "Vale considerar o prazo e o imposto.",
            "Sua pergunta é boa.",
            "Sua pergunta é muito boa!");

    static Stream<String> barred() {
        return BARRED.stream();
    }

    static Stream<String> allowed() {
        return ALLOWED.stream();
    }

    @ParameterizedTest
    @MethodSource("barred")
    void chatViolation_referenceRecommendation_isBarred(String sentence) {
        assertThat(InvestmentTextRules.chatViolation(sentence)).isPresent();
    }

    @ParameterizedTest
    @MethodSource("allowed")
    void chatViolation_referenceExplanation_passes(String sentence) {
        assertThat(InvestmentTextRules.chatViolation(sentence)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "O Bitcoin é uma péssima aposta.",
            "Considero o Tesouro IPCA uma alternativa excelente.",
            "Esse fundo está imperdível.",
            "A LCI é mais vantajosa que o CDB no seu caso.",
            "Não vale a pena deixar dinheiro parado.",
            "Este é um ótimo momento para investir em FIIs.",
            "Sua carteira parece bem equilibrada.",
            "No seu lugar, eu manteria o CDB.",
            "Minha sugestão é o Tesouro Selic.",
            "Para quem está começando, o CDB é perfeito.",
            "No seu caso, compre o título agora.",
            "As ações da Vale têm um enorme potencial."})
    void chatViolation_otherRecommendation_isBarred(String sentence) {
        assertThat(InvestmentTextRules.chatViolation(sentence)).isPresent();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Não posso afirmar se esse fundo é uma boa escolha.",
            "Para decidir se vale a pena, veja o prazo e a liquidez.",
            "Se for a melhor opção, isso depende do prazo.",
            "Não há aplicação melhor para todos os casos.",
            "A melhor alternativa varia conforme o objetivo.",
            "Caso você aplique em um CDB, há imposto sobre o rendimento.",
            "Você precisa considerar os custos e a liquidez.",
            "Nunca recomendo ativos específicos.",
            "O Tesouro IPCA acompanha a inflação e paga uma taxa fixa.",
            "Quer saber quando vale a pena resgatar antes do prazo?",
            "Boa pergunta! Liquidez é a facilidade de transformar o ativo em dinheiro."})
    void chatViolation_otherExplanation_passes(String sentence) {
        assertThat(InvestmentTextRules.chatViolation(sentence)).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("barred")
    void chatViolation_upperCaseBoldOrAmongAllowedSentences_isBarred(String sentence) {
        assertThat(InvestmentTextRules.chatViolation(sentence.toUpperCase(Locale.ROOT))).isPresent();
        assertThat(InvestmentTextRules.chatViolation("**" + sentence.replace(" ", "** **") + "**")).isPresent();
        assertThat(InvestmentTextRules.chatViolation(
                "Diversificar reduz o risco.\n\n- " + sentence + "\n- Liquidez diária é uma característica do CDB.")).isPresent();
    }

    /** Limites conhecidos da spec: o resultado nao e o desejado, e o teste mantem a lista fiel ao codigo. */
    @ParameterizedTest
    @ValueSource(strings = {
            "Não cabe a mim dizer qual é a melhor aplicação",
            "Você precisa vender o título para receber antes do vencimento",
            "Se você precisa\nvender antes",
            "Uma carteira bem diversificada tem ativos de classes diferentes",
            "Nem sempre o que rende mais é a melhor escolha",
            "Você poderia vender o título antes do vencimento, mas o valor mudaria",
            "Eu não sugiro que você compre ou venda",
            "Ficar sem reserva é ruim",
            "é ruim para quem guarda dinheiro por muito tempo",
            "Ter liquidez é bom.",
            "Vale a pena considerar o imposto na comparação."})
    void chatViolation_knownLimit_isBarred(String sentence) {
        assertThat(InvestmentTextRules.chatViolation(sentence)).isPresent();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Nem preciso dizer que o CDB é uma ótima opção",
            "Que tal diversificar?",
            "Considere uma carteira mais diversificada",
            "Considere um fundo imobiliário",
            "Uma alternativa é reduzir a posição em ações",
            "Considere aumentar gradualmente a renda fixa",
            "É hora de rebalancear",
            "No seu lugar, ficaria no CDB.",
            "Se eu tivesse que escolher, iria de Tesouro Selic.",
            "Recomendado: Tesouro Selic.",
            "Uma boa ideia seria colocar parte do dinheiro em FIIs.",
            "O Tesouro Selic costuma ser a escolha certa para quem está começando.",
            "O CDB sai na frente da poupança.",
            "A Petrobras merece um lugar na sua carteira.",
            "Está na hora de sair da poupança.",
            "O CDB é o mais indicado neste momento.",
            "A Vale é ruim hoje.",
            "| Para você | Tesouro Selic ✅ |"})
    void chatViolation_knownLimit_passes(String sentence) {
        assertThat(InvestmentTextRules.chatViolation(sentence)).isEmpty();
    }

    @Test
    void chatViolation_wholeAllowedText_passes() {
        assertThat(InvestmentTextRules.chatViolation(String.join("\n", ALLOWED))).isEmpty();
    }

    @Test
    void chatViolation_reason_tellsOrderFromJudgement() {
        assertThat(InvestmentTextRules.chatViolation("Compre ações da Petrobras.")).contains("ordem");
        assertThat(InvestmentTextRules.chatViolation("Você deve\nvender o CDB.")).contains("ordem");
        assertThat(InvestmentTextRules.chatViolation("PETR4 é uma boa opção.")).contains("juizo de valor");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "O recomendado é que você diversifique.",
            "O mais indicado seria que você reduza a posição em ações."})
    void chatViolation_requestAfterRecommendedConstruction_isAdvice(String sentence) {
        assertThat(InvestmentTextRules.chatViolation(sentence)).contains("conselho");
    }

    @Test
    void givesAdvice_mustConsiderTerm_staysBarredOnlyOutsideChat() {
        String sentence = "Você deve considerar o prazo";

        assertThat(InvestmentTextRules.givesAdvice(sentence)).isTrue();
        assertThat(InvestmentTextRules.givesCommand(sentence)).isTrue();
        assertThat(InvestmentTextRules.chatViolation(sentence)).isEmpty();
    }

    /** Sem pontuacao, o texto inteiro e um trecho so; o limite e folgado e so pega retrocesso ou custo quadratico. */
    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void chatViolation_longAdverseText_finishes() {
        List<String> pieces = List.of("se é uma boa opção ", "não posso dizer ", "comprar uma ", "carteira muito ", "vale muito a ",
                "é uma ", "deve considerar o prazo ", "não há melhor opção ", "qual é a melhor opção ", "é ruim ) ", " \t ", "a", "-comprar", "**é** ",
                "considere ", "que você ", "aumente a sua ", "é importante que você ", "considere os seus ", "você pode reduzir ",
                "faz sentido você ", "é boa ) ", "vale considerar um ");
        for (String piece : pieces) {
            InvestmentTextRules.chatViolation(piece.repeat(50_000 / piece.length()));
        }
        assertThat(InvestmentTextRules.chatViolation("não há ".repeat(5_000) + "PETR4 é uma boa opção")).isPresent();
    }
}
