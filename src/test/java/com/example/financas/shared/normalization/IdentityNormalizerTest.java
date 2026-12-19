package com.example.financas.shared.normalization;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class IdentityNormalizerTest {

    @Test
    void normalizeEmail_trimAndCase_returnsCanonical() {
        assertEquals("ana@exemplo.com", IdentityNormalizer.normalizeEmail("  Ana@Exemplo.COM "));
    }

    @Test
    void normalize_nullOrBlank_returnsNull() {
        assertNull(IdentityNormalizer.normalizeEmail(null));
        assertNull(IdentityNormalizer.normalizeEmail("   "));
        assertNull(IdentityNormalizer.normalizeCpf(null));
        assertNull(IdentityNormalizer.normalizeCpf("   "));
        assertNull(IdentityNormalizer.maskCpf(null));
        assertNull(IdentityNormalizer.maskCpf("  "));
    }

    @Test
    void normalizeCpf_masked_returnsDigits() {
        assertEquals("52998224725", IdentityNormalizer.normalizeCpf("529.982.247-25"));
    }

    @Test
    void isValidCpf_validAndInvalid() {
        assertTrue(IdentityNormalizer.isValidCpf("52998224725"));
        assertTrue(IdentityNormalizer.isValidCpf("529.982.247-25"));
        assertFalse(IdentityNormalizer.isValidCpf("11111111111"));
        assertFalse(IdentityNormalizer.isValidCpf("1234567890"));
        assertFalse(IdentityNormalizer.isValidCpf("52998224726"));
        assertFalse(IdentityNormalizer.isValidCpf(null));
    }

    @Test
    void maskCpf_variousInputs_neverLeaksFullValue() {
        assertEquals("***.982.247-**", IdentityNormalizer.maskCpf("52998224725"));
        assertEquals("***.982.247-**", IdentityNormalizer.maskCpf("529.982.247-25"));
        assertEquals("***.***.***-**", IdentityNormalizer.maskCpf("12345"));
    }

    @Test
    void normalizeEmail_turkishLocale_usesRootLocale() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertEquals("i@x.com", IdentityNormalizer.normalizeEmail("I@X.COM"));
        } finally {
            Locale.setDefault(previous);
        }
    }
}
