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
    private final BrapiClient client = new BrapiClient(builder, "http://brapi.test", TOKEN);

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
        assertThat(new BrapiClient(RestClient.builder(), "http://brapi.test", " ").isEnabled()).isFalse();
    }
}
