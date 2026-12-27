package com.example.financas.investment.client;

import ai.pluggy.client.PluggyClient;
import com.example.financas.pluggy.service.PluggyApiFactory;
import com.example.financas.pluggy.service.PluggyCalls;
import com.example.financas.shared.exception.ExternalServiceException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Chamadas HTTP de investimentos na Pluggy. Nao abre transacao e nao deve ser chamado dentro de uma. */
@Component
public class PluggyInvestmentClient {

    static final int PAGE_SIZE = 500;
    static final int MAX_PAGES = 50;

    private final PluggyClient pluggyClient;
    private final PluggyApiFactory apiFactory;

    int retryMaxAttempts = 3;
    long retryBackoffMillis = 500;

    public PluggyInvestmentClient(PluggyClient pluggyClient, PluggyApiFactory apiFactory) {
        this.pluggyClient = pluggyClient;
        this.apiFactory = apiFactory;
    }

    /** {@code true} so se a Pluggy marcar o conector do item como sandbox (nulo conta como real). */
    public boolean isSandbox(String pluggyItemId) {
        var item = PluggyCalls.execute(pluggyClient.service().getItem(pluggyItemId), "getItem");
        return item.getConnector() != null && Boolean.TRUE.equals(item.getConnector().getIsSandbox());
    }

    /** Todas as paginas; falha em qualquer uma aborta tudo. */
    public List<PluggyInvestment> fetchAll(String pluggyItemId) {
        List<PluggyInvestment> all = new ArrayList<>();
        int totalPages = 1;
        for (int page = 1; page <= totalPages; page++) {
            if (page > MAX_PAGES) {
                throw new ExternalServiceException(PluggyCalls.UNAVAILABLE_MESSAGE);
            }
            int current = page;
            var response = PluggyCalls.executeWithRetry(
                    () -> apiFactory.investmentApi().getInvestments(pluggyItemId, current, PAGE_SIZE),
                    "getInvestments", retryMaxAttempts, retryBackoffMillis);
            if (response.getResults() != null) {
                all.addAll(response.getResults());
            }
            totalPages = response.getTotalPages() == null ? 1 : response.getTotalPages();
        }
        return all;
    }
}
