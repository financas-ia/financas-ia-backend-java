package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.Forecast;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface ForecastRepository extends JpaRepository<Forecast, UUID> {

    @Modifying
    @Query("DELETE FROM Forecast f WHERE f.budget.id IN (SELECT b.id FROM Budget b WHERE b.user.id = :userId)")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
