package com.example.financas.category.domain.entity;

import com.example.financas.config.interfaces.UuidV7;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.UUID;

/** Nome da categoria Pluggy (minusculo, sem espacos nas pontas) -> categoria padrao. Escrita so por migration. */
@Entity
@Table(name = "pluggy_category_map")
@Getter
@Setter
@NoArgsConstructor
public class PluggyCategoryMap {

    @Id
    @UuidV7
    private UUID id;

    @Column(name = "pluggy_category", nullable = false, length = 150, unique = true)
    private String pluggyCategory;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;
}
