package com.example.financas.shared.money;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class MoneyUtilTest {

    @Test
    void scale_halfUp_roundsUp() {
        assertEquals(new BigDecimal("2.35"), MoneyUtil.scale(new BigDecimal("2.345")));
    }

    @Test
    void scale_belowHalf_roundsDown() {
        assertEquals(new BigDecimal("2.34"), MoneyUtil.scale(new BigDecimal("2.344")));
    }

    @Test
    void scale_negative_roundsAwayFromZero() {
        assertEquals(new BigDecimal("-2.35"), MoneyUtil.scale(new BigDecimal("-2.345")));
    }

    @Test
    void scale_null_returnsZero() {
        assertEquals(new BigDecimal("0.00"), MoneyUtil.scale(null));
    }

    @Test
    void fromDouble_binaryNoise_isRemoved() {
        assertEquals(new BigDecimal("0.30"), MoneyUtil.fromDouble(0.1 + 0.2));
    }

    @Test
    void fromDouble_pluggyValue_usesHalfUp() {
        assertEquals(new BigDecimal("10.01"), MoneyUtil.fromDouble(10.005));
    }

    @Test
    void fromDouble_null_returnsZero() {
        assertEquals(new BigDecimal("0.00"), MoneyUtil.fromDouble(null));
    }

    @Test
    void divide_valid_roundsToTwoDecimals() {
        assertEquals(new BigDecimal("33.33"), MoneyUtil.divide(new BigDecimal("100"), new BigDecimal("3")));
        assertEquals(new BigDecimal("66.67"), MoneyUtil.divide(new BigDecimal("200"), new BigDecimal("3")));
    }

    @Test
    void divide_zeroDivisor_throws() {
        assertThrows(ArithmeticException.class, () -> MoneyUtil.divide(BigDecimal.ONE, BigDecimal.ZERO));
        assertThrows(ArithmeticException.class, () -> MoneyUtil.divide(BigDecimal.ONE, null));
    }

    @Test
    void divide_nullDividend_returnsZero() {
        assertEquals(new BigDecimal("0.00"), MoneyUtil.divide(null, new BigDecimal("3")));
    }

    @Test
    void nonNegative_negative_returnsZero() {
        assertEquals(new BigDecimal("0.00"), MoneyUtil.nonNegative(new BigDecimal("-5")));
        assertEquals(new BigDecimal("5.00"), MoneyUtil.nonNegative(new BigDecimal("5")));
        assertEquals(new BigDecimal("0.00"), MoneyUtil.nonNegative(null));
    }

    @Test
    void isBrl_variants_acceptsOnlyBrl() {
        assertTrue(MoneyUtil.isBrl("BRL"));
        assertTrue(MoneyUtil.isBrl("brl"));
        assertTrue(MoneyUtil.isBrl(" BRL "));
        assertFalse(MoneyUtil.isBrl("USD"));
        assertFalse(MoneyUtil.isBrl(" "));
        assertFalse(MoneyUtil.isBrl(null));
    }
}
