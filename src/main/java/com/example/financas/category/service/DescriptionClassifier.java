package com.example.financas.category.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Diz se uma descricao pede cuidado antes de ser categorizada em grupo. Trabalha sobre a descricao normalizada
 * ({@link DescriptionNormalizer}), palavra a palavra. Ordem: vaga, transferencia, intermediador. O intermediador e
 * procurado depois das palavras genericas iniciais ("compra amazon").
 */
@Component
public class DescriptionClassifier {

    /** Palavras que nao identificam o gasto; inclui as do padrao "Sem descricao" do mapper da Pluggy. */
    private static final Set<String> GENERIC = Set.of("pix", "ted", "doc", "transf", "transferencia", "enviado",
            "enviada", "recebido", "recebida", "pagamento", "pgto", "boleto", "compra", "cartao", "debito", "credito",
            "efetuado", "efetuada", "realizado", "realizada", "sem", "descricao", "de", "da", "do", "das", "dos",
            "no", "na", "em", "para", "por", "com", "a", "o", "e");

    private static final Set<String> TRANSFER = Set.of("pix", "ted", "doc", "transf", "transferencia");

    private final List<String> marketplaces;

    public DescriptionClassifier(@Value("${financas.category.marketplaces}") List<String> marketplaces) {
        this.marketplaces = marketplaces.stream()
                .map(DescriptionNormalizer::normalize)
                .filter(name -> !name.isEmpty())
                .toList();
    }

    public Optional<CautionReason> classify(String description) {
        String text = DescriptionNormalizer.normalize(description);
        List<String> words = Arrays.asList(text.split(" "));
        if (text.isEmpty() || GENERIC.containsAll(words)) {
            return Optional.of(CautionReason.VAGUE);
        }
        if (words.stream().anyMatch(TRANSFER::contains)) {
            return Optional.of(CautionReason.TRANSFER);
        }
        String merchant = words.stream().dropWhile(GENERIC::contains).collect(Collectors.joining(" "));
        if (marketplaces.stream().anyMatch(name -> merchant.equals(name) || merchant.startsWith(name + " "))) {
            return Optional.of(CautionReason.MARKETPLACE);
        }
        return Optional.empty();
    }
}
