package com.example.financas.pluggy.service;

import ai.pluggy.client.response.PaymentData;
import ai.pluggy.client.response.Transaction;
import ai.pluggy.client.response.TransactionPaymentParticipant;
import com.example.financas.category.service.PluggyCategoryResolver;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.CardMovement;
import com.example.financas.pluggy.domain.entity.Transactions;
import com.example.financas.shared.money.MoneyUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** Converte a transacao da Pluggy na entidade local. Unico lugar da regra de {@code monthYear}. */
@Component
public class PluggyTransactionMapper {

    private static final Logger log = LoggerFactory.getLogger(PluggyTransactionMapper.class);
    private static final ZoneId SAO_PAULO = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter MONTH_YEAR = DateTimeFormatter.ofPattern("MM/yyyy");

    private static final String DEFAULT_DESCRIPTION = "Sem descrição";
    private static final String BILL_PAYMENT_CATEGORY = "Credit card payment";
    /** Sem "Same person transfer - Cash": pode ser saque, que continua contando. */
    private static final Set<String> OWN_TRANSFER_CATEGORIES = Set.of("same person transfer",
            "same person transfer - bank", "same person transfer - pix", "same person transfer - ted");

    /** Lancamentos de cartao que nao sao compra, segundo o {@code operationType} da Pluggy. */
    private static final Set<String> CARD_CREDIT_OPERATIONS = Set.of("ESTORNO", "PAGAMENTO", "PAGAMENTO_FATURA", "CASHBACK");

    private final PluggyCategoryResolver categoryResolver;

    public PluggyTransactionMapper(PluggyCategoryResolver categoryResolver) {
        this.categoryResolver = categoryResolver;
    }

    /** Vazio (com log sem dados pessoais) quando data ou valor estao ausentes. */
    public Optional<Transactions> toEntity(Transaction dto, AccountEntity account) {
        if (dto.getDate() == null || dto.getAmount() == null) {
            log.warn("Transacao {} ignorada: data ou valor ausente", dto.getId());
            return Optional.empty();
        }
        OffsetDateTime date = OffsetDateTime.parse(dto.getDate());

        Transactions entity = new Transactions();
        entity.setPluggyTransactionsId(dto.getId());
        String description = dto.getDescription();
        entity.setDescription(description == null || description.isBlank() ? DEFAULT_DESCRIPTION : description);
        entity.setDate(date);
        entity.setCategoryId(categoryResolver.resolve(dto.getCategory()).getId());
        String type = isSandboxCardPurchase(dto, account) ? "DEBIT"
                : dto.getType() != null ? dto.getType().getValue() : null;
        BigDecimal amount = normalizeSign(MoneyUtil.fromDouble(dto.getAmount()), type, account);
        entity.setType(type != null ? type : amount.signum() < 0 ? "DEBIT" : "CREDIT");
        entity.setAmount(amount);
        entity.setCardMovement(cardMovement(dto, amount, account));
        entity.setOwnTransfer(isOwnTransfer(dto, account));
        entity.setAccount(account);
        entity.setMonthYear(monthYear(date));
        return Optional.of(entity);
    }

    /**
     * Conta CREDIT: a Pluggy envia compra positiva e pagamento negativo, o contrario da convencao do sistema
     * (despesa negativa). O sinal vem do {@code type}; sem {@code type}, inverte o do payload.
     */
    private static BigDecimal normalizeSign(BigDecimal amount, String type, AccountEntity account) {
        if (!isCreditCard(account)) {
            return amount;
        }
        if ("DEBIT".equals(type)) {
            return amount.abs().negate();
        }
        return "CREDIT".equals(type) ? amount.abs() : amount.negate();
    }

    /**
     * O conector sandbox envia a compra do cartao com valor negativo e {@code type} CREDIT, igual a um pagamento num banco
     * real. Como o cartao dele so tem compras, tudo e compra, salvo o que a Pluggy identificar como credito.
     */
    private static boolean isSandboxCardPurchase(Transaction dto, AccountEntity account) {
        return isCreditCard(account) && account.getItem() != null && account.getItem().isSandbox()
                && !isBillPaymentCategory(dto)
                && (dto.getOperationType() == null || !CARD_CREDIT_OPERATIONS.contains(dto.getOperationType()));
    }

    /** Classificado sobre o valor ja normalizado; nulo quando nao e pagamento de fatura nem estorno. */
    private static CardMovement cardMovement(Transaction dto, BigDecimal amount, AccountEntity account) {
        if (isCreditCard(account)) {
            return amount.signum() > 0 && "ESTORNO".equals(dto.getOperationType()) ? CardMovement.REFUND : null;
        }
        return amount.signum() < 0 && isBillPaymentCategory(dto) ? CardMovement.BILL_PAYMENT : null;
    }

    private static boolean isBillPaymentCategory(Transaction dto) {
        return dto.getCategory() != null && BILL_PAYMENT_CATEGORY.equalsIgnoreCase(dto.getCategory().trim());
    }

    /**
     * Transferencia entre contas da mesma pessoa. Os documentos de pagador e recebedor prevalecem; a categoria da
     * Pluggy, que e estimada, so decide quando falta um deles ou ele vem mascarado.
     */
    private static boolean isOwnTransfer(Transaction dto, AccountEntity account) {
        if (isCreditCard(account) || isBillPaymentCategory(dto)) {
            return false;
        }
        PaymentData payment = dto.getPaymentData();
        if (payment != null) {
            String payer = document(payment.getPayer());
            String receiver = document(payment.getReceiver());
            if (payer != null && receiver != null) {
                return payer.equals(receiver);
            }
        }
        return dto.getCategory() != null
                && OWN_TRANSFER_CATEGORIES.contains(dto.getCategory().trim().toLowerCase(Locale.ROOT));
    }

    /** So os digitos do CPF ou CNPJ; nulo se ausente, incompleto ou mascarado. */
    private static String document(TransactionPaymentParticipant participant) {
        if (participant == null || participant.getDocumentNumber() == null
                || participant.getDocumentNumber().getValue() == null) {
            return null;
        }
        String digits = participant.getDocumentNumber().getValue().replaceAll("\\D", "");
        return digits.length() == 11 || digits.length() == 14 ? digits : null;
    }

    private static boolean isCreditCard(AccountEntity account) {
        return "CREDIT".equalsIgnoreCase(account.getType());
    }

    /** Mes de referencia no fuso America/Sao_Paulo, formato MM/yyyy. */
    public static String monthYear(OffsetDateTime date) {
        return date.atZoneSameInstant(SAO_PAULO).format(MONTH_YEAR);
    }
}
