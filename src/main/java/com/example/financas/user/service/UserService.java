package com.example.financas.user.service;

import com.example.financas.auth.service.AuthService;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.pluggy.service.BudgetService;
import com.example.financas.user.domain.dto.CreateUserDTO;
import com.example.financas.user.domain.dto.UpdateUserDTO;
import com.example.financas.user.domain.dto.UserFilterDTO;
import com.example.financas.user.domain.dto.UserResponseDTO;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import com.example.financas.user.repository.spec.UserSpec;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthService authService;
    private final BudgetService budgetService;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder, AuthService authService, BudgetService budgetService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authService = authService;
        this.budgetService = budgetService;
    }

    @Transactional
    public UserResponseDTO createUser(CreateUserDTO createUserDTO) {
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

        User newUser = this.userRepository.save(user);
        this.budgetService.createBudgetByUser(newUser);

        return new UserResponseDTO(newUser);
    }

    @Transactional(readOnly = true)
    public UserResponseDTO getUserById(UUID id, User authenticatedUser) {
        this.authService.validateUser(id, authenticatedUser);
        User user = this.userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("User not found"));
        return new UserResponseDTO(user);
    }

    @Transactional(readOnly = true)
    public Page<UserResponseDTO> findAllUsers(Pageable pageable, UserFilterDTO filter) {
        Specification<User> spec = Specification
                .where(UserSpec.hasUserId(filter.userId()))
                .and(UserSpec.hasEmail(filter.email()))
                .and(UserSpec.hasCpf(filter.cpf()))
                .and(UserSpec.hasMaxDateOfBirth(filter.maxDateOfBirth()))
                .and(UserSpec.hasMinDateOfBirth(filter.minDateOfBirth()))
                .and(UserSpec.hasRole(filter.role()));
        Page<User> users = this.userRepository.findAll(spec, pageable);
        return users.map(UserResponseDTO::new);
    }

    @Transactional
    public UserResponseDTO updateUser(UUID id, UpdateUserDTO data, User authenticatedUser) {
        this.authService.validateUser(id, authenticatedUser);
        User user = this.userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("User not found"));

        if (data.email() != null && !data.email().equals(user.getEmail())) {
            if (this.userRepository.existsByEmail(data.email())) {
                throw new ConflictException("Email already used");
            }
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

        User updatedUser = this.userRepository.save(user);
        return new UserResponseDTO(updatedUser);
    }

    @Transactional
    public void deleteUser(UUID id, User user) {
        this.authService.validateUser(id, user);
        if (!this.userRepository.existsById(id)) {
            throw new NotFoundException("User not found");
        }

        this.userRepository.deleteById(id);
    }


}
