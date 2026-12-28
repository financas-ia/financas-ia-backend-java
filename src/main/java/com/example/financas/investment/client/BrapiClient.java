package com.example.financas.investment.client;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * brapi.dev, plano gratuito: um ativo por requisicao e uma requisicao por vez. O token vai so no cabecalho, nunca na URL, em
 * log ou em excecao.
 */
@Component
public class BrapiClient implements MarketQuoteProvider, MarketCatalogProvider {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    /** Sem credencial valida, sem plano para o recurso ou cota esgotada. */
    private static final Set<Integer> BLOCKED = Set.of(401, 402, 403, 429);

    /** Uma pagina do catalogo tem cerca de 1 MB, e o servidor tem 0,1 CPU. So roda em segundo plano. */
    private static final Duration CATALOG_TIMEOUT = Duration.ofSeconds(30);
    private static final int PAGE_SIZE = 2000;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    private final RestClient restClient;
    private final RestClient catalogClient;
    private final String token;
    private final ReentrantLock oneAtATime = new ReentrantLock(true);

    @Autowired
    public BrapiClient(@Value("${investment.quotes.base-url:https://brapi.dev}") String baseUrl,
                       @Value("${investment.quotes.token:}") String token) {
        this(RestClient.builder().requestFactory(ExternalHttp.requestFactory()),
                RestClient.builder().requestFactory(ExternalHttp.requestFactory(CATALOG_TIMEOUT)), baseUrl, token);
    }

    BrapiClient(RestClient.Builder builder, RestClient.Builder catalogBuilder, String baseUrl, String token) {
        this.token = token == null ? "" : token.trim();
        this.restClient = builder.baseUrl(baseUrl).build();
        this.catalogClient = catalogBuilder.baseUrl(baseUrl).build();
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
        Response response = get(restClient, Response.class, "/api/quote/{code}", code);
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

    @Override
    public CatalogPage page(int number) {
        JsonNode root = getJson("/api/v2/tickers?limit={limit}&page={page}&sortBy=symbol&sortOrder=asc", PAGE_SIZE, number);
        JsonNode results = root.path("results");
        JsonNode hasNext = root.path("pagination").path("hasNextPage");
        if (!results.isArray() || !hasNext.isBoolean()) {
            throw new IllegalStateException("Pagina do catalogo incompleta");
        }
        List<Listing> items = new ArrayList<>(results.size());
        for (JsonNode item : results) {
            String code = text(item.path("symbol"));
            JsonNode active = item.path("isActive");
            if (code == null || active.isBoolean() && !active.booleanValue()) {
                continue;
            }
            String longName = text(item.path("longName"));
            JsonNode quote = item.path("quote");
            items.add(new Listing(code, longName != null ? longName : text(item.path("name")), text(item.path("subType")),
                    text(item.path("b3Classification").path("sector")), number(quote.path("lastPrice")),
                    number(quote.path("changePercent"))));
        }
        return new CatalogPage(items, hasNext.booleanValue());
    }

    @Override
    public List<PricePoint> history(String code) {
        JsonNode result = getJson("/api/quote/{code}?range=3mo&interval=1d", code).path("results").path(0);
        if (!code.equalsIgnoreCase(text(result.path("symbol")))) {
            throw new IllegalStateException("Resposta sem historico");
        }
        // Um ponto por dia: se a fonte repetir a data, vale o ultimo.
        TreeMap<LocalDate, BigDecimal> closes = new TreeMap<>();
        for (JsonNode point : result.path("historicalDataPrice")) {
            BigDecimal close = number(point.path("close"));
            JsonNode date = point.path("date");
            if (close != null && close.signum() > 0 && date.isIntegralNumber() && date.canConvertToInt()) {
                closes.put(Instant.ofEpochSecond(date.intValue()).atZone(SAO_PAULO).toLocalDate(), close);
            }
        }
        return closes.entrySet().stream().map(e -> new PricePoint(e.getKey(), e.getValue())).toList();
    }

    private JsonNode getJson(String uri, Object... variables) {
        byte[] body = get(catalogClient, byte[].class, uri, variables);
        if (body == null) {
            throw new IllegalStateException("Resposta vazia");
        }
        return JSON.readTree(body);
    }

    private <T> T get(RestClient client, Class<T> type, String uri, Object... variables) {
        oneAtATime.lock();
        try {
            return client.get().uri(uri, variables)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve().body(type);
        } catch (RestClientResponseException e) {
            if (BLOCKED.contains(e.getStatusCode().value())) {
                throw new QuoteSourceBlockedException(e.getStatusCode().value());
            }
            throw e;
        } finally {
            oneAtATime.unlock();
        }
    }

    private static String text(JsonNode node) {
        return node.isString() && !node.stringValue().isBlank() ? node.stringValue().trim() : null;
    }

    private static BigDecimal number(JsonNode node) {
        return node.isNumber() ? node.decimalValue() : null;
    }

    private record Response(List<Result> results) {
    }

    private record Result(String symbol, BigDecimal regularMarketPrice, String regularMarketTime) {
    }
}
