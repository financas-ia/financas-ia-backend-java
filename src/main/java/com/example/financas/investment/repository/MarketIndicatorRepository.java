package com.example.financas.investment.repository;

import com.example.financas.investment.domain.entity.MarketIndicator;
import com.example.financas.investment.domain.enums.IndicatorCode;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MarketIndicatorRepository extends JpaRepository<MarketIndicator, IndicatorCode> {
}
