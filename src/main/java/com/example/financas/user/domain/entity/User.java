package com.example.financas.user.domain.entity;

import com.example.financas.auth.domain.entity.PasswordRecovery;
import com.example.financas.auth.domain.entity.RefreshToken;
import com.example.financas.config.interfaces.UuidV7;
import com.example.financas.user.domain.enums.RoleUser;
import com.example.financas.user.domain.enums.UserStatus;
import org.hibernate.annotations.DynamicUpdate;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "users")
// So as colunas alteradas vao no UPDATE: uma escrita concorrente de outro campo nao desfaz um bloqueio.
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@EntityListeners(AuditingEntityListener.class)
public class User implements UserDetails {

    @Id
    @UuidV7
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    // Unicidade so entre usuarios nao excluidos: indices parciais da V13 (WHERE deleted_at IS NULL).
    @Column(nullable = false)
    private String email;

    // Nulo so depois da anonimizacao.
    private String cpf;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String password;

    @Column(name = "date_of_birth", nullable = false)
    private LocalDate dateOfBirth;

    @Column(name = "phone_number", nullable = false)
    private String phoneNumber;

    @Column(name = "photo_url")
    private String photoUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RoleUser role = RoleUser.USER;

    @Column(name = "two_factor_enabled", nullable = false)
    private boolean twoFactorEnabled = false;

    /** Nulo enquanto o e-mail do cadastro nao foi confirmado (#158); so e exigido com a verificacao ligada. */
    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    /** Bloqueio por moderacao (ADMIN); independente da exclusao de conta. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserStatus status = UserStatus.ACTIVE;

    /** Pedido de exclusao da conta; nulo enquanto a conta esta ativa. Login durante a carencia limpa o campo. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** Fim da carencia: a partir daqui o job anonimiza e a reativacao deixa de ser possivel. */
    @Column(name = "purge_after")
    private Instant purgeAfter;

    @Column(name = "anonymized_at")
    private Instant anonymizedAt;

    /** Ultimo login, verify-2fa ou refresh; nulo se nunca houve desde a V22. */
    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<RefreshToken> tokens = new ArrayList<>();

    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<PasswordRecovery> passwordRecoveries = new ArrayList<>();

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    public boolean isBlocked() {
        return this.status == UserStatus.BLOCKED;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        String nomeDaPermissao = "ROLE_" + this.role.getRole();
        return List.of(new SimpleGrantedAuthority(nomeDaPermissao));
    }

    @Override
    public String getUsername() {
        return this.email;
    }

    @Override
    public String getPassword() {
        return this.password;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return true;
    }
}
