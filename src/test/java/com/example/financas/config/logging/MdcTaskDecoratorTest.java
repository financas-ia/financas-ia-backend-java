package com.example.financas.config.logging;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class MdcTaskDecoratorTest {

    @Test
    void decorate_runsWithCallerMdcAndRestoresExecutorThread() throws Exception {
        AtomicReference<String> inside = new AtomicReference<>();
        AtomicReference<String> after = new AtomicReference<>("sentinela");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            MDC.put("correlationId", "origem-9");
            Runnable task = new MdcTaskDecorator().decorate(() -> inside.set(MDC.get("correlationId")));
            MDC.remove("correlationId");

            pool.submit(task).get(5, TimeUnit.SECONDS);
            pool.submit(() -> after.set(MDC.get("correlationId"))).get(5, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
            MDC.remove("correlationId");
        }

        assertEquals("origem-9", inside.get());
        assertNull(after.get());
    }
}
