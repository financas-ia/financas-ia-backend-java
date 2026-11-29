package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.Forecast;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ForecastRepository extends JpaRepository<Forecast, UUID> {
}
