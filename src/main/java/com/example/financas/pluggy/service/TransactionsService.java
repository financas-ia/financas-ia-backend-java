package com.example.financas.pluggy.service;

import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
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
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;


@Service
public class TransactionsService {

    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");

    private final TransactionsRepository transactionsRepository;
    private final Clock clock;

    public TransactionsService (TransactionsRepository transactionsRepository, Clock clock) {
        this.transactionsRepository = transactionsRepository;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page<TransactionsResponseDTO> findAllTransactions(Pageable pageable, TransactionsFilterDTO filter, User user){
        UUID userId = user.getId();

        BigDecimal min = filter.minAmount() != null ? filter.minAmount() : filter.amount();
        BigDecimal max = filter.maxAmount() != null ? filter.maxAmount() : filter.amount();
        if (min != null && max != null && min.compareTo(max) > 0) {
            throw new BadRequestException("minAmount must be less than or equal to maxAmount");
        }

        Specification<Transactions> spec = Specification
                .where(TransactionSpec.hasUserId(userId))
                .and(TransactionSpec.hasAccountId(filter.accountId()))
                .and(TransactionSpec.hasCategory(filter.category()))
                .and(TransactionSpec.hasDescription(filter.description()))
                .and(TransactionSpec.hasPluggyTransactionalId(filter.pluggyTransactionsId()))
                .and(TransactionSpec.hasMinAmount(min))
                .and(TransactionSpec.hasMaxAmount(max))
                .and(TransactionSpec.hasStartDate(filter.startDate()))
                .and(TransactionSpec.hasEndDate(filter.endDate()))
                .and(TransactionSpec.hasType(filter.type()));

        return transactionsRepository.findAll(spec, pageable).map(TransactionsResponseDTO ::new);
    }

    @Transactional(readOnly = true)
    public List<TransactionalCategoryAmountDTO> calculateAvgAndSUM(TransactionalCategoryAmountRequestDTO requestDTO, User user) {
        UUID userId = user.getId();

        if (requestDTO.startDate().isAfter(requestDTO.endDate())) {
            throw new BadRequestException("startDate must be before or equal to endDate");
        }

        long range = ChronoUnit.MONTHS.between(
                requestDTO.startDate().atZoneSameInstant(SAO_PAULO).toLocalDate().withDayOfMonth(1),
                requestDTO.endDate().atZoneSameInstant(SAO_PAULO).toLocalDate().withDayOfMonth(1)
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
        return transactionsRepository.findByUserIdAndTransactionId(user.getId(), transactionId)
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
        OffsetDateTime threeYearMonth = YearMonth.now(this.clock.withZone(SAO_PAULO)).minusMonths(3)
                .atDay(1)
                .atStartOfDay(SAO_PAULO)
                .toOffsetDateTime();

        return transactionsRepository.find3MonthsAgo(user, threeYearMonth);
    }
}
