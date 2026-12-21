package com.example.financas.config.security;

import com.example.financas.config.jwt.AccessTokenJwt;
import com.example.financas.user.domain.entity.User;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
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

    private final AccessTokenJwt accessTokenJwt;
    private final UserDetailsService userDetailsService;

    public SecurityFilter(AccessTokenJwt accessTokenJwt, UserDetailsService userDetailsService) {
        this.accessTokenJwt = accessTokenJwt;
        this.userDetailsService = userDetailsService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        var token = this.recoverToken(request);
        if (token != null) {
            var identity = accessTokenJwt.validateIdentity(token);
            if (identity != null) {
                try {
                    UserDetails user = userDetailsService.loadUserByUsername(identity.email());
                    if (!(user instanceof User account) || account.getDeletedAt() != null || !identity.matches(account.getId())) {
                        // Conta com exclusao pedida, ou e-mail agora de outra conta (id diferente da claim uid, ou claim ausente):
                        // o access token antigo deixa de valer (so o login reativa).
                        SecurityContextHolder.clearContext();
                        filterChain.doFilter(request, response);
                        return;
                    }
                    var authentication = new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities());
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                } catch (UsernameNotFoundException e) {
                    SecurityContextHolder.clearContext();
                }
            }
        }
        filterChain.doFilter(request, response);
    }

    private String recoverToken(HttpServletRequest request) {
        return BearerTokenExtractor.extract(request);
    }
 }
