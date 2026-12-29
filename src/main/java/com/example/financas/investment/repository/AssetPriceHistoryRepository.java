package com.example.financas.investment.repository;

import com.example.financas.investment.domain.entity.AssetPriceHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AssetPriceHistoryRepository extends JpaRepository<AssetPriceHistory, AssetPriceHistory.Key> {

    List<AssetPriceHistory> findByAssetCodeOrderByTradeDate(String assetCode);
}
