package com.example.financas.investment.client;

import com.example.financas.investment.domain.enums.IndicatorCode;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class BancoCentralClientTest {

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final BancoCentralClient client = new BancoCentralClient(builder, "http://bcb.test");

    @Test
    void latest_textValue_isParsedAsBigDecimal() {
        server.expect(requestTo("http://bcb.test/dados/serie/bcdata.sgs.432/dados/ultimos/1?formato=json"))
                .andRespond(withSuccess("[{\"data\":\"27/01/2027\",\"valor\":\"15.00\"}]", MediaType.APPLICATION_JSON));

        var observation = client.latest(IndicatorCode.SELIC_TARGET);

        assertThat(observation.value()).isEqualTo(new BigDecimal("15.00"));
        assertThat(observation.date()).isEqualTo(LocalDate.of(2027, 1, 27));
    }

    @Test
    void latest_serverError_throws() {
        server.expect(requestTo("http://bcb.test/dados/serie/bcdata.sgs.12/dados/ultimos/1?formato=json"))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.latest(IndicatorCode.CDI_DAILY)).isInstanceOf(RuntimeException.class);
    }
}
