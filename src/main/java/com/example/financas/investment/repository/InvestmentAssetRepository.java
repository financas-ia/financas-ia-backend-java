package com.example.financas.investment.repository;

import com.example.financas.investment.domain.entity.InvestmentAsset;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface InvestmentAssetRepository extends JpaRepository<InvestmentAsset, String> {

    List<InvestmentAsset> findByActiveTrueOrderByCodeAsc();
}
