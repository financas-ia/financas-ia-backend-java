package com.example.financas.config.security;

import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.domain.enums.RoleUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Exercita o AuthenticationManager/DaoAuthenticationProvider reais (hideUserNotFoundExceptions)
 * atras da cadeia de seguranca real: e-mail inexistente e senha errada devem ser indistinguiveis.
 */
@WebMvcTest(controllers = LoginRealProviderWebTest.AuthProbeController.class, properties = {
        "api.security.token.secret=test-access-secret-with-more-than-32-characters-01",
        "api.security.refresh-token.secret=test-refresh-secret-with-more-than-32-characters-02",
        "api.security.preauth.token=test-preauth-secret-with-more-than-32-characters-03"
})
@Import({SecurityConfig.class, SecurityFilter.class, PreAuthTokenFilter.class,
        RestAuthenticationEntryPoint.class, RestAccessDeniedHandler.class,
        com.example.financas.config.jwt.AccessTokenJwt.class, com.example.financas.config.jwt.PreAuthTokenJwt.class,
        RestExceptionHandle.class, com.example.financas.config.ClockConfig.class,
        LoginRealProviderWebTest.AuthProbeController.class})
class LoginRealProviderWebTest {

    // Controller de teste: replica o que AuthService.login faz com o AuthenticationManager.
    @RestController
    static class AuthProbeController {
        private final AuthenticationManager authenticationManager;

        AuthProbeController(AuthenticationManager authenticationManager) {
            this.authenticationManager = authenticationManager;
        }

        @PostMapping("/auth/login")
        void login(@RequestParam String email, @RequestParam String password) {
            authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(email, password));
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean(name = "jpaMappingContext")
    private org.springframework.data.jpa.mapping.JpaMetamodelMappingContext jpaMappingContext;
    @MockitoBean
    private UserDetailsService userDetailsService;

    @Test
    void login_unknownEmailAndWrongPassword_returnSameStatusAndBody() throws Exception {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setEmail("a@x.com");
        user.setRole(RoleUser.USER);
        user.setPassword(new BCryptPasswordEncoder().encode("right-password"));
        when(userDetailsService.loadUserByUsername("a@x.com")).thenReturn(user);
        when(userDetailsService.loadUserByUsername("none@x.com"))
                .thenThrow(new UsernameNotFoundException("Not found user"));

        var unknown = mockMvc.perform(post("/auth/login").param("email", "none@x.com").param("password", "right-password"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse();
        var wrong = mockMvc.perform(post("/auth/login").param("email", "a@x.com").param("password", "wrong-password"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse();

        assertEquals(unknown.getStatus(), wrong.getStatus());
        assertEquals(unknown.getContentAsString(), wrong.getContentAsString());
    }
}
