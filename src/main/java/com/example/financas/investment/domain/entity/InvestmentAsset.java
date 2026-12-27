package com.example.financas.investment.domain.entity;

import com.example.financas.investment.domain.enums.AssetClass;
import com.example.financas.investment.domain.enums.RiskProfile;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Ativo que pode ser recomendado. A lista e mantida por migration. */
@Entity
@Table(name = "investment_asset")
@Getter
@NoArgsConstructor
@AllArgsConstructor
public class InvestmentAsset {

    @Id
    @Column(length = 12)
    private String code;

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "asset_class", nullable = false, length = 30)
    private AssetClass assetClass;

    /** Menor perfil que pode receber o ativo. */
    @Enumerated(EnumType.STRING)
    @Column(name = "min_profile", nullable = false, length = 20)
    private RiskProfile minProfile;

    @Column(nullable = false)
    private boolean active;
}
