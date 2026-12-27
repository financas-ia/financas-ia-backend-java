package com.example.financas.investment.client;

import com.example.financas.investment.domain.enums.IndicatorCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** SGS do Banco Central: publico, sem chave. Valor vem como texto e a data em dd/MM/yyyy. */
@Component
public class BancoCentralClient implements EconomicIndicatorProvider {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final RestClient restClient;

    @Autowired
    public BancoCentralClient(@Value("${investment.indicators.base-url:https://api.bcb.gov.br}") String baseUrl) {
        this(RestClient.builder().requestFactory(ExternalHttp.requestFactory()), baseUrl);
    }

    BancoCentralClient(RestClient.Builder builder, String baseUrl) {
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    @Override
    public Observation latest(IndicatorCode code) {
        List<Entry> entries = restClient.get()
                .uri("/dados/serie/bcdata.sgs.{series}/dados/ultimos/1?formato=json", code.series())
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(new ParameterizedTypeReference<List<Entry>>() {
                });
        if (entries == null || entries.isEmpty()) {
            throw new IllegalStateException("Serie sem valor");
        }
        Entry last = entries.getLast();
        return new Observation(new BigDecimal(last.valor().trim()), LocalDate.parse(last.data(), DATE));
    }

    private record Entry(String data, String valor) {
    }
}
