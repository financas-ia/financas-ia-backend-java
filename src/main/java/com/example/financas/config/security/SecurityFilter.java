package com.example.financas.config.security;

import com.example.financas.config.jwt.AccessTokenJwt;
import com.example.financas.user.domain.entity.User;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class SecurityFilter extends OncePerRequestFilter {

    static final String USER_ID_KEY = "userId";

    private final AccessTokenJwt accessTokenJwt;
    private final UserDetailsService userDetailsService;

    public SecurityFilter(AccessTokenJwt accessTokenJwt, UserDetailsService userDetailsService) {
        this.accessTokenJwt = accessTokenJwt;
        this.userDetailsService = userDetailsService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        try {
            authenticate(request);
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(USER_ID_KEY);
        }
    }

    private void authenticate(HttpServletRequest request) {
        var token = this.recoverToken(request);
        if (token != null) {
            var identity = accessTokenJwt.validateIdentity(token);
            if (identity != null) {
                try {
                    UserDetails user = userDetailsService.loadUserByUsername(identity.email());
                    if (!(user instanceof User account) || account.getDeletedAt() != null || account.isBlocked()
                            || !identity.matches(account.getId())) {
                        // Conta com exclusao pedida, ou e-mail agora de outra conta (id diferente da claim uid, ou claim ausente):
                        // o access token antigo deixa de valer (so o login reativa).
                        SecurityContextHolder.clearContext();
                        return;
                    }
                    var authentication = new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities());
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                    // Pseudonimo (UUID) para correlacionar logs; nunca e-mail.
                    MDC.put(USER_ID_KEY, account.getId().toString());
                } catch (UsernameNotFoundException e) {
                    SecurityContextHolder.clearContext();
                }
            }
        }
    }

    private String recoverToken(HttpServletRequest request) {
        return BearerTokenExtractor.extract(request);
    }
 }
