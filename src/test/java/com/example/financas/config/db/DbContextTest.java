package com.example.financas.config.db;

import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DbContextTest {

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private static User user(RoleUser role) {
        User u = new User();
        u.setId(UUID.randomUUID());
        u.setRole(role);
        return u;
    }

    @Test
    void resolve_semContexto_devolveVazio() {
        assertThat(DbContext.resolve()).isEmpty();
    }

    @Test
    void resolve_principalUsuario_usaIdENaoEhAdmin() {
        User u = user(RoleUser.USER);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(u, null, AuthorityUtils.createAuthorityList("ROLE_USER")));

        DbContext.Resolved r = DbContext.resolve().orElseThrow();

        assertThat(r.userId()).isEqualTo(u.getId());
        assertThat(r.admin()).isFalse();
        assertThat(r.system()).isFalse();
    }

    @Test
    void resolve_authorityAdmin_ehAdmin() {
        User u = user(RoleUser.ADMIN);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(u, null, AuthorityUtils.createAuthorityList("ROLE_ADMIN")));

        assertThat(DbContext.resolve().orElseThrow().admin()).isTrue();
    }

    @Test
    void resolve_preAuthDeUsuarioAdmin_naoEhAdmin() {
        User u = user(RoleUser.ADMIN);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(u, null, AuthorityUtils.createAuthorityList("ROLE_PRE_AUTH")));

        DbContext.Resolved r = DbContext.resolve().orElseThrow();

        assertThat(r.userId()).isEqualTo(u.getId());
        assertThat(r.admin()).isFalse();
    }

    @Test
    void resolve_anonimoOuPrincipalNaoUsuario_devolveVazio() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        assertThat(DbContext.resolve()).isEmpty();

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("string-principal", null, List.of()));
        assertThat(DbContext.resolve()).isEmpty();
    }

    @Test
    void systemContext_dentroDoBloco_resolveSistemaComReasonEDepoisRestaura() {
        SystemContext.run("job:teste", () -> {
            DbContext.Resolved r = DbContext.resolve().orElseThrow();
            assertThat(r.system()).isTrue();
            assertThat(r.reason()).isEqualTo("job:teste");
            assertThat(r.userId()).isNull();
        });

        assertThat(DbContext.resolve()).isEmpty();
    }

    @Test
    void systemContext_reasonVazio_lancaIllegalArgument() {
        assertThatThrownBy(() -> SystemContext.run(" ", () -> { }))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SystemContext.run(null, () -> "x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void userContext_runAs_vencePrincipalDoSecurityContextERestauraDepois() {
        User principal = user(RoleUser.ADMIN);
        UUID other = UUID.randomUUID();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, AuthorityUtils.createAuthorityList("ROLE_ADMIN")));

        UserContext.runAs(other, () -> {
            DbContext.Resolved r = DbContext.resolve().orElseThrow();
            assertThat(r.userId()).isEqualTo(other);
            assertThat(r.admin()).isFalse();
            assertThat(r.system()).isFalse();
        });

        assertThat(DbContext.resolve().orElseThrow().userId()).isEqualTo(principal.getId());
    }

    @Test
    void userContext_userIdNulo_lancaIllegalArgument() {
        assertThatThrownBy(() -> UserContext.runAs(null, () -> "x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void contexto_comExcecaoNoBloco_restauraOverride() {
        assertThatThrownBy(() -> SystemContext.run("job:falha", () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(DbContext.resolve()).isEmpty();
    }
}
