package com.example.financas.ia.service;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reconhece, so pela mensagem do usuario, o pedido para organizar o que esta em "Outros": um verbo de organizacao
 * (infinitivo, presente, imperativo; participio e passado nao sao pedido) mais um alvo ("outros", "categoria(s)" ou
 * "categorizado(a)(s)"), sem negacao logo antes do verbo na mesma oracao. "(re)categorizar" dispensa o alvo. Ignora
 * acentos e caixa.
 */
final class ReviewRequestDetector {

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final Pattern CLAUSE_BREAK = Pattern.compile("[.,;:!?\\n]+");
    private static final Pattern WORD_BREAK = Pattern.compile("[^a-z0-9]+");

    private static final String ENDINGS = "(?:a|e|o|ar|am|em|amos|emos|ando|asse|aria)";
    /** Ja diz o alvo: categoria de transacao. */
    private static final Pattern CATEGORIZE = Pattern.compile("(?:re)?categoriz" + ENDINGS);
    /** Servem para muita coisa (orcamento, contas): so contam com um alvo. */
    private static final Pattern OTHER_VERB = Pattern.compile(
            "(?:(?:re)?organiz|arrum)" + ENDINGS
                    + "|(?:re)?classifi(?:ca|co|car|cam|camos|cando|casse|caria|que|quem|quemos)");
    private static final Pattern CATEGORIZED = Pattern.compile("(?:re)?categorizad[oa]s?");

    private static final Set<String> TARGETS = Set.of("outros", "categoria", "categorias");
    private static final Set<String> NEGATIONS = Set.of("nao", "n", "nunca", "nem", "jamais");
    /** "nao sei organizar", "nao consegui organizar" e afins sao pedidos de ajuda, nao recusa. */
    private static final Set<String> HELP_AFTER_NEGATION = Set.of("sei", "consigo", "consegui", "entendi");
    /** Quantas palavras antes do verbo a negacao alcanca ("nao quero que voce organize"). */
    private static final int NEGATION_REACH = 4;

    private ReviewRequestDetector() {
    }

    static boolean asksToReview(String message) {
        String text = DIACRITICS.matcher(Normalizer.normalize(message, Normalizer.Form.NFD)).replaceAll("")
                .toLowerCase(Locale.ROOT);
        boolean verb = false;
        boolean target = false;
        for (String clause : CLAUSE_BREAK.split(text)) {
            List<String> words = Arrays.asList(WORD_BREAK.split(clause));
            for (int i = 0; i < words.size(); i++) {
                String word = words.get(i);
                target |= TARGETS.contains(word) || CATEGORIZED.matcher(word).matches();
                if (CATEGORIZE.matcher(word).matches() && !negated(words, i)) {
                    return true;
                }
                verb |= OTHER_VERB.matcher(word).matches() && !negated(words, i);
            }
        }
        return verb && target;
    }

    private static boolean negated(List<String> words, int verb) {
        for (int i = Math.max(0, verb - NEGATION_REACH); i < verb; i++) {
            if (NEGATIONS.contains(words.get(i)) && refuses(words, i, verb)) {
                return true;
            }
        }
        return false;
    }

    private static boolean refuses(List<String> words, int negation, int verb) {
        String next = words.get(negation + 1);
        // "nao categorizadas" descreve as transacoes
        if (HELP_AFTER_NEGATION.contains(next) || CATEGORIZED.matcher(next).matches()) {
            return false;
        }
        // "por que nao organiza?" e um pedido
        return negation + 1 != verb || !asksWhy(words.subList(0, negation));
    }

    private static boolean asksWhy(List<String> before) {
        String text = " " + String.join(" ", before) + " ";
        return text.contains(" por que ") || text.contains(" porque ") || text.contains(" pq ");
    }
}
