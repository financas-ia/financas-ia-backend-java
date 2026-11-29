package com.example.financas.ia.repository;

import com.example.financas.ia.domain.Ia;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface IaRepository extends JpaRepository<UUID, Ia> {
}
