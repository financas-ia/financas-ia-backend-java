package com.example.financas.user.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.user.domain.dto.CreateUserDTO;
import com.example.financas.user.domain.dto.UpdateUserDTO;
import com.example.financas.user.domain.dto.UserFilterDTO;
import com.example.financas.user.domain.dto.UserResponseDTO;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.service.AccountDeletionService;
import com.example.financas.user.service.SavePhotoService;
import com.example.financas.user.service.UserService;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public class UserControllerTest {

    @Mock
    private UserService userService;

    @Mock
    private SavePhotoService savePhotoService;

    @Mock
    private AccountDeletionService accountDeletionService;

    @Mock
    private com.example.financas.user.service.UserStatusService userStatusService;

    @Mock
    private com.example.financas.auth.security.AuthAttemptService authAttemptService;

    @org.mockito.Spy
    private com.example.financas.auth.security.ClientIpResolver clientIpResolver =
            new com.example.financas.auth.security.ClientIpResolver("");

    @InjectMocks
    private UserController userController;

    private MockMvc mockMvc;

    private ObjectMapper objectMapper;

    @BeforeEach
    public void setup() {
        MockitoAnnotations.openMocks(this);

        mockMvc = MockMvcBuilders.standaloneSetup(userController)
                .setControllerAdvice(new com.example.financas.shared.exception.RestExceptionHandle())
                .setCustomArgumentResolvers(new org.springframework.data.web.PageableHandlerMethodArgumentResolver(),
                        new org.springframework.web.method.support.HandlerMethodArgumentResolver() {
                            public boolean supportsParameter(org.springframework.core.MethodParameter p) {
                                return p.hasParameterAnnotation(org.springframework.security.core.annotation.AuthenticationPrincipal.class);
                            }

                            public Object resolveArgument(org.springframework.core.MethodParameter p,
                                    org.springframework.web.method.support.ModelAndViewContainer m,
                                    org.springframework.web.context.request.NativeWebRequest r,
                                    org.springframework.web.bind.support.WebDataBinderFactory b) {
                                var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
                                return auth == null ? new User() : auth.getPrincipal();
                            }
                        })
                .build();

        objectMapper = new ObjectMapper();
    }

    @Test
    public void createUser_withValidData_shouldReturnCreated() throws Exception {
        CreateUserDTO createUserDTO = new CreateUserDTO(
                "test@example.com",
                "147.421.570-01",
                "Test User",
                "password123",
                LocalDate.of(1990, 1, 1),
                "11999999999"
        );

        UserResponseDTO userResponseDTO = new UserResponseDTO(
                UUID.randomUUID(),
                createUserDTO.email(),
                createUserDTO.name(),
                "USER",
                createUserDTO.cpf(),
                createUserDTO.phoneNumber(),
                createUserDTO.dateOfBirth(),
                "ACTIVE"
        );

        when(userService.createUser(any(CreateUserDTO.class))).thenReturn(userResponseDTO);

        mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createUserDTO)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(createUserDTO.email()))
                .andExpect(jsonPath("$.CPF").value(createUserDTO.cpf()));
    }

    @Test
    public void createUser_withInvalidData_shouldReturnBadRequest() throws Exception {
        CreateUserDTO invalidDTO = new CreateUserDTO(
                "invalid-email",
                "",
                "Test User",
                "short",
                null,
                ""
        );

        mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidDTO)))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void createUser_whenConflictOccurs_shouldReturnConflict() throws Exception {
        CreateUserDTO createUserDTO = new CreateUserDTO(
                "test@example.com",
                "147.421.570-01",
                "Test User",
                "password123",
                LocalDate.of(1990, 1, 1),
                "11999999999"
        );

        when(userService.createUser(any(CreateUserDTO.class)))
                .thenThrow(new ConflictException("CPF already used"));

        mockMvc.perform(post("/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createUserDTO)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("CPF already used"));
    }

    @Test
    public void getUserById_withValidId_shouldReturnUser() throws Exception {
        UUID userId = UUID.randomUUID();
        UserResponseDTO userResponseDTO = new UserResponseDTO(
                userId,
                "test@example.com",
                "Test User",
                "USER",
                "147.421.570-01",
                "123456789",
                LocalDate.of(1990, 1, 1),
                "ACTIVE"
        );

        when(userService.getUserById(eq(userId), any(User.class))).thenReturn(userResponseDTO);

        mockMvc.perform(get("/users/{id}", userId)
                        .principal(() -> userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(userResponseDTO.email()))
                .andExpect(jsonPath("$.CPF").value(userResponseDTO.CPF()));
    }

    @Test
    public void getUserById_withInvalidId_shouldReturnNotFound() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);

        when(userService.getUserById(eq(userId), any(User.class))).thenThrow(new NotFoundException("User not found"));

        mockMvc.perform(get("/users/{id}", userId)
                        .principal(() -> userId.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));
    }

    @Test
    public void findAllUsers_shouldReturnPageOfUsers() throws Exception {
        UserResponseDTO userResponseDTO = new UserResponseDTO(
                UUID.randomUUID(),
                "test@example.com",
                "Test User",
                "USER",
                "147.421.570-01",
                "123456789",
                LocalDate.of(1990, 1, 1),
                "ACTIVE"
        );

        PageRequest pageRequest = PageRequest.of(0, 10);
        Page<UserResponseDTO> userPage = new PageImpl<>(List.of(userResponseDTO), pageRequest, 1);

        when(userService.findAllUsers(any(PageRequest.class), any(UserFilterDTO.class)))
                .thenReturn(userPage);

        mockMvc.perform(get("/users")
                        .param("page", "0")
                        .param("size", "10")
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].email").value(userResponseDTO.email()));
    }

    @Test
    public void updateUser_withValidData_shouldReturnUpdatedUser() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);

        UpdateUserDTO updateUserDTO = new UpdateUserDTO("new@example.com", "New Name", null, null);
        UserResponseDTO updatedUser = new UserResponseDTO(
                userId,
                updateUserDTO.email(),
                updateUserDTO.name(),
                "USER",
                "147.421.570-01",
                "123456789",
                LocalDate.of(1990, 1, 1),
                "ACTIVE"
        );

        when(userService.updateUser(eq(userId), any(UpdateUserDTO.class), any(User.class))).thenReturn(updatedUser);

        mockMvc.perform(patch("/users/{id}", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateUserDTO))
                        .principal(() -> userId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(updatedUser.email()))
                .andExpect(jsonPath("$.name").value(updatedUser.name()));
    }

    @Test
    public void updateUser_withInvalidEmail_shouldReturnBadRequest() throws Exception {
        mockMvc.perform(patch("/users/{id}", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"x\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void updateUser_withBlankName_shouldReturnBadRequest() throws Exception {
        mockMvc.perform(patch("/users/{id}", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void updateUser_withInvalidPhone_shouldReturnBadRequest() throws Exception {
        mockMvc.perform(patch("/users/{id}", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phoneNumber\":\"abc\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void deleteUser_withValidId_shouldReturnNoContent() throws Exception {
        UUID userId = UUID.randomUUID();

        mockMvc.perform(delete("/users/{id}", userId))
                .andExpect(status().isNoContent());

        verify(accountDeletionService).requestDeletion(eq(userId), any(), isNull());
    }

    @Test
    public void deleteUser_withPassword_passesPasswordToService() throws Exception {
        UUID userId = UUID.randomUUID();

        mockMvc.perform(delete("/users/{id}", userId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Senha1234\"}"))
                .andExpect(status().isNoContent());

        verify(accountDeletionService).requestDeletion(eq(userId), any(), eq("Senha1234"));
    }

    @Test
    public void deleteUser_whenNotFound_shouldReturnNotFound() throws Exception {
        UUID userId = UUID.randomUUID();
        doThrow(new NotFoundException("User not found")).when(accountDeletionService).requestDeletion(eq(userId), any(), any());

        mockMvc.perform(delete("/users/{id}", userId)).andExpect(status().isNotFound());
    }

    @Test
    public void deleteUser_whenForbidden_shouldReturnForbidden() throws Exception {
        UUID userId = UUID.randomUUID();
        doThrow(new com.example.financas.shared.exception.ForbiddenException("Acess denied"))
                .when(accountDeletionService).requestDeletion(eq(userId), any(), any());

        mockMvc.perform(delete("/users/{id}", userId)).andExpect(status().isForbidden());
    }

    @Test
    public void deleteMe_shouldUsePrincipalIdAndPassword() throws Exception {
        User principal = new User();
        principal.setId(UUID.randomUUID());
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(principal, null));
        try {
            mockMvc.perform(delete("/users/me").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Senha1234\"}"))
                .andExpect(status().isNoContent());
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }

        verify(accountDeletionService).requestDeletion(eq(principal.getId()), eq(principal), eq("Senha1234"));
    }

    private static final byte[] PNG_BYTES = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder patchPhoto(UUID id) {
        org.springframework.mock.web.MockMultipartFile file = new org.springframework.mock.web.MockMultipartFile(
                "photo", "avatar.png", MediaType.IMAGE_PNG_VALUE, PNG_BYTES);
        return multipart("/users/" + id + "/photo")
                .file(file)
                .with(request -> { request.setMethod("PATCH"); return request; });
    }

    @Test
    public void uploadPhoto_withValidUserAndFile_shouldReturnOk() throws Exception {
        UUID userId = UUID.randomUUID();
        when(savePhotoService.updateUserPhoto(eq(userId), any(org.springframework.web.multipart.MultipartFile.class), any()))
                .thenReturn("http://localhost:9000/financas-archives/x.png");

        mockMvc.perform(patchPhoto(userId)).andExpect(status().isOk());
    }

    @Test
    public void uploadPhoto_whenForbidden_shouldReturnForbidden() throws Exception {
        UUID userId = UUID.randomUUID();
        when(savePhotoService.updateUserPhoto(eq(userId), any(org.springframework.web.multipart.MultipartFile.class), any()))
                .thenThrow(new com.example.financas.shared.exception.ForbiddenException("Acess denied"));

        mockMvc.perform(patchPhoto(userId)).andExpect(status().isForbidden());
    }

    @Test
    public void uploadPhoto_whenInvalidFile_shouldReturnBadRequest() throws Exception {
        UUID userId = UUID.randomUUID();
        when(savePhotoService.updateUserPhoto(eq(userId), any(org.springframework.web.multipart.MultipartFile.class), any()))
                .thenThrow(new com.example.financas.shared.exception.dto.BadRequestException("Unsupported file type"));

        mockMvc.perform(patchPhoto(userId)).andExpect(status().isBadRequest());
    }

    @Test
    public void uploadPhoto_whenUserNotFound_shouldReturnNotFound() throws Exception {
        UUID userId = UUID.randomUUID();
        when(savePhotoService.updateUserPhoto(eq(userId), any(org.springframework.web.multipart.MultipartFile.class), any()))
                .thenThrow(new com.example.financas.shared.exception.NotFoundException("Not found User"));

        mockMvc.perform(patchPhoto(userId)).andExpect(status().isNotFound());
    }

    @Test
    public void uploadPhoto_whenServiceThrowsException_shouldReturnInternalServerError() throws Exception {
        UUID userId = UUID.randomUUID();
        when(savePhotoService.updateUserPhoto(eq(userId), any(org.springframework.web.multipart.MultipartFile.class), any()))
                .thenThrow(new RuntimeException("MinIO connection failed"));

        mockMvc.perform(patchPhoto(userId))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Internal server error"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("MinIO connection failed"))));
    }

    @Test
    public void updateStatus_withValidStatus_shouldReturnUserWithStatus() throws Exception {
        UUID userId = UUID.randomUUID();
        when(userStatusService.updateStatus(eq(userId), eq(com.example.financas.user.domain.enums.UserStatus.BLOCKED), any()))
                .thenReturn(new UserResponseDTO(userId, "a@x.com", "A", "USER", null, "11999999999",
                        LocalDate.of(1990, 1, 1), "BLOCKED"));

        mockMvc.perform(patch("/users/{id}/status", userId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"BLOCKED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BLOCKED"));
    }

    @Test
    public void updateStatus_withInvalidOrMissingStatus_shouldReturnBadRequest() throws Exception {
        for (String body : new String[]{"{}", "{\"status\":\"XYZ\"}"}) {
            mockMvc.perform(patch("/users/{id}/status", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());
        }
    }

    @Test
    public void updateStatus_whenNotFound_shouldReturnNotFound() throws Exception {
        when(userStatusService.updateStatus(any(), any(), any())).thenThrow(new NotFoundException("User not found"));

        mockMvc.perform(patch("/users/{id}/status", UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVE\"}"))
                .andExpect(status().isNotFound());
    }
}
