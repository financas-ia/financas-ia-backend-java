package com.example.financas.category.repository;

import com.example.financas.category.domain.entity.PluggyCategoryMap;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface PluggyCategoryMapRepository extends JpaRepository<PluggyCategoryMap, UUID> {
}
