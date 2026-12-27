package com.example.financas.investment.client;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

/** brapi.dev, plano gratuito: um ativo por requisicao. O token vai so no cabecalho, nunca na URL, em log ou em excecao. */
@Component
public class BrapiClient implements MarketQuoteProvider {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    /** Sem credencial valida, sem plano para o recurso ou cota esgotada. */
    private static final Set<Integer> BLOCKED = Set.of(401, 402, 403, 429);

    private final RestClient restClient;
    private final String token;

    @Autowired
    public BrapiClient(@Value("${investment.quotes.base-url:https://brapi.dev}") String baseUrl,
                       @Value("${investment.quotes.token:}") String token) {
        this(RestClient.builder().requestFactory(ExternalHttp.requestFactory()), baseUrl, token);
    }

    BrapiClient(RestClient.Builder builder, String baseUrl, String token) {
        this.token = token == null ? "" : token.trim();
        this.restClient = builder.baseUrl(baseUrl).build();
    }

    @Override
    public boolean isEnabled() {
        return !token.isEmpty();
    }

    @Override
    public String source() {
        return "brapi.dev";
    }

    @Override
    public Quote quote(String code) {
        Response response;
        try {
            response = restClient.get().uri("/api/quote/{code}", code)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve().body(Response.class);
        } catch (RestClientResponseException e) {
            if (BLOCKED.contains(e.getStatusCode().value())) {
                throw new QuoteSourceBlockedException(e.getStatusCode().value());
            }
            throw e;
        }
        if (response == null || response.results() == null || response.results().isEmpty()) {
            throw new IllegalStateException("Resposta sem cotacao");
        }
        Result result = response.results().getFirst();
        if (!code.equalsIgnoreCase(result.symbol()) || result.regularMarketPrice() == null
                || result.regularMarketPrice().signum() <= 0 || result.regularMarketTime() == null) {
            throw new IllegalStateException("Cotacao incompleta");
        }
        LocalDate date = OffsetDateTime.parse(result.regularMarketTime()).atZoneSameInstant(SAO_PAULO).toLocalDate();
        return new Quote(result.regularMarketPrice(), date);
    }

    private record Response(List<Result> results) {
    }

    private record Result(String symbol, BigDecimal regularMarketPrice, String regularMarketTime) {
    }
}
