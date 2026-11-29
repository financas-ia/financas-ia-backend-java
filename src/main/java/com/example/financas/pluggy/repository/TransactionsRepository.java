package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.dto.CreateBudgetDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface TransactionsRepository extends JpaRepository<Transactions, UUID>, JpaSpecificationExecutor<Transactions> {
    @Query("SELECT t FROM Transactions t WHERE t.pluggyTransactionsId IN :ids")
    List<String> findByIds(@Param("ids") List<String> ids);

    @Query("SELECT t.pluggyTransactionsId FROM Transactions t WHERE t.account IN :accounts")
    Set<String> findByAccount(@Param("account") List<AccountEntity> accounts);

    @Query("""
            SELECT new com.example.financas.pluggy.domain.dto.CreateBudgetDTO(
             t.account.item.user,
             COALESCE(SUM(CASE WHEN t.amount < 0 THEN t.amount ELSE 0 END), 0),
             COALESCE(SUM(CASE WHEN t.amount > 0 THEN t.amount ELSE 0 END), 0)
            )
            FROM Transactions t
            WHERE t.date <= :date
            AND t.account.item.user IN :users
            GROUP BY t.account.item.user
            """)
    List<CreateBudgetDTO> calculateMedia(@Param("date") OffsetDateTime date,
                                         @Param("users")List<User> users);

    @Query("""
            SELECT new com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO(
             t.category,
                SUM(t.amount)
            )
            FROM Transactions t
            WHERE t.category IN :categorys
            AND (:startDate IS NULL OR t.date >= :startDate)
            AND (:endDate IS NULL OR t.date <= :endDate)
            AND t.account.item.user.id = :userId
            AND t.amount < 0
            GROUP BY t.category
            """)
    List<TransactionalCategoryAmountDTO> calculateAVGAndSUM(@Param("categorys") List<String> categorys,
                                                            @Param("startDate") OffsetDateTime startDate,
                                                            @Param("endDate") OffsetDateTime endDate,
                                                            @Param("userId") UUID userId);

    @Query("""
            SELECT t
            FROM Transactions t
            WHERE t.account.item.user.id = :userId
            AND t.id = :transactionsId
            """)
    Optional<Transactions> findByUserIdAndTransactionId(@Param("userId") UUID userId, @Param("transactionsId") UUID transactionsId);

    @Query("""
            SELECT t
            FROM Transactions t
            WHERE t.account.item.user = :user
            AND t.date >= :startDate
            """)
    List<Transactions> find3MonthsAgo(@Param("user") User user,
                                      @Param("startDate") OffsetDateTime date);
}
