package com.example.financas.investment.domain.dto;

import java.util.Map;

/** Aviso fixo que acompanha toda recomendacao. Mudou o texto: nova versao; as antigas ficam para os registros ja feitos. */
public final class Disclaimer {

    public static final String CURRENT = "2026-12";

    private static final Map<String, String> TEXTS = Map.of(CURRENT,
            "Este é um projeto de testes, com dados fictícios. O conteúdo é educacional e não é orientação, consultoria nem "
                    + "oferta de investimento. Investimentos têm riscos, inclusive de perda do valor aplicado. Procure um "
                    + "profissional autorizado antes de decidir.");

    private Disclaimer() {
    }

    public static String text(String version) {
        return TEXTS.getOrDefault(version, TEXTS.get(CURRENT));
    }
}
