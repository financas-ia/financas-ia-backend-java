package com.example.financas.config.db;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Substitui o transaction manager autoconfigurado (que so entra sem outro bean de transacao).
 * {@code @Transactional}, repositorios Spring Data e {@code TransactionTemplate} usam este bean.
 */
@Configuration
public class DbContextConfig {

    @Bean
    public PlatformTransactionManager transactionManager(EntityManagerFactory entityManagerFactory) {
        return new RlsJpaTransactionManager(entityManagerFactory);
    }
}
