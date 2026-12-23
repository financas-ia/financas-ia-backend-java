package com.example.financas.shared.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.health.autoconfigure.contributor.ConditionalOnEnabledHealthIndicator;
import org.springframework.boot.health.contributor.AbstractHealthIndicator;
import org.springframework.boot.health.contributor.Health;
import org.springframework.stereotype.Component;

/** Confere se o bucket responde. So o tipo da falha vai para o log: nada de URL nem chave. */
@Component("supabaseStorage")
@ConditionalOnProperty(name = "storage.provider", havingValue = "supabase")
@ConditionalOnEnabledHealthIndicator("supabaseStorage")
public class SupabaseStorageHealthIndicator extends AbstractHealthIndicator {

    private static final Logger log = LoggerFactory.getLogger(SupabaseStorageHealthIndicator.class);

    private final SupabaseStorageClient client;

    public SupabaseStorageHealthIndicator(SupabaseStorageClient client) {
        super("Supabase Storage health check falhou");
        this.client = client;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        try {
            client.checkBucket();
            builder.up();
        } catch (RuntimeException e) {
            log.warn("Supabase Storage indisponivel ({})", e.getClass().getSimpleName());
            builder.down();
        }
    }
}
