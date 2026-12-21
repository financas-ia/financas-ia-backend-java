package com.example.financas.ia.repository;

import com.example.financas.ia.domain.Ia;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface IaRepository extends JpaRepository<Ia, UUID> {

    @Modifying
    @Query("DELETE FROM Ia i WHERE i.user.id = :userId")
    int deleteByUserId(@Param("userId") UUID userId);
}
