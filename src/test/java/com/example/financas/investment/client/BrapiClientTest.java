package com.example.financas.investment.client;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BrapiClientTest {

    private static final String TOKEN = "token-ficticio";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final BrapiClient client = new BrapiClient(builder, builder, "http://brapi.test", TOKEN);

    @Test
    void quote_success_readsPriceAndDateWithTokenOnlyInTheHeader() {
        server.expect(requestTo("http://brapi.test/api/quote/PETR4")).andExpect(header("Authorization", "Bearer " + TOKEN))
                .andRespond(withSuccess("{\"results\":[{\"symbol\":\"PETR4\",\"regularMarketPrice\":38.07,"
                        + "\"regularMarketTime\":\"2026-03-10T01:30:00.000Z\",\"outro\":1}]}", MediaType.APPLICATION_JSON));

        var quote = client.quote("PETR4");

        assertThat(quote.price()).isEqualTo(new BigDecimal("38.07"));
        assertThat(quote.date()).as("data em Sao Paulo").isEqualTo(LocalDate.of(2026, 3, 9));
        server.verify();
    }

    @Test
    void quote_unauthorizedOrOverQuota_blocksWithoutLeakingTheToken() {
        for (HttpStatus status : new HttpStatus[]{HttpStatus.UNAUTHORIZED, HttpStatus.TOO_MANY_REQUESTS}) {
            server.reset();
            server.expect(requestTo("http://brapi.test/api/quote/PETR4")).andRespond(withStatus(status));

            assertThatThrownBy(() -> client.quote("PETR4"))
                    .isInstanceOf(MarketQuoteProvider.QuoteSourceBlockedException.class)
                    .hasMessageNotContaining(TOKEN);
        }
    }

    @Test
    void quote_withoutPrice_fails() {
        server.expect(requestTo("http://brapi.test/api/quote/PETR4"))
                .andRespond(withSuccess("{\"results\":[{\"symbol\":\"PETR4\"}]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.quote("PETR4")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void isEnabled_blankToken_isFalse() {
        assertThat(client.isEnabled()).isTrue();
        assertThat(new BrapiClient(RestClient.builder(), RestClient.builder(), "http://brapi.test", " ").isEnabled()).isFalse();
    }

    private static final String PAGE_URL = "http://brapi.test/api/v2/tickers?limit=2000&page=2&sortBy=symbol&sortOrder=asc";
    private static final String HISTORY_URL = "http://brapi.test/api/quote/MXRF11?range=3mo&interval=1d";

    @Test
    void page_withInvalidItems_ignoresOnlyThem() {
        server.expect(requestTo(PAGE_URL)).andExpect(header("Authorization", "Bearer " + TOKEN)).andRespond(withSuccess("""
                {"results":[
                  {"symbol":"PETR4","name":"PETROBRAS PN","longName":"Petroleo Brasileiro SA Pfd","subType":"stock","sector":"Energy",
                   "b3Classification":{"sector":"Petróleo"},"isActive":true,"quote":{"lastPrice":41.14,"changePercent":0.24}},
                  "texto", null, {"symbol":null}, {"symbol":7}, {"symbol":"SAIU3","isActive":false},
                  {"symbol":"MXRF11","name":"FII MAXI","longName":" ","subType":"fii","b3Classification":null,"isActive":true,
                   "quote":{"lastPrice":"abc","changePercent":null}},
                  {"symbol":"HGLG11"}],
                 "pagination":{"totalItems":2504,"hasNextPage":true}}""", MediaType.APPLICATION_JSON));

        var page = client.page(2);

        assertThat(page.hasNext()).isTrue();
        assertThat(page.items()).containsExactly(
                new MarketCatalogProvider.Listing("PETR4", "Petroleo Brasileiro SA Pfd", "stock", "Petróleo",
                        new BigDecimal("41.14"), new BigDecimal("0.24")),
                new MarketCatalogProvider.Listing("MXRF11", "FII MAXI", "fii", null, null, null),
                new MarketCatalogProvider.Listing("HGLG11", null, null, null, null, null));
        server.verify();
    }

    @Test
    void page_withoutResultsOrPagination_fails() {
        for (String body : new String[]{"{}", "{\"results\":[]}", "{\"pagination\":{\"hasNextPage\":false}}"}) {
            server.reset();
            server.expect(requestTo(PAGE_URL)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

            assertThatThrownBy(() -> client.page(2)).isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void pageAndHistory_blockedStatus_throwBlocked() {
        for (int status : new int[]{401, 402, 403, 429}) {
            server.reset();
            server.expect(requestTo(PAGE_URL)).andRespond(withStatus(HttpStatus.valueOf(status)));
            server.expect(requestTo(HISTORY_URL)).andRespond(withStatus(HttpStatus.valueOf(status)));

            assertThatThrownBy(() -> client.page(2)).isInstanceOf(MarketQuoteProvider.QuoteSourceBlockedException.class);
            assertThatThrownBy(() -> client.history("MXRF11")).isInstanceOf(MarketQuoteProvider.QuoteSourceBlockedException.class);
        }
    }

    @Test
    void history_success_usesCloseInDateOrderAndSkipsIncompletePoints() {
        // 1790650800 = 29/09/2026 00:00 em Sao Paulo; 1790737200 = dia seguinte.
        server.expect(requestTo(HISTORY_URL)).andRespond(withSuccess("""
                {"results":[{"symbol":"MXRF11","historicalDataPrice":[
                  {"date":1790737200,"close":9.05,"adjustedClose":8.01}, {"date":1790650800,"close":9.01},
                  {"date":1790823600,"close":null}, {"date":1790823600,"close":0}, {"close":9.1}, "x"]}]}""",
                MediaType.APPLICATION_JSON));

        assertThat(client.history("MXRF11")).containsExactly(
                new MarketCatalogProvider.PricePoint(LocalDate.of(2026, 9, 29), new BigDecimal("9.01")),
                new MarketCatalogProvider.PricePoint(LocalDate.of(2026, 9, 30), new BigDecimal("9.05")));
    }

    @Test
    void history_withoutPoints_isEmptyAndAnotherSymbolFails() {
        server.expect(requestTo(HISTORY_URL)).andRespond(withSuccess("{\"results\":[{\"symbol\":\"MXRF11\"}]}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(HISTORY_URL)).andRespond(withSuccess("{\"results\":[{\"symbol\":\"PETR4\"}]}", MediaType.APPLICATION_JSON));

        assertThat(client.history("MXRF11")).isEmpty();
        assertThatThrownBy(() -> client.history("MXRF11")).isInstanceOf(IllegalStateException.class);
    }
}
