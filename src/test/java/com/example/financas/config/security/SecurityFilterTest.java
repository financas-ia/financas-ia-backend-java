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
class SecurityFilterTest {

    private static final String ACCESS_SECRET = "test-access-secret-with-more-than-32-characters-01";
    private static final String PRE_AUTH_SECRET = "test-preauth-secret-with-more-than-32-characters-03";

    @Mock
    private UserDetailsService userDetailsService;
    @Mock
    private FilterChain chain;

    private AccessTokenJwt accessTokenJwt;
    private SecurityFilter filter;

    @BeforeEach
    void setUp() {
        accessTokenJwt = new AccessTokenJwt(ACCESS_SECRET, Duration.ofMinutes(10), Clock.systemUTC());
        filter = new SecurityFilter(accessTokenJwt, userDetailsService);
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

    private MockHttpServletRequest request(String authorization) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/users");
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
    void doFilter_noHeader_leavesContextEmptyAndContinues() throws Exception {
        run(request(null));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(userDetailsService, never()).loadUserByUsername(anyString());
    }

    @Test
    void doFilter_headerWithoutBearerPrefix_leavesContextEmptyAndContinues() throws Exception {
        run(request(accessTokenJwt.generateToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()), RoleUser.USER)));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(userDetailsService, never()).loadUserByUsername(anyString());
    }

    @Test
    void doFilter_validToken_authenticatesUserAndContinues() throws Exception {
        User u = user("u@x.com");
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);

        run(request("Bearer " + accessTokenJwt.generateToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()), RoleUser.USER)));

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertSame(u, auth.getPrincipal());
        assertTrue(auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_USER")));
    }

    @Test
    void doFilter_accountWithDeletionRequested_leavesContextEmptyAndContinues() throws Exception {
        User u = user("u@x.com");
        u.setDeletedAt(Instant.parse("2026-12-10T00:00:00Z"));
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);

        run(request("Bearer " + accessTokenJwt.generateToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()), RoleUser.USER)));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_emailNowBelongsToAnotherAccount_leavesContextEmptyAndContinues() throws Exception {
        // token emitido para a conta A; o e-mail foi reaproveitado pela conta B (outro id)
        User b = user("u@x.com");
        b.setId(UUID.randomUUID());
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(b);

        run(request("Bearer " + accessTokenJwt.generateToken("u@x.com", UUID.randomUUID(), RoleUser.USER)));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_tokenWithoutUserIdClaim_leavesContextEmptyAndContinues() throws Exception {
        User u = user("u@x.com");
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);
        String legacy = com.auth0.jwt.JWT.create().withIssuer("financas-api").withSubject("u@x.com")
                .withIssuedAt(Instant.now()).withExpiresAt(Instant.now().plusSeconds(300))
                .sign(com.auth0.jwt.algorithms.Algorithm.HMAC256(ACCESS_SECRET));

        run(request("Bearer " + legacy));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_tokenWithExtraSpaces_isStillAccepted() throws Exception {
        User u = user("u@x.com");
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);

        run(request("Bearer   " + accessTokenJwt.generateToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()), RoleUser.USER) + "  "));

        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_garbageToken_leavesContextEmptyAndContinues() throws Exception {
        run(request("Bearer lixo"));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(userDetailsService, never()).loadUserByUsername(anyString());
    }

    @Test
    void doFilter_expiredToken_leavesContextEmptyAndContinues() throws Exception {
        Clock past = Clock.fixed(Instant.now().minusSeconds(3600), ZoneOffset.UTC);
        String expired = new AccessTokenJwt(ACCESS_SECRET, Duration.ofMinutes(10), past).generateToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()), RoleUser.USER);

        run(request("Bearer " + expired));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(userDetailsService, never()).loadUserByUsername(anyString());
    }

    @Test
    void doFilter_tokenSignedWithOtherSecret_leavesContextEmpty() throws Exception {
        String foreign = new AccessTokenJwt("another-secret-with-more-than-32-characters-xx",
                Duration.ofMinutes(10), Clock.systemUTC()).generateToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()), RoleUser.USER);

        run(request("Bearer " + foreign));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_userRemoved_clearsContextAndContinues() throws Exception {
        when(userDetailsService.loadUserByUsername("gone@x.com")).thenThrow(new UsernameNotFoundException("Not found"));

        run(request("Bearer " + accessTokenJwt.generateToken("gone@x.com", java.util.UUID.nameUUIDFromBytes("gone@x.com".getBytes()), RoleUser.USER)));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void doFilter_preAuthToken_doesNotAuthenticate() throws Exception {
        String preAuth = new PreAuthTokenJwt(PRE_AUTH_SECRET, Duration.ofMinutes(10), Clock.systemUTC())
                .generatePreAuthToken("u@x.com", java.util.UUID.nameUUIDFromBytes("u@x.com".getBytes()));

        run(request("Bearer " + preAuth));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(userDetailsService, never()).loadUserByUsername(anyString());
    }

    @Test
    void doFilter_blockedUser_leavesContextEmptyAndContinues() throws Exception {
        User u = user("u@x.com");
        u.setStatus(com.example.financas.user.domain.enums.UserStatus.BLOCKED);
        when(userDetailsService.loadUserByUsername("u@x.com")).thenReturn(u);

        run(request("Bearer " + accessTokenJwt.generateToken("u@x.com", u.getId(), u.getRole())));

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }
}
