package com.example.financas.config.security;

import com.example.financas.auth.service.AuthService;
import com.example.financas.auth.controller.AuthController;
import com.example.financas.config.jwt.AccessTokenJwt;
import com.example.financas.config.jwt.PreAuthTokenJwt;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.user.controller.UserController;
import com.example.financas.user.service.SavePhotoService;
import com.example.financas.user.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** O resolver de Pageable real limita size ao maximo configurado em application.properties. */
@WebMvcTest(controllers = {UserController.class, AuthController.class}, properties = {
        "api.security.token.secret=test-access-secret-with-more-than-32-characters-01",
        "api.security.refresh-token.secret=test-refresh-secret-with-more-than-32-characters-02",
        "api.security.preauth.token=test-preauth-secret-with-more-than-32-characters-03",
        "spring.data.web.pageable.max-page-size=100"
})
@Import({SecurityConfig.class, CorsConfig.class, SecurityFilter.class, PreAuthTokenFilter.class,
        RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class, com.example.financas.auth.security.ClientIpResolver.class,
        AccessTokenJwt.class, PreAuthTokenJwt.class, RestExceptionHandle.class, com.example.financas.config.ClockConfig.class})
class PageSizeLimitTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AccessTokenJwt accessTokenJwt;

    @MockitoBean(name = "jpaMappingContext")
    private org.springframework.data.jpa.mapping.JpaMetamodelMappingContext jpaMappingContext;
    @MockitoBean
    private UserDetailsService userDetailsService;
    @MockitoBean
    private UserService userService;
    @MockitoBean
    private com.example.financas.user.service.UserStatusService userStatusService;
    @MockitoBean
    private SavePhotoService savePhotoService;
    @MockitoBean
    private com.example.financas.user.service.AccountDeletionService accountDeletionService;
    @MockitoBean
    private AuthService authService;
    @MockitoBean
    private com.example.financas.auth.security.AuthAttemptService authAttemptService;
    @MockitoBean
    private com.example.financas.auth.service.TwoFactorCodeService twoFactorCodeService;
    @MockitoBean
    private com.example.financas.auth.service.AccountSecurityService accountSecurityService;
    @MockitoBean
    private com.example.financas.auth.service.EmailVerificationService emailVerificationService;

    @Test
    void getUsers_sizeAcimaDoMaximo_limitaA100() throws Exception {
        User admin = new User();
        admin.setId(UUID.nameUUIDFromBytes("a@x.com".getBytes()));
        admin.setEmail("a@x.com");
        admin.setRole(RoleUser.ADMIN);
        when(userDetailsService.loadUserByUsername("a@x.com")).thenReturn(admin);
        when(userService.findAllUsers(any(), any())).thenReturn(Page.empty());
        String token = accessTokenJwt.generateToken("a@x.com", java.util.UUID.nameUUIDFromBytes("a@x.com".getBytes()), RoleUser.ADMIN);

        mockMvc.perform(get("/users").param("size", "1000").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(userService).findAllUsers(captor.capture(), any());
        assertThat(captor.getValue().getPageSize()).isEqualTo(100);
    }
}
