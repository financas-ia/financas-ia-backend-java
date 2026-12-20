package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.Forecast;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ForecastRepository extends JpaRepository<Forecast, UUID> {

    List<Forecast> findByUserIdAndMonthYear(UUID userId, String monthYear);

    Optional<Forecast> findByUserIdAndMonthYearAndCategoryIsNull(UUID userId, String monthYear);

    @Modifying
    @Query("DELETE FROM Forecast f WHERE f.user.id = :userId")
    int deleteByUserId(@Param("userId") UUID userId);
}
