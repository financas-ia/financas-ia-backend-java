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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.mockito.ArgumentCaptor;
import com.example.financas.shared.exception.dto.BadRequestException;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthService authService;

    @Mock
    private BudgetService budgetService;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private com.example.financas.auth.service.EmailVerificationService emailVerificationService;

    @InjectMocks
    private UserService userService;

    private UUID userId;
    private User user;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        user = new User();
        user.setId(userId);
        user.setEmail("test@example.com");
        user.setCpf("529.982.247-25");
        user.setName("Test User");
        user.setDateOfBirth(LocalDate.of(1990, 1, 1));
        user.setPhoneNumber("123456789");
    }

    @Test
    void createUser_Success() {
        // Arrange
        CreateUserDTO createUserDTO = new CreateUserDTO(
                "test@example.com",
                "529.982.247-25",
                "Test User",
                "password123",
                LocalDate.of(1990, 1, 1),
                "123456789"
        );

        when(userRepository.existsByCpf(createUserDTO.cpf())).thenReturn(false);
        when(userRepository.existsByEmail(createUserDTO.email())).thenReturn(false);
        when(passwordEncoder.encode(createUserDTO.password())).thenReturn("encodedPassword");
        when(userRepository.save(any(User.class))).thenReturn(user);

        // Act
        UserResponseDTO response = userService.createUser(createUserDTO);

        // Assert
        assertNotNull(response);
        assertEquals(createUserDTO.email(), response.email());
        assertEquals("***.982.247-**", response.CPF());
        verify(userRepository, times(1)).save(any(User.class));
    }

    @Test
    void createUser_EmailDuplicated() {
        // Arrange
        CreateUserDTO createUserDTO = new CreateUserDTO(
                "test@example.com",
                "529.982.247-25",
                "Test User",
                "password123",
                LocalDate.of(1990, 1, 1),
                "123456789"
        );

        when(userRepository.existsByEmail(createUserDTO.email())).thenReturn(true);

        // Act & Assert
        ConflictException exception = assertThrows(ConflictException.class, () -> userService.createUser(createUserDTO));
        assertEquals("Email already used", exception.getMessage());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void createUser_CpfDuplicated() {
        // Arrange
        CreateUserDTO createUserDTO = new CreateUserDTO(
                "test@example.com",
                "529.982.247-25",
                "Test User",
                "password123",
                LocalDate.of(1990, 1, 1),
                "123456789"
        );

        when(userRepository.existsByCpf(createUserDTO.cpf())).thenReturn(true);

        // Act & Assert
        ConflictException exception = assertThrows(ConflictException.class, () -> userService.createUser(createUserDTO));
        assertEquals("CPF already used", exception.getMessage());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void getUserById_WhenUserExists_ShouldReturnUserResponseDTO() {
        // Arrange
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        // Act
        UserResponseDTO response = userService.getUserById(userId, user);

        // Assert
        assertNotNull(response);
        assertEquals(user.getEmail(), response.email());
        verify(userRepository, times(1)).findById(userId);
    }

    @Test
    void getUserById_WhenUserDoesNotExist_ShouldThrowNotFoundException() {
        // Arrange
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        // Act & Assert
        NotFoundException exception = assertThrows(NotFoundException.class, () -> userService.getUserById(userId, user));
        assertEquals("User not found", exception.getMessage());
        verify(userRepository, times(1)).findById(userId);
    }

    @Test
    void findAllUsers_ShouldReturnPageOfUserResponseDTO() {
        // Arrange
        PageRequest pageable = PageRequest.of(0, 10);
        UserFilterDTO filterDTO = new UserFilterDTO(null, null, null, null, null, null, null);
        Page<User> userPage = new PageImpl<>(List.of(user));

        when(userRepository.findAll(any(Specification.class), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(userPage);

        // Act
        Page<UserResponseDTO> response = userService.findAllUsers(pageable, filterDTO);

        // Assert
        assertNotNull(response);
        assertEquals(1, response.getTotalElements());

        // Verifica se o repository foi chamado com qualquer Specification e o pageable exato
        verify(userRepository, times(1)).findAll(any(Specification.class), any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void findAllUsers_invalidSort_throwsBadRequest() {
        PageRequest pageable = PageRequest.of(0, 10, org.springframework.data.domain.Sort.by("cpf"));
        UserFilterDTO filter = new UserFilterDTO(null, null, null, null, null, null, null);

        assertThrows(BadRequestException.class, () -> userService.findAllUsers(pageable, filter));
        verify(userRepository, never()).findAll(any(Specification.class), any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void findAllUsers_validSort_addsIdTieBreaker() {
        PageRequest pageable = PageRequest.of(0, 10, org.springframework.data.domain.Sort.by("name"));
        UserFilterDTO filter = new UserFilterDTO(null, null, null, "ana", null, null, null);
        when(userRepository.findAll(any(Specification.class), any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(user)));

        userService.findAllUsers(pageable, filter);

        ArgumentCaptor<org.springframework.data.domain.Pageable> captor =
                ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);
        verify(userRepository).findAll(any(Specification.class), captor.capture());
        assertNotNull(captor.getValue().getSort().getOrderFor("name"));
        assertNotNull(captor.getValue().getSort().getOrderFor("id"));
    }

    @Test
    void updateUser_WhenUserExists_ShouldUpdateAndReturnUserResponseDTO() {
        // Arrange
        UpdateUserDTO updateData = new UpdateUserDTO("new@example.com", "New Name", null, null);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.findByEmail(updateData.email())).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenReturn(user);

        // Act
        UserResponseDTO response = userService.updateUser(userId, updateData, user);

        // Assert
        assertNotNull(response);
        assertEquals(updateData.email(), user.getEmail());
        assertEquals(updateData.name(), user.getName());
        verify(userRepository, times(1)).findById(userId);
        verify(userRepository, times(1)).save(user);
    }

    @Test
    void updateUser_WhenUserDoesNotExist_ShouldThrowNotFoundException() {
        // Arrange
        UpdateUserDTO updateData = new UpdateUserDTO("new@example.com", "New Name", null, null);
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        // Act & Assert
        NotFoundException exception = assertThrows(NotFoundException.class, () -> userService.updateUser(userId, updateData, user));
        assertEquals("User not found", exception.getMessage());
        verify(userRepository, times(1)).findById(userId);
    }

    @Test
    void updateUser_WhenEmailAlreadyExists_ShouldThrowConflictException() {
        // Arrange
        UpdateUserDTO updateData = new UpdateUserDTO("existing@example.com", null, null, null);
        User other = new User();
        other.setId(UUID.randomUUID());
        when(userRepository.findByEmail(updateData.email())).thenReturn(Optional.of(other));

        // Act & Assert
        ConflictException exception = assertThrows(ConflictException.class, () -> userService.updateUser(userId, updateData, user));
        assertEquals("Email already used", exception.getMessage());
        verify(userRepository, never()).findById(any());
        verify(userRepository, never()).save(any());
    }

    @Test
    void updateUser_WhenEmailIsOwn_ShouldNotConflict() {
        UpdateUserDTO updateData = new UpdateUserDTO(user.getEmail(), null, null, null);
        when(userRepository.findByEmail(user.getEmail())).thenReturn(Optional.of(user));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenReturn(user);

        assertNotNull(userService.updateUser(userId, updateData, user));
    }

    @Test
    void updateUser_WhenConstraintRejectsEmail_ShouldThrowConflictException() {
        UpdateUserDTO updateData = new UpdateUserDTO("race@example.com", null, null, null);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(userRepository.findByEmail(updateData.email())).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class)))
                .thenThrow(new org.springframework.dao.DataIntegrityViolationException("uk_users_email"));

        assertThrows(ConflictException.class, () -> userService.updateUser(userId, updateData, user));
    }

    @Test
    void createUser_rawInput_savesCanonicalEmailAndCpf() {
        CreateUserDTO dto = new CreateUserDTO(" ANA@X.com ", "529.982.247-25", "Ana", "password123",
                LocalDate.of(1990, 1, 1), "123456789");
        when(userRepository.existsByCpf("52998224725")).thenReturn(false);
        when(userRepository.existsByEmail("ana@x.com")).thenReturn(false);
        when(passwordEncoder.encode("password123")).thenReturn("enc");
        when(userRepository.save(any(User.class))).thenAnswer(i -> i.getArgument(0));

        userService.createUser(dto);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertEquals("ana@x.com", captor.getValue().getEmail());
        assertEquals("52998224725", captor.getValue().getCpf());
    }

    @Test
    void createUser_invalidCheckDigit_throwsBadRequest() {
        CreateUserDTO dto = new CreateUserDTO("a@x.com", "529.982.247-26", "Ana", "password123",
                LocalDate.of(1990, 1, 1), "123456789");
        assertThrows(BadRequestException.class, () -> userService.createUser(dto));
        verify(userRepository, never()).save(any());
    }

    @Test
    void updateUser_emailWithCaseAndSpaces_checksCanonicalEmailAndConflicts() {
        User other = new User();
        other.setId(UUID.randomUUID());
        when(userRepository.findByEmail("novo@x.com")).thenReturn(Optional.of(other));

        assertThrows(ConflictException.class,
                () -> userService.updateUser(userId, new UpdateUserDTO("  Novo@X.com", null, null, null), user));
    }

    @Test
    void findAllUsers_rawFilter_isNormalized() {
        UserFilterDTO filter = new UserFilterDTO(null, "ANA@X.com", "529.982.247-25", null, null, null, null);
        assertEquals("ana@x.com", filter.email());
        assertEquals("52998224725", filter.cpf());
    }

    @Test
    void getUserById_deletedUser_throwsNotFound() {
        user.setDeletedAt(java.time.Instant.parse("2026-01-01T00:00:00Z"));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        assertThrows(NotFoundException.class, () -> userService.getUserById(userId, user));
    }
}
