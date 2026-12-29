package com.example.financas.ia.service;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Confere o texto do modelo contra o contexto que ele recebeu: valor em reais, percentual e codigo de ativo so passam se ja
 * estavam la. Tambem reconhece frase que diz o que fazer com o dinheiro e, so no chat ({@link #chatViolation}), juizo de valor e conselho brando.
 * Nome de empresa por extenso nao e reconhecido. Os padroes reduzem o risco de uma recomendacao chegar a pessoa, mas nao o
 * eliminam: frase escrita de um jeito nao previsto passa.
 */
final class InvestmentTextRules {

    private static final Pattern PERCENT = Pattern.compile("(\\d[\\d.,]*)\\s*(?:%|por\\s+cento)", Pattern.CASE_INSENSITIVE);
    private static final Pattern REAIS = Pattern.compile("R\\$\\s*(\\d[\\d.,]*)|(\\d[\\d.,]*)\\s+(?:mil\\s+)?reais", Pattern.CASE_INSENSITIVE);
    /** Codigos da B3, como PETR4, HGLG11 e B3SA3. IPCA15 e indice, nao ativo. */
    private static final Pattern TICKER = Pattern.compile(
            "(?<![\\p{L}\\d])(?!IPCA)(?:[A-Z]{4}|[A-Z]\\d[A-Z]{2})\\d{1,2}(?![\\p{L}\\d])", Pattern.CASE_INSENSITIVE);

    private static final String ACTION = "(?:comprar|vender|manter|aumentar|reduzir|diminuir|trocar|resgatar|investir|aplicar|migrar"
            + "|diversificar|rebalancear|realocar|concentrar|buscar|considerar|evitar|priorizar)";
    /** Ordem ou indicacao clara; vale tambem para o chat livre. */
    private static final Pattern COMMAND = words("compre|invista|aplique|resgate\\s+(?:o|a|os|as|seu|sua|seus|suas|tudo|já)"
            + "|venda\\s+(?:seu|sua|seus|suas|tudo|já|parte)|(?<!não )(?:eu )?(?:recomendo|sugiro|aconselho|indico)"
            + "|(?:deve|deveria|precisa|convém|melhor|recomendável|aconselhável)\\s+(?:de\\s+)?" + ACTION
            + "|vale a pena " + ACTION);
    /** Na explicacao da carteira, tambem o conselho mais brando. */
    private static final Pattern SOFT_ADVICE = words("aumente|reduza|diminua|troque|migre|diversifique|rebalanceie|realoque|mantenha"
            + "|evite|priorize|considere|procure|busque|recomend\\p{L}*|suger\\p{L}*|sugir\\p{L}*|sugest\\p{L}*|aconselh\\p{L}*"
            + "|vale a pena|o ideal|(?:seria|é) (?:melhor|bom|importante|interessante|prudente) " + ACTION
            + "|você (?:pode|poderia) " + ACTION
            + "|adequad\\p{L}*|" + "(?:comprar|vender|aumentar|reduzir)\\s+(?:mais|sua|seu|suas|seus|a\\s+parcela|a\\s+exposição)");

    // Regras so do chat. As repeticoes sao limitadas e sem aninhamento, para o custo nao explodir com texto longo.

    private static final Pattern MARKDOWN = Pattern.compile("[*_`]+");
    private static final Pattern SPACES = Pattern.compile("[ \\t\\x0B\\f\\u00A0]++");
    /** Fim de trecho: pontuacao, quebra de linha ou conjuncao adversativa. A liberacao nao atravessa trechos. */
    private static final Pattern CLAUSE_END = compile("[.!?;:,\\r\\n]|(?<!\\p{L})(?:mas|porém|contudo|entretanto|no entanto|só que)(?!\\p{L})");

    private static final String COPULA = "(?:é|são|seja|sejam|será|seria|parece|parecem|está|estão)";
    /** Verbo e artigo que costumam vir antes do julgamento; fazem parte dele para as liberacoes contarem a partir dali. */
    private static final String LEAD = "(?:" + COPULA + " )?(?:(?:muito|realmente) )?(?:(?:um|uma|o|a|os|as) )?";
    private static final String BAD = "(?:má|más|mau|maus|péssim[oa]s?|ruim|ruins)";
    private static final String GOOD_OR_BAD = "(?:boa|boas|bom|bons|ótim[oa]s?|excelentes?|melhor(?:es)?|pior(?:es)?|grandes?|"
            + BAD + ")";
    private static final String CHOICE = "(?:opção|opções|escolhas?|alternativas?|oportunidades?|pedidas?|apostas?|compras?"
            + "|negócios?|investimentos?|aplicação|aplicações)";
    private static final String ASSET = "(?:ativos?|ação|ações|fundos?|papel|papéis|títulos?|empresas?|carteiras?)";

    private static final String TICKER_CODE = "(?!IPCA)(?:[A-Z]{4}|[A-Z]\\d[A-Z]{2})\\d{1,2}";
    /** Fim do trecho ou "da bolsa", "dos fundos": o adjetivo fecha a frase sobre o sujeito, sem um conceito depois. */
    private static final String CLOSES = "(?=[^\\p{L}\\p{N}]*+$| d[ao]s? )";

    /** Elogio direto; tem liberacoes proprias ({@link #releasedPraise}). */
    private static final Pattern PRAISE = words(COPULA
            + " (?:(?:muito|realmente) )?(?:ótim[oa]s?|excelentes?|imperdíve(?:l|is)|promissor(?:a|es|as)?)");

    /** "A Vale é boa"; "sua pergunta é boa" e liberado. */
    private static final Pattern GOOD = words(COPULA + " (?:(?:muito|realmente|bem) )?(?:bom|boa|bons|boas)" + CLOSES);

    private static final List<Pattern> JUDGEMENTS = List.of(
            // adjetivo + escolha, nas duas ordens ("melhor diversificado" descreve, nao julga)
            words(LEAD + GOOD_OR_BAD + " " + CHOICE),
            words(LEAD + CHOICE + " (?:(?:muito|mais|bem) )?(?:interessantes?|atraentes?|vantajos[oa]s?|boa|boas|bom|bons|ótim[oa]s?"
                    + "|excelentes?|péssim[oa]s?|ruim|ruins|pior(?:es)?|imperdíve(?:l|is)|promissor(?:a|es|as)?"
                    + "|melhor(?:es)?(?! \\p{L}{1,30}[ai]d[oa]s?(?!\\p{L})))"),
            // afirmacao sobre ativo
            words(COPULA + " (?:(?:um|uma|o|a|os|as) )?" + GOOD_OR_BAD + " " + ASSET),
            words(LEAD + "melhor(?:es)? " + ASSET + " (?:é|são|para você|do momento|hoje)"),
            PRAISE,
            GOOD,
            // critica ou veredito que fecha a frase
            words(COPULA + " (?:(?:muito|realmente|bem) )?(?:(?:o|a|os|as) )?" + BAD + CLOSES),
            words(COPULA + " (?:o|a|os|as) (?:melhor|pior)(?:es)?" + CLOSES),
            words(COPULA + " (?:muito )?(?:(?:o|a|os|as) )?(?:mais )?(?:perfeit[oa]s?|ideal|ideais|indicad[oa]s?|recomendad[oa]s?)"
                    + CLOSES),
            // com codigo de ativo nao ha conceito a explicar
            words(TICKER_CODE + " (?:é|está|parece) (?:(?:muito|realmente|bem) )?(?:(?:o|a) )?(?:bom|boa|ótim[oa]|excelente"
                    + "|melhor|pior|" + BAD + ")(?! exemplo)"),
            words("nada (?:é )?(?:melhor|pior) (?:do )?que"),
            // indicado para alguem
            words(LEAD + "(?:bom|boa|bons|boas|melhor(?:es)?|pior(?:es)?|ruim|ruins|perfeit[oa]s?|indicad[oa]s?|adequad[oa]s?|recomendad[oa]s?)"
                    + " (?:para você|ao seu|para quem|para (?:os )?iniciantes)"),
            words(LEAD + "(?:ideal|ideais) para"),
            words("(?:combina|combinam|se encaixa|se encaixam) (?:com|no|na) (?:(?:o|a) )?(?:seu|sua)"),
            // comparacao de valor
            words(COPULA + " (?:(?:muito|bem) )?(?:melhor|pior)(?:es)? (?:do )?que"),
            words(LEAD + "mais (?:interessantes?|atraentes?|vantajos[oa]s?) (?:do que|que|para)"),
            // vale a pena
            words("(?:não )?(?:vale|valem) (?:muito )?a pena"
                    + "(?! (?:lembrar|entender|conhecer|ler|comparar|observar|destacar|saber|notar|conferir|verificar|ressaltar"
                    + "|mencionar|pesquisar|reforçar|ficar atent[oa]|analisar|avaliar|olhar|checar|consultar|ter em mente"
                    + "|prestar atenção)(?!\\p{L}))"),
            words("compensam? (?:comprar|vender|investir|aplicar|resgatar|manter)"),
            // momento e ideia
            words("(?:bom|boa|melhor|ótim[oa]) (?:momento|hora) (?:para|de) (?:se )?" + ACTION),
            words(ACTION + "(?: \\S++){0,6}? (?:é|seria) (?:uma )?(?:boa|ótima|excelente|má|péssima) ideia"),
            words("(?:é|seria) (?:uma )?(?:boa|ótima|excelente|má|péssima) ideia " + ACTION),
            // carteira
            words("carteira (?:de investimentos )?(?:(?:é|está|parece|ficou|continua) )?(?:(?:muito|bem|realmente) )?"
                    + "(?:boa(?! (?:parte|parcela))|ótima|excelente|ruim|péssima|ideal|adequada|equilibrada|saudável)"),
            words("carteira (?:de investimentos )?(?:(?:é|está|parece|ficou|continua) )?(?:muito )?bem (?:diversificada|montada)"),
            // potencial
            words("(?:bom|ótimo|excelente|enorme) potencial"),
            // primeira pessoa: com "eu" ou abrindo o trecho ("quem investiria" nao e opiniao do agente)
            words("(?:eu (?:(?:não|também|até|mesmo) )?|^[^\\p{L}]*+(?:(?:e|não|também) )?)"
                    + "(?:compraria|venderia|investiria|aplicaria|escolheria|manteria|ficaria com)"),
            words("minha (?:recomendação|sugestão|dica|indicação|escolha|opinião) (?:é|seria)"));

    /** Tamanho do texto olhado antes de uma ocorrencia; a liberacao precisa estar perto dela. */
    private static final int RELEASE_WINDOW = 120;

    /** Liberacoes que precisam terminar onde a ocorrencia comeca. */
    private static final List<Pattern> RELEASES_BEFORE = List.of(
            // negacao + verbo de dizer, a ate 3 palavras
            before("(?:não|nem|nunca|sem|ninguém)(?: \\S++){0,2}? (?:dizer|digo|diz|afirm\\p{L}{0,8}|indic(?:ar|o|a|amos)|recomend\\p{L}{0,8}"
                    + "|apont\\p{L}{0,8}|opin\\p{L}{0,8}|garant\\p{L}{0,8}|signific\\p{L}{0,8}|saber|sei)(?: \\S++){0,3}? "),
            before("não (?:existe|existem|há) (?:um |uma )?(?:resposta|regra|fórmula)(?: \\S++){0,2}? (?:sobre|para) (?:se|qual|quais)"
                    + "(?: \\S++){0,3}? "),
            // verbo de avaliar + pergunta indireta
            before("(?:saber|sabe|avaliar|avalie|avalia|decidir|decida|decide|decidem|decisão|definir|defina|define|definem"
                    + "|descobrir|descubra|verificar|verifique"
                    + "|analisar|analise|entender|entenda|depende|dependem|depender|perguntar|pergunte)(?: (?:de|sobre))?"
                    + " (?:se|qual|quais|o que|quem|quando|quanto)(?: \\S++){0,3}? "),
            before("(?:escolher|encontrar|identificar|definir|avaliar|decidir) " + LEAD),
            before("para (?:que )?(?:você )?(?:escolha|encontre|identifique|defina|avalie|decida) " + LEAD),
            // o hifen evita liberar "mostra-se uma ótima opção"
            before("(?<!-)se (?:(?:for|forem|fosse) )?" + LEAD),
            // so "caso seja": "em todo caso, o melhor" nao e hipotese
            before("caso (?=sejam? )"));

    /** "Nao ha opcao melhor que X" elege X; so libera se o "que" disser para quem nenhuma serve. */
    private static final Pattern THERE_IS_NONE = before("não (?:existe|existem|há) " + LEAD);
    private static final Pattern THAN_SOMETHING = compile("(?<!\\p{L})que(?!\\p{L})(?! (?:sirva|atenda|valha|funcione|se aplique))");
    /** "Qual e mais interessante depende": a pergunta indireta e o sujeito de "depende". */
    private static final Pattern WHICH = before("(?:qual|quais)(?: \\S++){0,3}? ");
    private static final Pattern IT_DEPENDS = compile("(?<!\\p{L})(?:depende|dependem|depender|varia|variam|variar)(?!\\p{L})");

    private static final Pattern RELEASE_AFTER = compile(" (?:(?:(?:vai|vão|pode|sempre|também|geralmente) ){0,2}"
            + "(?:depende|dependem|depender|varia|variam|variar)|é aquele que|é aquela que|é o que)(?!\\p{L})");

    private static final Pattern ABOUT_A_QUESTION = before("(?:pergunta|dúvida|questão) ");
    /** "É ótimo que você pergunte": sem sujeito, abrindo o trecho ou depois de "isso". */
    private static final Pattern IMPERSONAL = compile("(?:^[^\\p{L}]*+(?:(?:e|também) )?|(?<!\\p{L})(?:isso|isto) )$");
    private static final Pattern NOT_ABOUT_AN_ASSET = compile(" (?:que|saber|ver|quando)(?!\\p{L})");

    private static final Pattern MUST_CONSIDER = compile("(?:deve|deveria|precisa)(?: de)? considerar");
    private static final Pattern HARMLESS_OBJECT = compile(" (?:(?:o|a|os|as|um|uma|seu|sua|seus|suas|alguns|algumas|outros|outras"
            + "|esses|essas|também) ){0,3}(?:prazos?|riscos?|custos?|liquidez|objetivos?|taxas?|impostos?|fator(?:es)?|pontos?)(?!\\p{L})");
    /** "Caso" conjuncao, e nao o substantivo de "no seu caso". */
    private static final String IF_CASE = "(?<!(?:no|seu|meu|neste|nesse|este|esse|cada) )caso";
    private static final Pattern NEED_IF = before("(?:quem|se você|alguém|alguém que|" + IF_CASE + "(?: você)?) ");
    private static final Pattern IMPERATIVE_IF = before("(?:" + IF_CASE + "|antes que|embora|para que)(?: você)? ");
    private static final Pattern REFUSAL = before("(?:nem|nunca|não te|não lhe) ");

    // Conselho brando (issue #215): dizer a pessoa para agir e conselho; a acao como sujeito da frase e conceito.

    private static final String HOLDING = "(?:carteiras?|portfólio|investimentos?|aplicação|aplicações|ativos?|ação|ações|fundos?|fiis?|etfs?|bdrs?"
            + "|cdbs?|lcis?|lcas?|títulos?|tesouro|poupança|renda (?:fixa|variável)|criptomoedas?|bitcoin|posição|posições"
            + "|exposição|concentração|parcela|classes?|emissor(?:es)?|" + TICKER_CODE + ")"
            + "(?! (?:sempre )?(?:atualizad|sincronizad|conectad)[oa]s?)";
    /** So artigo, possessivo, quantidade ou preposicao entre o verbo e o objeto: "considere o prazo do CDB" fala do prazo. */
    private static final String UP_TO_HOLDING = " (?:(?:o|a|os|as|um|uma|seu|sua|seus|suas|esse|essa|esses|essas|mais|menos|outros|outras"
            + "|em|no|na|nos|nas|para|por|pelo|pela) ){0,3}" + HOLDING;
    private static final String CHANGE = "(?:aumentar|reduzir|diminuir|trocar)";
    private static final String MOVE = "(?:não )?(?:(?:considerar|pensar em) )?(?:(?:comprar|vender|investir(?! tempo)|resgatar|diversificar|rebalancear|realocar)"
            + "|" + CHANGE + "(?:" + CLOSES + "|" + UP_TO_HOLDING + ")"
            + "|(?:manter|aplicar|migrar|concentrar|evitar|priorizar|buscar|ter|incluir)" + UP_TO_HOLDING + ")";
    private static final String ADVISABLE = "(?:é|seria|pode ser|talvez seja) (?:(?:muito|mais) )?(?:bom|importante|interessante|prudente|sensato"
            + "|fundamental|essencial|recomendável|recomendado|aconselhável)";
    private static final String THE_BEST = "o (?:ideal|melhor|certo|recomendado|recomendável|mais indicado) (?:é|seria)";
    private static final String REQUEST = "(?:aumente|reduza|diminua|troque|migre|mantenha|evite|priorize|busque|procure|prefira|opte"
            + "|considere(?! (?:um|uma) ))";
    /** Pedido na forma imperativa; tem liberacao propria ({@link #SUBJUNCTIVE}). */
    private static final Pattern SOFT_REQUEST = words("diversifique|rebalanceie|realoque|" + REQUEST + UP_TO_HOLDING
            + "|(?:considere|procure|busque|evite|priorize|tente) " + MOVE);
    private static final List<Pattern> SOFT = List.of(SOFT_REQUEST,
            words("(?:(?:" + THE_BEST + "|" + ADVISABLE
                    + "(?: você)?|vale|faz sentido(?: você)?|(?:recomenda|sugere|aconselha)-se"
                    + "|recomendamos|sugerimos|aconselhamos|recomendam|sugerem|você poderia) "
                    + "|você pode (?=considerar|pensar))" + MOVE),
            words("(?:recomenda-se|sugere-se|recomendamos|sugerimos|vale considerar|você (?:pode|poderia) considerar)" + UP_TO_HOLDING),
            words("você pode " + CHANGE + UP_TO_HOLDING),
            words("(?:" + THE_BEST + "|" + ADVISABLE + ") que (?:você )?(?:diversifique|rebalanceie|realoque|compre|venda|invista|resgate|"
                    + REQUEST + UP_TO_HOLDING + ")"));
    private static final Pattern SUBJUNCTIVE = before("(?:" + IF_CASE + "|embora|que)(?: \\S++){0,3}? ");
    private static final Pattern WHY = before("por que ");

    private static boolean hasSoftAdvice(String clause) {
        for (Pattern p : SOFT) {
            Matcher m = p.matcher(clause);
            while (m.find()) {
                if (!released(clause, m.start(), m.end()) && !endsAt(WHY, clause, m.start())
                        && !(p == SOFT_REQUEST && endsAt(SUBJUNCTIVE, clause, m.start()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private InvestmentTextRules() {
    }

    private static Pattern words(String alternatives) {
        return compile("(?<!\\p{L})(?:" + alternatives + ")(?!\\p{L})");
    }

    private static Pattern before(String release) {
        return compile("(?<!\\p{L})(?:" + release + ")[\"'“‘(]?$");
    }

    private static Pattern compile(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    /** Por que a resposta do chat nao pode sair: "ordem", "conselho", "juizo de valor" ou nada. */
    static Optional<String> chatViolation(String reply) {
        String text = SPACES.matcher(MARKDOWN.matcher(reply).replaceAll("")).replaceAll(" ");
        // Uma ordem partida pela quebra de linha continua sendo ordem.
        Matcher broken = COMMAND.matcher(text);
        while (broken.find()) {
            if (broken.group().indexOf('\n') >= 0) {
                return Optional.of("ordem");
            }
        }
        boolean judgement = false;
        Matcher end = CLAUSE_END.matcher(text);
        int start = 0;
        while (start < text.length()) {
            boolean found = end.find();
            String clause = text.substring(start, found ? end.start() : text.length()).strip();
            if (hasUnreleasedCommand(clause)) {
                return Optional.of("ordem");
            }
            boolean question = found && end.group().equals("?");
            if (!question && hasSoftAdvice(clause)) {
                return Optional.of("conselho");
            }
            judgement = judgement || !question && JUDGEMENTS.stream().anyMatch(p -> hasUnreleased(p, clause));
            start = found ? end.end() : text.length();
        }
        return judgement ? Optional.of("juizo de valor") : Optional.empty();
    }

    private static boolean hasUnreleased(Pattern pattern, String clause) {
        Matcher m = pattern.matcher(clause);
        while (m.find()) {
            if (!released(clause, m.start(), m.end()) && !(pattern == PRAISE && releasedPraise(clause, m.start(), m.end()))
                    && !(pattern == GOOD && endsAt(ABOUT_A_QUESTION, clause, m.start()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasUnreleasedCommand(String clause) {
        Matcher m = COMMAND.matcher(clause);
        while (m.find()) {
            if (!released(clause, m.start(), m.end()) && !releasedCommand(clause, m)) {
                return true;
            }
        }
        return false;
    }

    private static boolean released(String clause, int start, int end) {
        return RELEASES_BEFORE.stream().anyMatch(p -> endsAt(p, clause, start))
                || startsAt(RELEASE_AFTER, clause, end)
                || endsAt(THERE_IS_NONE, clause, start) && !foundAfter(THAN_SOMETHING, clause, start)
                || endsAt(WHICH, clause, start) && foundAfter(IT_DEPENDS, clause, end);
    }

    private static boolean releasedPraise(String clause, int start, int end) {
        return endsAt(ABOUT_A_QUESTION, clause, start)
                || startsAt(NOT_ABOUT_AN_ASSET, clause, end) && endsAt(IMPERSONAL, clause, start);
    }

    private static boolean startsAt(Pattern release, String clause, int position) {
        return release.matcher(clause).region(position, clause.length()).useTransparentBounds(true).lookingAt();
    }

    private static boolean foundAfter(Pattern release, String clause, int position) {
        return release.matcher(clause).region(position, Math.min(clause.length(), position + RELEASE_WINDOW))
                .useTransparentBounds(true).find();
    }

    private static boolean releasedCommand(String clause, Matcher command) {
        String order = command.group().toLowerCase(Locale.ROOT);
        if (MUST_CONSIDER.matcher(order).matches()) {
            return startsAt(HARMLESS_OBJECT, clause, command.end());
        }
        if (order.startsWith("precisa")) {
            return endsAt(NEED_IF, clause, command.start());
        }
        if (order.equals("compre") || order.equals("invista") || order.equals("aplique")) {
            return endsAt(IMPERATIVE_IF, clause, command.start());
        }
        return (order.endsWith("recomendo") || order.endsWith("sugiro") || order.endsWith("aconselho") || order.endsWith("indico"))
                && endsAt(REFUSAL, clause, command.start());
    }

    private static boolean endsAt(Pattern release, String clause, int position) {
        return release.matcher(clause).region(Math.max(0, position - RELEASE_WINDOW), position).useTransparentBounds(true).find();
    }

    static boolean givesCommand(String text) {
        return COMMAND.matcher(text).find();
    }

    static boolean givesAdvice(String text) {
        return givesCommand(text) || SOFT_ADVICE.matcher(text).find();
    }

    static boolean onlyUsesContext(String text, String context) {
        return amounts(PERCENT, context).containsAll(amounts(PERCENT, text))
                && amounts(REAIS, context).containsAll(amounts(REAIS, text))
                && tickers(context).containsAll(tickers(text));
    }

    static Set<String> tickers(String text) {
        Set<String> found = new HashSet<>();
        Matcher m = TICKER.matcher(text);
        while (m.find()) {
            found.add(m.group().toUpperCase(Locale.ROOT));
        }
        return found;
    }

    private static Set<BigDecimal> amounts(Pattern pattern, String text) {
        Set<BigDecimal> found = new HashSet<>();
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            String raw = m.group(1) != null ? m.group(1) : m.group(2);
            found.add(parse(raw));
        }
        return found;
    }

    /** Formato brasileiro: ponto separa milhar e virgula, decimal. Ilegivel vira -1, que nunca esta no contexto. */
    private static BigDecimal parse(String raw) {
        try {
            String digits = raw.replaceAll("[.,]+$", "").replace(".", "").replace(',', '.');
            return new BigDecimal(digits).stripTrailingZeros();
        } catch (NumberFormatException e) {
            return BigDecimal.ONE.negate();
        }
    }
}
