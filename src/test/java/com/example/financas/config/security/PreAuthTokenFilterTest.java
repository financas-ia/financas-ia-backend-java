package com.example.financas.config.security;

import com.example.financas.config.jwt.AccessTokenJwt;
import com.example.financas.config.jwt.PreAuthTokenJwt;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PreAuthTokenFilterTest {

    private static final String ACCESS_SECRET = "test-access-secret-with-more-than-32-characters-01";
    private static final String PRE_AUTH_SECRET = "test-preauth-secret-with-more-than-32-characters-03";

    @Mock
    private UserDetailsService userDetailsService;
    @Mock
    private FilterChain chain;

    private PreAuthTokenJwt preAuthTokenJwt;
    private PreAuthTokenFilter filter;

    @BeforeEach
    void setUp() {
        preAuthTokenJwt = new PreAuthTokenJwt(PRE_AUTH_SECRET, Duration.ofMinutes(10), Clock.systemUTC());
        filter = new PreAuthTokenFilter(preAuthTokenJwt, userDetailsService);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private User user(String email) {
        User u = new User();
        u.setId(UUID.nameUUIDFromBytes(email.getBytes()));
        u.setEmail(email);
        u.setRole(RoleUser.USER);
        return u;
    }

    private MockHttpServletRequest request(String path, String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        if (authorization != null) {
            request.addHeader("Authorization", authorization);
        }
        return request;
    }

    private void run(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        verify(chain).doFilter(request, response);
    }

    @Test
    void doFilter_validPreAuthToken_authenticatesWithOnlyPreAuthRole() throws Exception {
        User u = user("u@x.com");
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);

        run(request("/auth/verify-2fa", "Bearer " + preAuthTokenJwt.generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()))));

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertSame(u, auth.getPrincipal());
        assertEquals(1, auth.getAuthorities().size());
        assertEquals(PreAuthTokenFilter.PRE_AUTH_ROLE, auth.getAuthorities().iterator().next().getAuthority());
    }

    @Test
    void doFilter_emailNowBelongsToAnotherAccount_leavesContextEmpty() throws Exception {
        User other = user("u@x.com");
        other.setId(UUID.randomUUID());
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(other);

        run(request("/auth/verify-2fa", "Bearer " + preAuthTokenJwt.generatePreAuthToken("u@x.com", UUID.randomUUID())));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_preAuthTokenWithoutUserIdClaim_leavesContextEmpty() throws Exception {
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(user("u@x.com"));
        String legacy = com.auth0.jwt.JWT.create().withIssuer("financas-api").withSubject("u@x.com")
                .withClaim("type", "pre_auth").withIssuedAt(java.time.Instant.now())
                .withExpiresAt(java.time.Instant.now().plusSeconds(300))
                .sign(com.auth0.jwt.algorithms.Algorithm.HMAC256(PRE_AUTH_SECRET));

        run(request("/auth/verify-2fa", "Bearer " + legacy));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_otherPath_isSkippedButChainContinues() throws Exception {
        run(request("/auth/login", "Bearer " + preAuthTokenJwt.generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()))));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(userDetailsService, never()).loadUserByUsername(anyString());
    }

    @Test
    void doFilter_noHeader_leavesContextEmptyAndContinues() throws Exception {
        run(request("/auth/verify-2fa", null));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_headerWithoutBearerPrefix_leavesContextEmpty() throws Exception {
        run(request("/auth/verify-2fa", preAuthTokenJwt.generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()))));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_tokenWithExtraSpaces_isStillAccepted() throws Exception {
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(user("u@x.com"));

        run(request("/auth/verify-2fa", "Bearer   " + preAuthTokenJwt.generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes())) + " "));

        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_garbageToken_leavesContextEmpty() throws Exception {
        run(request("/auth/verify-2fa", "Bearer lixo"));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(userDetailsService, never()).loadUserByUsername(anyString());
    }

    @Test
    void doFilter_expiredToken_leavesContextEmpty() throws Exception {
        Clock past = Clock.fixed(Instant.now().minusSeconds(3600), ZoneOffset.UTC);
        String expired = new PreAuthTokenJwt(PRE_AUTH_SECRET, Duration.ofMinutes(10), past).generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()));

        run(request("/auth/verify-2fa", "Bearer " + expired));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_accessToken_doesNotAuthenticate() throws Exception {
        String access = new AccessTokenJwt(ACCESS_SECRET, Duration.ofMinutes(10), Clock.systemUTC()).generateToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()), RoleUser.USER);

        run(request("/auth/verify-2fa", "Bearer " + access));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(userDetailsService, never()).loadUserByUsername(anyString());
    }

    @Test
    void doFilter_userRemoved_clearsContextAndContinues() throws Exception {
        when(userDetailsService.loadUserByUsername("gone@x.com")).thenThrow(new UsernameNotFoundException("Not found"));

        run(request("/auth/verify-2fa", "Bearer " + preAuthTokenJwt.generatePreAuthToken("gone@x.com", java.util.UUID.nameUUIDFromBytes("gone@x.com".getBytes()))));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_blockedUser_leavesContextEmpty() throws Exception {
        User u = user("u@x.com");
        u.setStatus(com.example.financas.user.domain.enums.UserStatus.BLOCKED);
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);

        run(request("/auth/verify-2fa", "Bearer " + preAuthTokenJwt.generatePreAuthToken("u@x.com", u.getId())));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }
}
