package com.example.financas.ia.service;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reconhece, so pela mensagem do usuario, o pedido para organizar o que esta em "Outros": um verbo de organizacao
 * (infinitivo, presente, imperativo; participio e passado nao sao pedido) mais um alvo ("outros" ou "categoria(s)"),
 * sem negacao logo antes do verbo na mesma oracao. Ignora acentos e caixa.
 */
final class ReviewRequestDetector {

    private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
    private static final Pattern CLAUSE_BREAK = Pattern.compile("[.,;:!?\\n]+");
    private static final Pattern WORD_BREAK = Pattern.compile("[^a-z0-9]+");

    private static final Pattern VERB = Pattern.compile(
            "(?:(?:re)?(?:organiz|categoriz)|arrum)(?:a|e|o|ar|am|em|amos|emos|ando|asse|aria)"
                    + "|(?:re)?classifi(?:ca|co|car|cam|camos|cando|casse|caria|que|quem|quemos)");

    private static final Set<String> TARGETS = Set.of("outros", "categoria", "categorias");
    private static final Set<String> NEGATIONS = Set.of("nao", "n", "nunca", "nem", "jamais");
    /** "nao sei organizar" e "nao consigo organizar" sao pedidos de ajuda, nao recusa. */
    private static final Set<String> HELP_AFTER_NEGATION = Set.of("sei", "consigo");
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
                target |= TARGETS.contains(word);
                verb |= VERB.matcher(word).matches() && !negated(words, i);
            }
        }
        return verb && target;
    }

    private static boolean negated(List<String> words, int verb) {
        for (int i = Math.max(0, verb - NEGATION_REACH); i < verb; i++) {
            if (NEGATIONS.contains(words.get(i)) && !HELP_AFTER_NEGATION.contains(words.get(i + 1))) {
                return true;
            }
        }
        return false;
    }
}
