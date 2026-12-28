package com.example.financas.pluggy.service;

import ai.pluggy.client.response.Transaction;
import ai.pluggy.client.response.TransactionType;
import com.example.financas.pluggy.domain.entity.AccountEntity;
import com.example.financas.pluggy.domain.entity.CardMovement;
import com.example.financas.pluggy.domain.entity.Transactions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class PluggyTransactionMapperTest {

    private static final java.util.UUID FOOD_ID = java.util.UUID.randomUUID();
    private final com.example.financas.category.service.PluggyCategoryResolver categoryResolver = name -> {
        com.example.financas.category.domain.entity.Category c = new com.example.financas.category.domain.entity.Category();
        c.setId("Food".equals(name) ? FOOD_ID : com.example.financas.category.domain.entity.Category.OTHERS_ID);
        return c;
    };

    private final PluggyTransactionMapper mapper = new PluggyTransactionMapper(categoryResolver);

    private Transaction tx(String id, Double amount, String date, String category, TransactionType type) {
        Transaction t = new Transaction();
        t.setId(id);
        t.setDescription("desc " + id);
        t.setAmount(amount);
        t.setDate(date);
        t.setCategory(category);
        t.setType(type);
        return t;
    }

    @Test
    @DisplayName("toEntity - Copia todos os campos e usa o mes de Sao Paulo")
    void toEntity_complete_mapsAllFields() {
        AccountEntity account = new AccountEntity();

        Transactions t = mapper.toEntity(
                tx("t1", -50.0, "2026-03-31T23:30:00.000-03:00", "Food", TransactionType.DEBIT), account).orElseThrow();

        assertEquals("t1", t.getPluggyTransactionsId());
        assertEquals("desc t1", t.getDescription());
        assertEquals(0, new BigDecimal("-50.0").compareTo(t.getAmount()));
        assertEquals(OffsetDateTime.parse("2026-03-31T23:30:00.000-03:00"), t.getDate());
        assertEquals(FOOD_ID, t.getCategoryId());
        assertEquals("DEBIT", t.getType());
        assertEquals("03/2026", t.getMonthYear());
        assertSame(account, t.getAccount());
    }

    @Test
    @DisplayName("toEntity - Categoria ausente ou em branco vira Others e tipo ausente vem do sinal")
    void toEntity_noCategoryNoType_usesDefaults() {
        Transactions a = mapper.toEntity(tx("a", 1.0, "2026-03-10T10:00:00.000Z", null, null), new AccountEntity()).orElseThrow();
        Transactions b = mapper.toEntity(tx("b", 1.0, "2026-03-10T10:00:00.000Z", "  ", null), new AccountEntity()).orElseThrow();

        assertEquals(com.example.financas.category.domain.entity.Category.OTHERS_ID, a.getCategoryId());
        assertEquals("CREDIT", a.getType());
    }

    @Test
    @DisplayName("toEntity - 02:00Z do dia 1 pertence ao mes anterior em Sao Paulo")
    void toEntity_monthBoundary_usesSaoPauloMonth() {
        Transactions t = mapper.toEntity(
                tx("t1", -1.0, "2026-04-01T02:00:00.000Z", "Food", TransactionType.DEBIT), new AccountEntity()).orElseThrow();

        assertEquals("03/2026", t.getMonthYear());
    }

    @Test
    @DisplayName("toEntity - Transacao antiga importada hoje usa o mes da propria data, nao o da importacao")
    void toEntity_oldTransaction_usesTransactionMonthNotImportMonth() {
        Transactions t = mapper.toEntity(
                tx("t1", -1.0, "2025-03-15T12:00:00.000Z", "Food", TransactionType.DEBIT), new AccountEntity()).orElseThrow();

        assertEquals("03/2025", t.getMonthYear());
    }

    @Test
    @DisplayName("toEntity - Meia-noite em Sao Paulo (03:00Z) ja pertence ao mes seguinte")
    void toEntity_midnightSaoPaulo_usesNextMonth() {
        Transactions t = mapper.toEntity(
                tx("t1", -1.0, "2026-04-01T03:00:00.000Z", "Food", TransactionType.DEBIT), new AccountEntity()).orElseThrow();

        assertEquals("04/2026", t.getMonthYear());
    }

    @Test
    @DisplayName("toEntity - Sem data ou sem valor e ignorada")
    void toEntity_missingDateOrAmount_returnsEmpty() {
        assertEquals(Optional.empty(), mapper.toEntity(tx("t1", -1.0, null, "Food", TransactionType.DEBIT), new AccountEntity()));
        assertEquals(Optional.empty(), mapper.toEntity(tx("t2", null, "2026-03-10T10:00:00.000Z", "Food", TransactionType.DEBIT), new AccountEntity()));
    }

    @Test
    @DisplayName("monthYear - Formato MM/yyyy no fuso America/Sao_Paulo")
    void monthYear_utcInstant_formatsInSaoPaulo() {
        assertEquals("12/2025", PluggyTransactionMapper.monthYear(OffsetDateTime.parse("2026-01-01T01:00:00Z")));
    }

    private static AccountEntity accountOfType(String type) {
        AccountEntity account = new AccountEntity();
        account.setType(type);
        return account;
    }

    private BigDecimal amountOf(String accountType, double amount, TransactionType type) {
        return mapper.toEntity(tx("c", amount, "2026-03-10T10:00:00.000Z", "Food", type), accountOfType(accountType))
                .orElseThrow().getAmount();
    }

    @Test
    void toEntity_creditAccountDebit_storesNegative() {
        assertEquals(new BigDecimal("-100.00"), amountOf("CREDIT", 100.0, TransactionType.DEBIT));
        assertEquals(new BigDecimal("-100.00"), amountOf("credit", -100.0, TransactionType.DEBIT));
    }

    @Test
    void toEntity_creditAccountCredit_storesPositive() {
        assertEquals(new BigDecimal("100.00"), amountOf("CREDIT", -100.0, TransactionType.CREDIT));
        assertEquals(new BigDecimal("100.00"), amountOf("CREDIT", 100.0, TransactionType.CREDIT));
    }

    @Test
    void toEntity_creditAccountWithoutType_invertsSignAndDerivesType() {
        Transactions t = mapper.toEntity(
                tx("c", 100.0, "2026-03-10T10:00:00.000Z", "Food", null), accountOfType("CREDIT")).orElseThrow();

        assertEquals(new BigDecimal("-100.00"), t.getAmount());
        assertEquals("DEBIT", t.getType());
        Transactions credit = mapper.toEntity(
                tx("c", -100.0, "2026-03-10T10:00:00.000Z", "Food", null), accountOfType("CREDIT")).orElseThrow();
        assertEquals(new BigDecimal("100.00"), credit.getAmount());
        assertEquals("CREDIT", credit.getType());
    }

    @Test
    void toEntity_bankAccountWithoutType_derivesTypeFromSign() {
        assertEquals("DEBIT", map("BANK", -50.0, null, null, null).getType());
        assertEquals("CREDIT", map("BANK", 50.0, null, null, null).getType());
        assertEquals("CREDIT", map("BANK", 0.0, null, null, null).getType());
    }

    @Test
    void toEntity_missingOrBlankDescription_usesDefault() {
        Transaction missing = tx("a", -1.0, "2026-03-10T10:00:00.000Z", "Food", TransactionType.DEBIT);
        missing.setDescription(null);
        Transaction blank = tx("b", -1.0, "2026-03-10T10:00:00.000Z", "Food", TransactionType.DEBIT);
        blank.setDescription("   ");

        assertEquals("Sem descrição", mapper.toEntity(missing, new AccountEntity()).orElseThrow().getDescription());
        assertEquals("Sem descrição", mapper.toEntity(blank, new AccountEntity()).orElseThrow().getDescription());
    }

    private Transactions map(String accountType, double amount, String category, TransactionType type, String operationType) {
        Transaction dto = tx("m", amount, "2026-03-10T10:00:00.000Z", category, type);
        dto.setOperationType(operationType);
        return mapper.toEntity(dto, accountOfType(accountType)).orElseThrow();
    }

    @Test
    void toEntity_bankBillPaymentCategory_classifiesBillPayment() {
        assertEquals(CardMovement.BILL_PAYMENT,
                map("BANK", -100.0, "Credit card payment", TransactionType.DEBIT, null).getCardMovement());
        assertEquals(CardMovement.BILL_PAYMENT,
                map("BANK", -100.0, "  CREDIT CARD PAYMENT ", null, null).getCardMovement());
        assertNull(map("BANK", 100.0, "Credit card payment", TransactionType.CREDIT, null).getCardMovement());
        assertNull(map("BANK", -100.0, "Food", TransactionType.DEBIT, "ESTORNO").getCardMovement());
        assertNull(map("BANK", -100.0, null, TransactionType.DEBIT, null).getCardMovement());
        assertNull(map("CREDIT", 100.0, "Credit card payment", TransactionType.DEBIT, null).getCardMovement());
    }

    private static ai.pluggy.client.response.TransactionPaymentParticipant participant(String document) {
        var p = new ai.pluggy.client.response.TransactionPaymentParticipant();
        if (document != null) {
            p.setDocumentNumber(ai.pluggy.client.response.DocumentNumber.builder().type("CPF").value(document).build());
        }
        return p;
    }

    private boolean ownTransfer(String accountType, double amount, String category, String payer, String receiver) {
        Transaction dto = tx("m", amount, "2026-03-10T10:00:00.000Z", category, null);
        var payment = new ai.pluggy.client.response.PaymentData();
        payment.setPayer(participant(payer));
        payment.setReceiver(participant(receiver));
        dto.setPaymentData(payment);
        return mapper.toEntity(dto, accountOfType(accountType)).orElseThrow().isOwnTransfer();
    }

    @Test
    void toEntity_sameDocument_isOwnTransferOnBothSides() {
        assertTrue(ownTransfer("BANK", -10.0, "Transfer - PIX", "111.444.777-35", "11144477735"));
        assertTrue(ownTransfer("BANK", 10.0, null, "111.444.777-35", "111.444.777-35"));
    }

    @Test
    void toEntity_differentDocuments_prevailOverCategory() {
        assertFalse(ownTransfer("BANK", -10.0, "Same person transfer - PIX", "111.444.777-35", "529.982.247-25"));
    }

    @Test
    void toEntity_missingOrMaskedDocument_usesCategory() {
        assertTrue(ownTransfer("BANK", -10.0, " SAME PERSON TRANSFER - PIX ", "111.444.777-35", null));
        assertTrue(ownTransfer("BANK", -10.0, "Same person transfer", "***.444.777-**", "***.444.777-**"));
        assertFalse(ownTransfer("BANK", -10.0, "Transfer - PIX", "***.444.777-**", "***.444.777-**"));
    }

    @Test
    void toEntity_withoutPaymentData_usesCategory() {
        assertTrue(map("BANK", -10.0, "Same person transfer - TED", TransactionType.DEBIT, null).isOwnTransfer());
        assertTrue(map("BANK", 10.0, "Same person transfer - Bank", TransactionType.CREDIT, null).isOwnTransfer());
        assertFalse(map("BANK", -10.0, "Same person transfer - Cash", TransactionType.DEBIT, null).isOwnTransfer());
        assertFalse(map("BANK", -10.0, "Transfer - PIX", TransactionType.DEBIT, null).isOwnTransfer());
        assertFalse(map("BANK", -10.0, null, TransactionType.DEBIT, null).isOwnTransfer());
    }

    @Test
    void toEntity_cardOrBillPayment_isNeverOwnTransfer() {
        assertFalse(ownTransfer("CREDIT", -10.0, "Same person transfer", "11144477735", "11144477735"));
        assertFalse(ownTransfer("BANK", -10.0, "Credit card payment", "11144477735", "11144477735"));
    }

    @Test
    void toEntity_creditAccountRefund_classifiesOnlyPositiveEstorno() {
        assertEquals(CardMovement.REFUND,
                map("CREDIT", -30.0, "Food", TransactionType.CREDIT, "ESTORNO").getCardMovement());
        assertEquals(CardMovement.REFUND, map("CREDIT", -30.0, null, null, "ESTORNO").getCardMovement());
        assertNull(map("CREDIT", 30.0, "Food", TransactionType.DEBIT, "ESTORNO").getCardMovement());
        assertNull(map("CREDIT", -30.0, "Food", TransactionType.CREDIT, "PAGAMENTO_FATURA").getCardMovement());
        assertNull(map("CREDIT", -30.0, "Food", TransactionType.CREDIT, null).getCardMovement());
        assertNull(map("BANK", 30.0, "Food", TransactionType.CREDIT, "ESTORNO").getCardMovement());
    }

    private Transactions mapSandbox(String accountType, double amount, String category, TransactionType type, String operationType) {
        Transaction dto = tx("s", amount, "2026-12-01T10:00:00.000Z", category, type);
        dto.setOperationType(operationType);
        AccountEntity account = accountOfType(accountType);
        account.setItem(new com.example.financas.pluggy.domain.entity.Item());
        account.getItem().setSandbox(true);
        return mapper.toEntity(dto, account).orElseThrow();
    }

    @Test
    void toEntity_sandboxCardPurchase_isExpenseWhateverSignOrType() {
        for (TransactionType type : new TransactionType[]{TransactionType.CREDIT, TransactionType.DEBIT, null}) {
            for (double amount : new double[]{-55.9, 55.9}) {
                Transactions t = mapSandbox("CREDIT", amount, "Video streaming", type, null);
                assertEquals(new BigDecimal("-55.90"), t.getAmount());
                assertEquals("DEBIT", t.getType());
                assertNull(t.getCardMovement());
            }
        }
    }

    @Test
    void toEntity_sandboxCardRefundOrPayment_staysCredit() {
        Transactions refund = mapSandbox("CREDIT", -30.0, "Food", TransactionType.CREDIT, "ESTORNO");
        assertEquals(new BigDecimal("30.00"), refund.getAmount());
        assertEquals(CardMovement.REFUND, refund.getCardMovement());
        assertEquals("CREDIT", mapSandbox("CREDIT", -30.0, null, TransactionType.CREDIT, "PAGAMENTO_FATURA").getType());
        assertEquals("CREDIT", mapSandbox("CREDIT", -30.0, "Credit card payment", TransactionType.CREDIT, null).getType());
    }

    @Test
    void toEntity_sandboxBankAccount_keepsPayload() {
        Transactions salary = mapSandbox("BANK", 8500.0, "Salary", TransactionType.CREDIT, null);
        assertEquals(new BigDecimal("8500.00"), salary.getAmount());
        assertEquals("CREDIT", salary.getType());
    }

    @Test
    void toEntity_realCardNegativeCredit_isStillPayment() {
        AccountEntity account = accountOfType("CREDIT");
        account.setItem(new com.example.financas.pluggy.domain.entity.Item());

        Transactions t = mapper.toEntity(
                tx("r", -55.9, "2026-12-01T10:00:00.000Z", null, TransactionType.CREDIT), account).orElseThrow();

        assertEquals(new BigDecimal("55.90"), t.getAmount());
        assertEquals("CREDIT", t.getType());
    }

    @Test
    void toEntity_bankOrUnknownAccount_keepsPayloadSign() {
        assertEquals(new BigDecimal("-50.00"), amountOf("BANK", -50.0, TransactionType.DEBIT));
        assertEquals(new BigDecimal("50.00"), amountOf("BANK", 50.0, TransactionType.CREDIT));
        assertEquals(new BigDecimal("50.00"), amountOf("BANK", 50.0, TransactionType.DEBIT));
        assertEquals(new BigDecimal("50.00"), amountOf(null, 50.0, TransactionType.DEBIT));
    }
}
