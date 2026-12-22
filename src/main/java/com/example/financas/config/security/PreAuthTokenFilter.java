package com.example.financas.config.security;

import com.example.financas.config.jwt.PreAuthTokenJwt;
import com.example.financas.user.domain.entity.User;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class PreAuthTokenFilter extends OncePerRequestFilter {

    public static final String PRE_AUTH_ROLE = "ROLE_PRE_AUTH";

    private final PreAuthTokenJwt preAuthTokenJwt;
    private final UserDetailsService userDetailsService;

    public PreAuthTokenFilter(PreAuthTokenJwt preAuthTokenJwt, UserDetailsService userDetailsService) {
        this.preAuthTokenJwt = preAuthTokenJwt;
        this.userDetailsService = userDetailsService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) throws ServletException {
        String path = request.getRequestURI();

        return !path.startsWith("/auth/verify-2fa");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        var token = BearerTokenExtractor.extract(request);
        if (token != null) {
            var identity = preAuthTokenJwt.validateIdentity(token);
            if (identity != null) {
                try {
                    UserDetails user = userDetailsService.loadUserByUsername(identity.email());
                    if (!(user instanceof User account) || account.getDeletedAt() != null || account.isBlocked()
                            || !identity.matches(account.getId())) {
                        SecurityContextHolder.clearContext();
                        filterChain.doFilter(request, response);
                        return;
                    }
                    var authentication = new UsernamePasswordAuthenticationToken(
                            user, null, List.of(new SimpleGrantedAuthority(PRE_AUTH_ROLE)));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                } catch (UsernameNotFoundException e) {
                    SecurityContextHolder.clearContext();
                }
            }
        }
        filterChain.doFilter(request, response);
    }
}
