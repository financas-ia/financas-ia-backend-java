package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.entity.Budget;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface BudgetRepository extends JpaRepository<Budget, UUID>, JpaSpecificationExecutor<Budget> {
    @Transactional
    @Modifying
    @Query( value = """
            UPDATE budget b
            SET month_expenses = month_expenses + COALESCE(sub.tot, 0)
            FROM(
                SELECT
                    i.users_id AS user_id,
                    SUM(t.amount) AS tot
                FROM tb_transactions t
                JOIN account a ON t.account_id = a.id
                JOIN tb_items i ON a.item_id = i.id
                WHERE i.users_id IN (:userIds)
                    AND t.date >= :startDate
                    AND t.date < :endDate
                    AND t.amount < 0
                GROUP BY i.users_id
            ) sub
            WHERE b.users_id = sub.user_id
            AND b.month_year = :monthYear
            """, nativeQuery = true)
    int updateDayliExpensesForUsers(
            @Param("userIds") List<UUID> userIds,
            @Param("monthYear") String monthYear,
            @Param("startDate") OffsetDateTime startDate,
            @Param("endDate") OffsetDateTime endDate
            );

    @Query("SELECT i FROM Budget i WHERE i.user.id = :userId AND i.monthYear = :monthYear")
    Budget findBudgetByUserAndMonthYear(@Param("userId") UUID userId, @Param("monthYear") String monthYear);

    @Query("""
            SELECT i
            FROM Budget i
            WHERE i.user = :user
            AND i.createdAt > :startDate
            """)
    List<Budget> findBudgetByRangeAndUser(@Param("user") User user,
                                          @Param("startDate") LocalDateTime startDate);
}
