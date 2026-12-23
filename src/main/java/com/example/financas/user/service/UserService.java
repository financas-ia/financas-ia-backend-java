package com.example.financas.user.service;

import com.example.financas.auth.service.AuthService;
import com.example.financas.auth.service.EmailVerificationService;
import com.example.financas.config.db.SystemContext;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.dto.BadRequestException;
import com.example.financas.shared.normalization.IdentityNormalizer;
import com.example.financas.pluggy.service.BudgetService;
import com.example.financas.user.domain.dto.CreateUserDTO;
import com.example.financas.user.domain.dto.UpdateUserDTO;
import com.example.financas.user.domain.dto.UserFilterDTO;
import com.example.financas.user.domain.dto.UserResponseDTO;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import com.example.financas.user.repository.spec.UserSpec;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.UUID;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthService authService;
    private final BudgetService budgetService;
    private final TransactionTemplate transactionTemplate;
    private final EmailVerificationService emailVerificationService;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder, AuthService authService, BudgetService budgetService,
                       PlatformTransactionManager transactionManager, EmailVerificationService emailVerificationService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authService = authService;
        this.budgetService = budgetService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.emailVerificationService = emailVerificationService;
    }

    /**
     * Cadastro publico (sem usuario logado): unicidade, insert e budget do mes rodam em contexto de sistema
     * (ADR-010), com a transacao aberta dentro do bloco. Corrida entre dois cadastros iguais vira 409 pela constraint.
     */
    public UserResponseDTO createUser(CreateUserDTO input) {
        String cpf = IdentityNormalizer.normalizeCpf(input.cpf());
        String email = IdentityNormalizer.normalizeEmail(input.email());
        if (!IdentityNormalizer.isValidCpf(cpf)) {
            throw new BadRequestException("CPF invalido");
        }
        CreateUserDTO createUserDTO = new CreateUserDTO(email, cpf, input.name(), input.password(),
                input.dateOfBirth(), input.phoneNumber());
        // Preenchido dentro da transacao; o e-mail de verificacao so sai depois do commit.
        String[] verificationToken = new String[1];
        try {
            UserResponseDTO created = SystemContext.run("auth:signup", () -> transactionTemplate.execute(status -> {
                if (this.userRepository.existsByCpf(createUserDTO.cpf())) {
                    throw new ConflictException("CPF already used");
                }

                if (this.userRepository.existsByEmail(createUserDTO.email())) {
                    throw new ConflictException("Email already used");
                }

                User user = new User();
                user.setCpf(createUserDTO.cpf());
                user.setEmail(createUserDTO.email());
                user.setName(createUserDTO.name());
                user.setDateOfBirth(createUserDTO.dateOfBirth());
                user.setPhoneNumber(createUserDTO.phoneNumber());
                user.setTwoFactorEnabled(false);
                String bcryptPassword = this.passwordEncoder.encode(createUserDTO.password());
                user.setPassword(bcryptPassword);
                user.setPhotoUrl(null);
                this.emailVerificationService.prepareNewUser(user);

                User newUser = this.userRepository.save(user);
                this.budgetService.createBudgetByUser(newUser);
                verificationToken[0] = this.emailVerificationService.issueToken(newUser);

                return new UserResponseDTO(newUser);
            }));
            this.emailVerificationService.sendVerificationEmail(email, verificationToken[0]);
            return created;
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("CPF or email already used");
        }
    }

    @Transactional(readOnly = true)
    public UserResponseDTO getUserById(UUID id, User authenticatedUser) {
        this.authService.validateUser(id, authenticatedUser);
        User user = this.userRepository.findById(id)
                .filter(u -> u.getDeletedAt() == null)
                .orElseThrow(() -> new NotFoundException("User not found"));
        return new UserResponseDTO(user);
    }

    @Transactional(readOnly = true)
    public Page<UserResponseDTO> findAllUsers(Pageable pageable, UserFilterDTO rawFilter) {
        UserFilterDTO filter = new UserFilterDTO(rawFilter.userId(), rawFilter.email(), rawFilter.cpf(), rawFilter.name(),
                rawFilter.minDateOfBirth(), rawFilter.maxDateOfBirth(), rawFilter.role());
        Specification<User> spec = Specification
                .where(UserSpec.notDeleted())
                .and(UserSpec.hasUserId(filter.userId()))
                .and(UserSpec.hasEmail(filter.email()))
                .and(UserSpec.hasCpf(filter.cpf()))
                .and(UserSpec.hasName(filter.name()))
                .and(UserSpec.hasMaxDateOfBirth(filter.maxDateOfBirth()))
                .and(UserSpec.hasMinDateOfBirth(filter.minDateOfBirth()))
                .and(UserSpec.hasRole(filter.role()));
        Page<User> users = this.userRepository.findAll(spec, withSafeSort(pageable));
        return users.map(UserResponseDTO::new);
    }

    private static final Set<String> SORTABLE = Set.of("name", "email", "createdAt", "dateOfBirth", "role", "id");

    /** Aceita so propriedades da whitelist (senao 400; evita ordenar por cpf/password) e garante {@code id desc} como desempate. */
    private Pageable withSafeSort(Pageable pageable) {
        if (pageable.isUnpaged()) {
            return pageable;
        }
        Sort sort = pageable.getSort();
        for (Sort.Order o : sort) {
            if (!SORTABLE.contains(o.getProperty())) {
                throw new BadRequestException("Ordenacao invalida: " + o.getProperty()
                        + ". Use name, email, createdAt, dateOfBirth, role ou id.");
            }
        }
        if (sort.getOrderFor("id") == null) {
            sort = sort.and(Sort.by(Sort.Direction.DESC, "id"));
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }

    public UserResponseDTO updateUser(UUID id, UpdateUserDTO input, User authenticatedUser) {
        UpdateUserDTO data = new UpdateUserDTO(IdentityNormalizer.normalizeEmail(input.email()), input.name(),
                input.dateOfBirth(), input.phoneNumber());
        this.authService.validateUser(id, authenticatedUser);

        // O RLS esconde linhas de outros usuarios: a unicidade do e-mail so e visivel em contexto de sistema.
        // A checagem roda antes e fora da transacao (o contexto nao pode abrir dentro dela); a constraint cobre a corrida.
        if (data.email() != null) {
            boolean takenByOther = SystemContext.run("auth:email-unique",
                    () -> this.userRepository.findByEmail(data.email()))
                    .filter(other -> !other.getId().equals(id))
                    .isPresent();
            if (takenByOther) {
                throw new ConflictException("Email already used");
            }
        }

        try {
            // find + save na mesma transacao: a entidade nunca fica destacada (sem merge de colunas desatualizadas).
            return transactionTemplate.execute(status -> {
                User user = this.userRepository.findById(id)
                        .filter(u -> u.getDeletedAt() == null)
                        .orElseThrow(() -> new NotFoundException("User not found"));

                if (data.email() != null && !data.email().equals(user.getEmail())) {
                    user.setEmail(data.email());
                }
                if (data.name() != null) {
                    user.setName(data.name());
                }
                if (data.dateOfBirth() != null) {
                    user.setDateOfBirth(data.dateOfBirth());
                }
                if (data.phoneNumber() != null) {
                    user.setPhoneNumber(data.phoneNumber());
                }

                return new UserResponseDTO(this.userRepository.save(user));
            });
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("Email already used");
        }
    }

}
