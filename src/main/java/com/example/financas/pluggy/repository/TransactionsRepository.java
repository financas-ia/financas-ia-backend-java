package com.example.financas.pluggy.repository;

import com.example.financas.pluggy.domain.dto.CategorizationCandidateDTO;
import com.example.financas.pluggy.domain.dto.CreateBudgetDTO;
import com.example.financas.pluggy.domain.dto.MonthlyExpenseDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.domain.dto.UserExpenseDTO;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.report.domain.dto.ExpenseReportCategoryAmountDTO;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface TransactionsRepository extends JpaRepository<Transactions, UUID>, JpaSpecificationExecutor<Transactions> {
    /**
     * Linhas que compoem a despesa (ADR-013): valores negativos e estornos de cartao, que abatem. O pagamento de
     * fatura fica fora quando o mesmo usuario tem ao menos uma compra em conta {@code CREDIT} (ativa ou nao) nos 40
     * dias ate a data do pagamento. Transferencia entre contas proprias e lancamento removido ficam sempre fora. Os
     * totais sao limitados a zero por grupo.
     */
    String COUNTS_AS_EXPENSE = """
            (t.removedAt IS NULL AND t.ownTransfer = false
             AND (t.cardMovement = com.example.financas.pluggy.domain.entity.CardMovement.REFUND
             OR (t.amount < 0 AND (t.cardMovement IS NULL OR NOT EXISTS (
                 SELECT purchase.id FROM Transactions purchase JOIN purchase.account card
                 WHERE purchase.user.id = t.user.id AND UPPER(card.type) = 'CREDIT' AND purchase.amount < 0
                 AND purchase.removedAt IS NULL
                 AND purchase.date >= t.date - 40 day AND purchase.date <= t.date)))))
            """;

    /**
     * Receita: valores positivos fora do cartao, que nao sao transferencia propria nem foram removidos. Exige
     * {@code LEFT JOIN t.account a}.
     */
    String COUNTS_AS_INCOME = """
            (t.removedAt IS NULL AND t.amount > 0 AND t.ownTransfer = false
             AND (a.id IS NULL OR UPPER(a.type) <> 'CREDIT'))
            """;

    /**
     * Candidata a organizacao: importada, em "Outros" sem escolha do usuario, sem movimento de cartao, fora de
     * transferencia propria e nao removida. Exige o parametro {@code othersId}.
     */
    String CATEGORIZATION_CANDIDATE = """
            (t.source = com.example.financas.pluggy.domain.entity.TransactionSource.PLUGGY
             AND t.categoryId = :othersId AND t.categoryOverridden = false AND t.cardMovement IS NULL
             AND t.ownTransfer = false AND t.removedAt IS NULL)
            """;

    boolean existsByCategoryId(UUID categoryId);

    /** Dos lancamentos informados, os que entram na despesa. */
    @Query("SELECT t.id FROM Transactions t WHERE t.id IN :ids AND " + COUNTS_AS_EXPENSE)
    Set<UUID> findIdsCountedAsExpense(@Param("ids") Collection<UUID> ids);

    /** Dos lancamentos informados, os que entram na receita. */
    @Query("SELECT t.id FROM Transactions t LEFT JOIN t.account a WHERE t.id IN :ids AND " + COUNTS_AS_INCOME)
    Set<UUID> findIdsCountedAsIncome(@Param("ids") Collection<UUID> ids);

    @org.springframework.data.jpa.repository.Modifying
    @Query("DELETE FROM Transactions t WHERE t.user.id = :userId")
    int deleteAllByUserId(@Param("userId") UUID userId);

    @Query("SELECT t.pluggyTransactionsId FROM Transactions t WHERE t.account IN :accounts")
    Set<String> findByAccount(@Param("accounts") List<AccountEntity> accounts);

    /**
     * Inclui os removidos: o upsert precisa acha-los para nao duplicar. Bloqueia as linhas ate o fim da transacao
     * ({@code FOR UPDATE}) para que uma correcao do usuario nao caia entre a leitura e a gravacao da sincronizacao.
     * A ordem por id e a mesma do lote de categorizacao, para os dois nao se travarem mutuamente.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT t FROM Transactions t
            WHERE t.account IN :accounts
            AND t.pluggyTransactionsId IN :pluggyTransactionsIds
            ORDER BY t.id
            """)
    List<Transactions> findByAccountInAndPluggyTransactionsIdIn(
            @Param("accounts") Collection<AccountEntity> accounts,
            @Param("pluggyTransactionsIds") Collection<String> pluggyTransactionsIds);

    /** Candidatas do usuario (ver {@link #CATEGORIZATION_CANDIDATE}), da mais recente para a mais antiga. */
    @Query("""
            SELECT new com.example.financas.pluggy.domain.dto.CategorizationCandidateDTO(
             t.id, t.date, t.amount, t.type, t.description, a.name)
            FROM Transactions t
            LEFT JOIN t.account a
            WHERE t.user.id = :userId
            AND """ + CATEGORIZATION_CANDIDATE + """
            ORDER BY t.date DESC, t.id DESC
            """)
    List<CategorizationCandidateDTO> findCategorizationCandidates(@Param("userId") UUID userId,
                                                                  @Param("othersId") UUID othersId,
                                                                  Pageable pageable);

    /**
     * Total de candidatas do usuario (ver {@link #CATEGORIZATION_CANDIDATE}), sem carregar as linhas. Transacao propria
     * para quem chama fora de uma.
     */
    @Transactional(readOnly = true)
    @Query("SELECT COUNT(t) FROM Transactions t WHERE t.user.id = :userId AND " + CATEGORIZATION_CANDIDATE)
    long countCategorizationCandidates(@Param("userId") UUID userId, @Param("othersId") UUID othersId);

    /** Lancamentos do usuario entre os ids, candidatos ou nao; ids de outro usuario nao voltam. */
    @Query("""
            SELECT new com.example.financas.pluggy.domain.dto.CategorizationCandidateDTO(
             t.id, t.date, t.amount, t.type, t.description, a.name)
            FROM Transactions t
            LEFT JOIN t.account a
            WHERE t.user.id = :userId AND t.id IN :ids
            """)
    List<CategorizationCandidateDTO> findCategorizationSummaries(@Param("userId") UUID userId,
                                                                 @Param("ids") Collection<UUID> ids);

    /**
     * Desfaz uma aplicacao: devolve a "Outros", sem escolha do usuario, so o importado que continua na categoria
     * informada e marcado como escolha. Devolve quantos mudaram.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Transactions t SET t.categoryId = :othersId, t.categoryOverridden = false, "
            + "t.categoryByRule = false "
            + "WHERE t.user.id = :userId AND t.id IN :ids "
            + "AND t.source = com.example.financas.pluggy.domain.entity.TransactionSource.PLUGGY "
            + "AND t.categoryId = :categoryId AND t.categoryOverridden = true")
    int revertToOthers(@Param("userId") UUID userId, @Param("ids") Collection<UUID> ids,
                       @Param("categoryId") UUID categoryId, @Param("othersId") UUID othersId);

    /** Lancamentos do usuario entre os ids, bloqueados ate o fim da transacao; ids de outro usuario nao voltam. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Transactions t WHERE t.user.id = :userId AND t.id IN :ids ORDER BY t.id")
    List<Transactions> lockByUserIdAndIds(@Param("userId") UUID userId, @Param("ids") Collection<UUID> ids);

    /** Dos ids informados, os que ainda sao candidatos. */
    @Query("SELECT t.id FROM Transactions t WHERE t.user.id = :userId AND t.id IN :ids AND "
            + CATEGORIZATION_CANDIDATE)
    Set<UUID> findCategorizationCandidateIds(@Param("userId") UUID userId, @Param("ids") Collection<UUID> ids,
                                             @Param("othersId") UUID othersId);

    /** Aplica a categoria so no que continua candidato; marca como escolha do usuario. Devolve quantos mudaram. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Transactions t SET t.categoryId = :categoryId, t.categoryOverridden = true, "
            + "t.categoryByRule = false "
            + "WHERE t.user.id = :userId AND t.id IN :ids AND " + CATEGORIZATION_CANDIDATE)
    int applyCategoryToCandidates(@Param("userId") UUID userId, @Param("ids") Collection<UUID> ids,
                                  @Param("categoryId") UUID categoryId, @Param("othersId") UUID othersId);

    /**
     * Marca como removidos os lancamentos importados das contas do item cujos ids da Pluggy foram informados. Manuais e
     * lancamentos ja marcados ficam como estao. Devolve quantos foram marcados.
     */
    @org.springframework.data.jpa.repository.Modifying
    @Query("""
            UPDATE Transactions t SET t.removedAt = :removedAt
            WHERE t.removedAt IS NULL
            AND t.source = com.example.financas.pluggy.domain.entity.TransactionSource.PLUGGY
            AND t.pluggyTransactionsId IN :pluggyTransactionsIds
            AND t.account.id IN (SELECT a.id FROM AccountEntity a WHERE a.item.pluggyItemId = :pluggyItemId)
            """)
    int markRemoved(@Param("pluggyItemId") String pluggyItemId,
                    @Param("pluggyTransactionsIds") Collection<String> pluggyTransactionsIds,
                    @Param("removedAt") Instant removedAt);

    @Query("""
            SELECT new com.example.financas.pluggy.domain.dto.CreateBudgetDTO(
             t.user,
             greatest(COALESCE(-SUM(CASE WHEN """ + COUNTS_AS_EXPENSE + """
                 THEN t.amount ELSE 0 END), 0), 0),
             COALESCE(SUM(CASE WHEN """ + COUNTS_AS_INCOME + """
                 THEN t.amount ELSE 0 END), 0)
            )
            FROM Transactions t
            LEFT JOIN t.account a
            WHERE t.date >= :start
            AND t.date < :end
            AND t.user IN :users
            AND t.removedAt IS NULL
            GROUP BY t.user
            """)
    List<CreateBudgetDTO> calculateMedia(@Param("start") OffsetDateTime start,
                                         @Param("end") OffsetDateTime end,
                                         @Param("users")List<User> users);

    @Query("""
            SELECT new com.example.financas.pluggy.domain.dto.UserExpenseDTO(
             t.user.id,
             greatest(COALESCE(-SUM(t.amount), 0), 0)
            )
            FROM Transactions t
            WHERE t.date >= :start
            AND t.date < :end
            AND """ + COUNTS_AS_EXPENSE + """
            AND t.user.id IN :userIds
            GROUP BY t.user.id
            """)
    List<UserExpenseDTO> sumExpensesByUser(@Param("userIds") List<UUID> userIds,
                                           @Param("start") OffsetDateTime start,
                                           @Param("end") OffsetDateTime end);

    @Query("""
            SELECT new com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO(
             c.name,
             least(SUM(t.amount), 0)
            )
            FROM Transactions t
            JOIN t.categoryRef c
            WHERE t.categoryId IN :categoryIds
            AND t.date >= :startDate
            AND t.date <= :endDate
            AND t.user.id = :userId
            AND """ + COUNTS_AS_EXPENSE + """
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
            AND t.removedAt IS NULL
            """)
    Optional<Transactions> findByUserIdAndTransactionId(@Param("userId") UUID userId, @Param("transactionsId") UUID transactionsId);

    /** Como {@link #findByUserIdAndTransactionId}, bloqueando a linha para editar. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT t
            FROM Transactions t
            WHERE t.user.id = :userId
            AND t.id = :transactionsId
            AND t.removedAt IS NULL
            """)
    Optional<Transactions> findByUserIdAndTransactionIdForUpdate(@Param("userId") UUID userId,
                                                                 @Param("transactionsId") UUID transactionsId);

    @Query("""
            SELECT t
            FROM Transactions t
            WHERE t.user = :user
            AND t.date >= :startDate
            AND t.removedAt IS NULL
            """)
    List<Transactions> find3MonthsAgo(@Param("user") User user,
                                      @Param("startDate") OffsetDateTime date);

    @Query("""
            SELECT greatest(COALESCE(-SUM(t.amount), 0), 0)
            FROM Transactions t
            WHERE t.user.id = :userId
            AND t.date >= :start
            AND t.date < :end
            AND """ + COUNTS_AS_EXPENSE)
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
            AND """ + COUNTS_AS_INCOME)
    BigDecimal sumIncomeByUserAndPeriod(@Param("userId") UUID userId,
                                        @Param("start") OffsetDateTime start,
                                        @Param("end") OffsetDateTime end);

    /** Existe alguma transacao nao removida do usuario no periodo [start, end). */
    @Query("""
            SELECT COUNT(t) > 0
            FROM Transactions t
            WHERE t.user.id = :userId
            AND t.date >= :start
            AND t.date < :end
            AND t.removedAt IS NULL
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
            AND """ + COUNTS_AS_EXPENSE + """
            GROUP BY c.id, c.name
            HAVING SUM(t.amount) < 0
            ORDER BY SUM(t.amount) ASC
            """)
    List<TransactionalCategoryAmountDTO> topExpenseCategories(@Param("userId") UUID userId,
                                                              @Param("start") OffsetDateTime start,
                                                              @Param("end") OffsetDateTime end,
                                                              Pageable pageable);

    /**
     * Despesas (mesmo criterio do budget) do usuario por mes ("MM/yyyy") e categoria em [start, end). Sem limite em
     * zero: o estorno pode cair em outra categoria, entao quem soma as categorias limita o total depois.
     */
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
            AND """ + COUNTS_AS_EXPENSE + """
            GROUP BY t.monthYear, t.categoryId
            """)
    List<MonthlyExpenseDTO> sumMonthlyExpensesByCategory(@Param("userId") UUID userId,
                                                         @Param("start") OffsetDateTime start,
                                                         @Param("end") OffsetDateTime end);

    /** Receitas (mesmo criterio de {@link #sumIncomeByUserAndPeriod}) do usuario por categoria em [start, end). */
    @Query("""
            SELECT new com.example.financas.report.domain.dto.ExpenseReportCategoryAmountDTO(
             t.categoryId,
             SUM(t.amount)
            )
            FROM Transactions t
            LEFT JOIN t.account a
            WHERE t.user.id = :userId
            AND t.date >= :start
            AND t.date < :end
            AND """ + COUNTS_AS_INCOME + """
            GROUP BY t.categoryId
            """)
    List<ExpenseReportCategoryAmountDTO> sumIncomeByCategory(@Param("userId") UUID userId,
                                                             @Param("start") OffsetDateTime start,
                                                             @Param("end") OffsetDateTime end);

    /** Data do primeiro lancamento nao removido do usuario (qualquer sinal); nulo se nao ha lancamentos. */
    @Query("SELECT MIN(t.date) FROM Transactions t WHERE t.user.id = :userId AND t.removedAt IS NULL")
    OffsetDateTime findFirstDateByUserId(@Param("userId") UUID userId);
}
