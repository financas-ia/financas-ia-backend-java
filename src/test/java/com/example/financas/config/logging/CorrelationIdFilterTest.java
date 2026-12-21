package com.example.financas.config.logging;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    private String run(String incoming, AtomicReference<String> mdcSeen, MockHttpServletResponse response) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (incoming != null) {
            request.addHeader(CorrelationIdFilter.HEADER, incoming);
        }
        FilterChain chain = (req, res) -> mdcSeen.set(MDC.get(CorrelationIdFilter.MDC_KEY));
        filter.doFilter(request, response, chain);
        return response.getHeader(CorrelationIdFilter.HEADER);
    }

    @Test
    void doFilter_noHeader_generatesUuidInResponseAndMdc() throws Exception {
        AtomicReference<String> seen = new AtomicReference<>();

        String id = run(null, seen, new MockHttpServletResponse());

        assertNotNull(id);
        assertEquals(36, id.length());
        assertEquals(id, seen.get());
    }

    @Test
    void doFilter_validHeader_isReused() throws Exception {
        AtomicReference<String> seen = new AtomicReference<>();

        assertEquals("abc-123", run("abc-123", seen, new MockHttpServletResponse()));
        assertEquals("abc-123", seen.get());
    }

    @Test
    void doFilter_invalidHeaders_areDiscarded() throws Exception {
        for (String bad : new String[]{"com espaco", "a\nb", "x".repeat(200), "a<b>", ""}) {
            String id = run(bad, new AtomicReference<>(), new MockHttpServletResponse());
            assertNotEquals(bad, id);
            assertTrue(id.matches("[0-9a-f-]{36}"), id);
        }
    }

    @Test
    void doFilter_afterRequest_mdcIsCleanEvenOnException() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        FilterChain chain = (req, res) -> {
            throw new IllegalStateException("boom");
        };

        try {
            filter.doFilter(request, new MockHttpServletResponse(), chain);
        } catch (Exception expected) {
            // esperado
        }

        assertNull(MDC.get(CorrelationIdFilter.MDC_KEY));
    }

    @Test
    void doFilter_secondRequestOnSameThread_doesNotInheritId() throws Exception {
        AtomicReference<String> first = new AtomicReference<>();
        AtomicReference<String> second = new AtomicReference<>();

        run("primeiro", first, new MockHttpServletResponse());
        run(null, second, new MockHttpServletResponse());

        assertNotEquals("primeiro", second.get());
    }
}
