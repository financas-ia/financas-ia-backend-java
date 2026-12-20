package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface BudgetRepository extends JpaRepository<Budget, UUID>, JpaSpecificationExecutor<Budget> {
    @Query("SELECT i FROM Budget i WHERE i.user.id = :userId AND i.monthYear = :monthYear")
    Optional<Budget> findBudgetByUserAndMonthYear(@Param("userId") UUID userId, @Param("monthYear") String monthYear);

    @Query("SELECT i FROM Budget i WHERE i.user.id IN :userIds AND i.monthYear = :monthYear")
    List<Budget> findByUserIdsAndMonthYear(@Param("userIds") List<UUID> userIds, @Param("monthYear") String monthYear);

    @Query("""
            SELECT i
            FROM Budget i
            WHERE i.user = :user
            AND i.createdAt > :startDate
            """)
    List<Budget> findBudgetByRangeAndUser(@Param("user") User user,
                                          @Param("startDate") LocalDateTime startDate);

    @org.springframework.data.jpa.repository.Modifying
    @Query("DELETE FROM Budget b WHERE b.user.id = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);
}
