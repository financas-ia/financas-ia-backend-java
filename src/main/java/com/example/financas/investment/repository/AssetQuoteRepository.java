package com.example.financas.investment.repository;

import com.example.financas.investment.domain.entity.AssetQuote;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AssetQuoteRepository extends JpaRepository<AssetQuote, String> {

    /**
     * Reserva uma unidade do contador, de forma atomica entre threads e instancias. Devolve 1 se havia saldo e 0 se o
     * limite do periodo ja foi atingido.
     */
    @Modifying
    @Query(value = "INSERT INTO market_data_usage (counter, period, used) VALUES (:counter, :period, 1) "
            + "ON CONFLICT (counter, period) DO UPDATE SET used = market_data_usage.used + 1 "
            + "WHERE market_data_usage.used < :max", nativeQuery = true)
    int reserve(@Param("counter") String counter, @Param("period") String period, @Param("max") int max);
}
