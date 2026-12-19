package com.example.financas.config.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class BearerTokenExtractorTest {

    private MockHttpServletRequest requestWith(String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        return request;
    }

    @Test
    void extract_validHeader_returnsToken() {
        assertEquals("abc.def", BearerTokenExtractor.extract(requestWith("Bearer abc.def")));
    }

    @Test
    void extract_extraSpacesAround_trimsToken() {
        assertEquals("abc.def", BearerTokenExtractor.extract(requestWith("Bearer    abc.def   ")));
    }

    @Test
    void extract_missingHeader_returnsNull() {
        assertNull(BearerTokenExtractor.extract(requestWith(null)));
    }

    @Test
    void extract_withoutBearerPrefix_returnsNull() {
        assertNull(BearerTokenExtractor.extract(requestWith("abc.def")));
        assertNull(BearerTokenExtractor.extract(requestWith("Basic abc")));
    }

    @Test
    void extract_lowercasePrefix_returnsNull() {
        assertNull(BearerTokenExtractor.extract(requestWith("bearer abc")));
    }

    @Test
    void extract_prefixOnly_returnsNull() {
        assertNull(BearerTokenExtractor.extract(requestWith("Bearer ")));
        assertNull(BearerTokenExtractor.extract(requestWith("Bearer    ")));
    }

    @Test
    void extract_prefixWithoutSpace_returnsNull() {
        assertNull(BearerTokenExtractor.extract(requestWith("Bearer")));
    }
}
