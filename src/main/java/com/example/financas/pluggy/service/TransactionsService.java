package com.example.financas.pluggy.service;

import com.example.financas.auth.service.AuthService;
import com.example.financas.exceptions.ForbiddenException;
import com.example.financas.exceptions.NotFoundException;
import com.example.financas.exceptions.dto.BadRequestException;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountDTO;
import com.example.financas.pluggy.domain.dto.TransactionalCategoryAmountRequestDTO;
import com.example.financas.pluggy.domain.dto.TransactionsFilterDTO;
import com.example.financas.pluggy.domain.dto.TransactionsResponseDTO;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.pluggy.repository.spec.TransactionSpec;
import com.example.financas.user.domain.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;


@Service
public class TransactionsService {

    private final TransactionsRepository transactionsRepository;
    private final AuthService authService;

    public TransactionsService (TransactionsRepository transactionsRepository, AuthService authService) {
        this.transactionsRepository = transactionsRepository;
        this.authService = authService;
    }

    @Transactional(readOnly = true)
    public Page<TransactionsResponseDTO> findAllTransactions(Pageable pageable, TransactionsFilterDTO filter, User user){
        UUID userId = this.authService.validateUserAndDefineUserId(filter.userId(), user);

        Specification<Transactions> spec = Specification
                .where(TransactionSpec.hasUserId(userId))
                .and(TransactionSpec.hasAccountId(filter.accountId()))
                .and(TransactionSpec.hasCategory(filter.category()))
                .and(TransactionSpec.hasDescription(filter.description()))
                .and(TransactionSpec.hasPluggyTransactionalId(filter.pluggyTransactionsId()))
                .and(TransactionSpec.hasMinAmount(filter.amount()))
                .and(TransactionSpec.hasMaxAmount(filter.amount()))
                .and(TransactionSpec.hasStartDate(filter.startDate()))
                .and(TransactionSpec.hasEndDate(filter.endDate()))
                .and(TransactionSpec.hasType(filter.type()));

        return transactionsRepository.findAll(spec, pageable).map(TransactionsResponseDTO ::new);
    }

    @Transactional(readOnly = true)
    public List<TransactionalCategoryAmountDTO> calculateAvgAndSUM(TransactionalCategoryAmountRequestDTO requestDTO, User user) {
        UUID userId = this.authService.validateUserAndDefineUserId(requestDTO.userId(), user);

        if (requestDTO.category() == null || requestDTO.category().isEmpty()) {
            throw new BadRequestException("A lista de categorias é obrigatória.");
        }
        if (requestDTO.startDate() == null || requestDTO.endDate() == null) {
            throw new BadRequestException("As datas de início e fim são obrigatórias.");
        }
        if (requestDTO.startDate().isAfter(requestDTO.endDate())) {
            throw new BadRequestException("A data de início deve ser anterior ou igual à data de fim.");
        }

        long range = ChronoUnit.MONTHS.between(
                requestDTO.startDate().toLocalDate().withDayOfMonth(1),
                requestDTO.endDate().toLocalDate().withDayOfMonth(1)
                ) + 1;

        long newRange = Math.max(1, range);

        List<TransactionalCategoryAmountDTO>calculates = this.transactionsRepository.calculateAVGAndSUM(requestDTO.category(), requestDTO.startDate(), requestDTO.endDate(), userId);
        return calculates.stream().map(
                a -> {
                    TransactionalCategoryAmountDTO response = new TransactionalCategoryAmountDTO(
                          a.category(),
                          a.SUM(),
                          a.SUM().divide(BigDecimal.valueOf(newRange), 2, RoundingMode.HALF_UP)
                    );
                    return response;
                }
        ).toList();
    }

    @Transactional(readOnly = true)
    public TransactionsResponseDTO findTransactionById(UUID transactionId, User user) {
        return transactionsRepository.findByUserIdAndTransactionId(transactionId, user.getId())
                .map(TransactionsResponseDTO::new)
                .orElseThrow(() -> new NotFoundException("Transação não encontrada para o usuário."));
    }

    public List<Transactions> findPositiveTransactions(List<Transactions> transactions) {
        List<Transactions> positiveTransactions = transactions.stream()
                .filter(t-> t.getAmount().compareTo(BigDecimal.ZERO) > 0)
                .toList();

        return positiveTransactions;
    }

    public List<Transactions> findNegativeTransactions(List<Transactions> transactions) {
        List<Transactions> negativeTransactions = transactions.stream()
                .filter(t -> t.getAmount().compareTo(BigDecimal.ZERO) < 0)
                .toList();

        return negativeTransactions;
    }

    @Transactional(readOnly = true)
    public List<Transactions> findTransactionsLast3Months(User user) {
        OffsetDateTime threeYearMonth = YearMonth.now().minusMonths(3)
                .atDay(1)
                .atStartOfDay()
                .atOffset(ZoneOffset.UTC);

        return transactionsRepository.find3MonthsAgo(user, threeYearMonth);
    }
}
