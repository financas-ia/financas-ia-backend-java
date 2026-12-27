package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.dto.CreateBudgetDTO;
import com.example.financas.pluggy.domain.dto.MonthlyExpenseDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.domain.dto.UserExpenseDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface TransactionsRepository extends JpaRepository<Transactions, UUID>, JpaSpecificationExecutor<Transactions> {
    boolean existsByCategoryId(UUID categoryId);

    @org.springframework.data.jpa.repository.Modifying
    @Query("DELETE FROM Transactions t WHERE t.user.id = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);

    @Query("SELECT t.pluggyTransactionsId FROM Transactions t WHERE t.account IN :accounts")
    Set<String> findByAccount(@Param("accounts") List<AccountEntity> accounts);

    List<Transactions> findByAccountInAndPluggyTransactionsIdIn(Collection<AccountEntity> accounts,
                                                                Collection<String> pluggyTransactionsIds);

    @Query("""
            SELECT new com.example.financas.pluggy.domain.dto.CreateBudgetDTO(
             t.user,
             COALESCE(-SUM(CASE WHEN t.amount < 0 THEN t.amount ELSE 0 END), 0),
             COALESCE(SUM(CASE WHEN t.amount > 0 AND (a.id IS NULL OR UPPER(a.type) <> 'CREDIT') THEN t.amount ELSE 0 END), 0)
            )
            FROM Transactions t
            LEFT JOIN t.account a
            WHERE t.date >= :start
            AND t.date < :end
            AND t.user IN :users
            GROUP BY t.user
            """)
    List<CreateBudgetDTO> calculateMedia(@Param("start") OffsetDateTime start,
                                         @Param("end") OffsetDateTime end,
                                         @Param("users")List<User> users);

    @Query("""
            SELECT new com.example.financas.pluggy.domain.dto.UserExpenseDTO(
             t.user.id,
             COALESCE(-SUM(t.amount), 0)
            )
            FROM Transactions t
            WHERE t.date >= :start
            AND t.date < :end
            AND t.amount < 0
            AND t.user.id IN :userIds
            GROUP BY t.user.id
            """)
    List<UserExpenseDTO> sumExpensesByUser(@Param("userIds") List<UUID> userIds,
                                           @Param("start") OffsetDateTime start,
                                           @Param("end") OffsetDateTime end);

    @Query("""
            SELECT new com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO(
             c.name,
                SUM(t.amount)
            )
            FROM Transactions t
            JOIN t.categoryRef c
            WHERE t.categoryId IN :categoryIds
            AND t.date >= :startDate
            AND t.date <= :endDate
            AND t.user.id = :userId
            AND t.amount < 0
            GROUP BY c.id, c.name
            """)
    List<TransactionalCategoryAmountDTO> calculateAVGAndSUM(@Param("categoryIds") Collection<UUID> categoryIds,
                                                            @Param("startDate") OffsetDateTime startDate,
                                                            @Param("endDate") OffsetDateTime endDate,
                                                            @Param("userId") UUID userId);

    @Query("""
            SELECT t
            FROM Transactions t
            WHERE t.user.id = :userId
            AND t.id = :transactionsId
            """)
    Optional<Transactions> findByUserIdAndTransactionId(@Param("userId") UUID userId, @Param("transactionsId") UUID transactionsId);

    @Query("""
            SELECT t
            FROM Transactions t
            WHERE t.user = :user
            AND t.date >= :startDate
            """)
    List<Transactions> find3MonthsAgo(@Param("user") User user,
                                      @Param("startDate") OffsetDateTime date);

    @Query("""
            SELECT COALESCE(-SUM(t.amount), 0)
            FROM Transactions t
            WHERE t.user.id = :userId
            AND t.date >= :start
            AND t.date < :end
            AND t.amount < 0
            """)
    BigDecimal sumExpensesByUserAndPeriod(@Param("userId") UUID userId,
                                          @Param("start") OffsetDateTime start,
                                          @Param("end") OffsetDateTime end);

    @Query("""
            SELECT COALESCE(SUM(t.amount), 0)
            FROM Transactions t
            LEFT JOIN t.account a
            WHERE t.user.id = :userId
            AND t.date >= :start
            AND t.date < :end
            AND t.amount > 0
            AND (a.id IS NULL OR UPPER(a.type) <> 'CREDIT')
            """)
    BigDecimal sumIncomeByUserAndPeriod(@Param("userId") UUID userId,
                                        @Param("start") OffsetDateTime start,
                                        @Param("end") OffsetDateTime end);

    /** Existe alguma transacao do usuario no periodo [start, end). */
    @Query("""
            SELECT COUNT(t) > 0
            FROM Transactions t
            WHERE t.user.id = :userId
            AND t.date >= :start
            AND t.date < :end
            """)
    boolean existsByUserAndPeriod(@Param("userId") UUID userId,
                                  @Param("start") OffsetDateTime start,
                                  @Param("end") OffsetDateTime end);

    /** Despesas por categoria no periodo (total positivo), da maior para a menor; limite via {@code Pageable}. */
    @Query("""
            SELECT new com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO(
             c.name,
             -SUM(t.amount)
            )
            FROM Transactions t
            JOIN t.categoryRef c
            WHERE t.user.id = :userId
            AND t.date >= :start
            AND t.date < :end
            AND t.amount < 0
            GROUP BY c.id, c.name
            ORDER BY SUM(t.amount) ASC
            """)
    List<TransactionalCategoryAmountDTO> topExpenseCategories(@Param("userId") UUID userId,
                                                              @Param("start") OffsetDateTime start,
                                                              @Param("end") OffsetDateTime end,
                                                              Pageable pageable);

    /** Despesas (amount < 0, mesmo criterio do budget) do usuario por mes ("MM/yyyy") e categoria em [start, end). */
    @Query("""
            SELECT new com.example.financas.pluggy.domain.dto.MonthlyExpenseDTO(
             t.monthYear,
             t.categoryId,
             COALESCE(-SUM(t.amount), 0)
            )
            FROM Transactions t
            WHERE t.user.id = :userId
            AND t.date >= :start
            AND t.date < :end
            AND t.amount < 0
            GROUP BY t.monthYear, t.categoryId
            """)
    List<MonthlyExpenseDTO> sumMonthlyExpensesByCategory(@Param("userId") UUID userId,
                                                         @Param("start") OffsetDateTime start,
                                                         @Param("end") OffsetDateTime end);

    /** Data do primeiro lancamento do usuario (qualquer sinal); nulo se nao ha lancamentos. */
    @Query("SELECT MIN(t.date) FROM Transactions t WHERE t.user.id = :userId")
    OffsetDateTime findFirstDateByUserId(@Param("userId") UUID userId);
}
