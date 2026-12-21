package com.example.financas.shared.exception;

import com.example.financas.shared.exception.dto.BadRequestException;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.Set;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RestExceptionHandleTest {

    record Body(@NotBlank(message = "must not be blank") String name) {
    }

    @RestController
    static class ThrowingController {
        @GetMapping("/t/not-found")
        void notFound() { throw new NotFoundException("nope"); }
        @GetMapping("/t/conflict")
        void conflict() { throw new ConflictException("dup"); }
        @GetMapping("/t/forbidden")
        void forbidden() { throw new ForbiddenException("no"); }
        @GetMapping("/t/bad-request")
        void badRequest() { throw new BadRequestException("bad"); }
        @GetMapping("/t/external")
        void external() { throw new ExternalServiceException("upstream down"); }
        @GetMapping("/t/too-many")
        void tooMany() { throw new TooManyRequestsException("Too many attempts. Try again later", 120); }
        @GetMapping("/t/unavailable")
        void unavailable() { throw new ServiceUnavailableException("quota exceeded for key AIza-segredo"); }
        @GetMapping("/t/no-resource")
        void noResource() throws Exception { throw new org.springframework.web.servlet.resource.NoResourceFoundException(org.springframework.http.HttpMethod.GET, "/x", "x"); }
        @GetMapping("/t/no-handler")
        void noHandler() throws Exception { throw new org.springframework.web.servlet.NoHandlerFoundException("GET", "/x", new org.springframework.http.HttpHeaders()); }
        @GetMapping("/t/runtime")
        void runtime() { throw new RuntimeException("segredo interno"); }
        @GetMapping("/t/access-denied")
        void accessDenied() { throw new AccessDeniedException("detalhe interno"); }
        @GetMapping("/t/bad-credentials")
        void badCredentials() { throw new BadCredentialsException("detalhe interno"); }
        @GetMapping("/t/integrity")
        void integrity() { throw new DataIntegrityViolationException("could not execute statement; constraint [uk_users_email]"); }
        @GetMapping("/t/constraint")
        void constraint() { throw new ConstraintViolationException("x", Set.of()); }
        @GetMapping("/t/upload")
        void upload() { throw new MaxUploadSizeExceededException(10); }
        @GetMapping("/t/param")
        void param(@RequestParam String required) { }
        @PostMapping("/t/body")
        void body(@RequestBody @Valid Body body) { }
    }

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new RestExceptionHandle()).build();
    }

    @Test
    void notFound_returns404() throws Exception {
        mockMvc.perform(get("/t/not-found")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("nope"));
    }

    @Test
    void serviceUnavailable_returns503WithGenericMessage() throws Exception {
        mockMvc.perform(get("/t/unavailable")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Assistente indisponível no momento"))
                .andExpect(content().string(not(containsString("AIza"))));
    }

    @Test
    void conflict_returns409() throws Exception {
        mockMvc.perform(get("/t/conflict")).andExpect(status().isConflict());
    }

    @Test
    void forbidden_returns403() throws Exception {
        mockMvc.perform(get("/t/forbidden")).andExpect(status().isForbidden());
    }

    @Test
    void badRequest_returns400() throws Exception {
        mockMvc.perform(get("/t/bad-request")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("bad"));
    }

    @Test
    void tooManyRequests_returns429WithRetryAfterHeader() throws Exception {
        mockMvc.perform(get("/t/too-many")).andExpect(status().isTooManyRequests())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Retry-After", "120"))
                .andExpect(jsonPath("$.status").value("429 TOO_MANY_REQUESTS"))
                .andExpect(jsonPath("$.message").value("Too many attempts. Try again later"));
    }

    @Test
    void noResourceFound_returns404WithStandardBody() throws Exception {
        mockMvc.perform(get("/t/no-resource")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("404 NOT_FOUND"))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void noHandlerFound_returns404WithStandardBody() throws Exception {
        mockMvc.perform(get("/t/no-handler")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("404 NOT_FOUND"));
    }

    @Test
    void unknownRoute_returns404NotInternalError() throws Exception {
        mockMvc.perform(get("/rota/que/nao/existe")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("404 NOT_FOUND"));
    }

    @Test
    void externalService_returns502() throws Exception {
        mockMvc.perform(get("/t/external")).andExpect(status().isBadGateway());
    }

    @Test
    void unexpectedException_returns500WithGenericBody() throws Exception {
        mockMvc.perform(get("/t/runtime")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Internal server error"))
                .andExpect(content().string(not(containsString("segredo interno"))))
                .andExpect(content().string(not(containsString("at com.example"))));
    }

    @Test
    void accessDenied_returns403Json() throws Exception {
        mockMvc.perform(get("/t/access-denied")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Access denied"))
                .andExpect(content().string(not(containsString("detalhe interno"))));
    }

    @Test
    void badCredentials_returns401Json() throws Exception {
        mockMvc.perform(get("/t/bad-credentials")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required or invalid credentials"))
                .andExpect(content().string(not(containsString("detalhe interno"))));
    }

    @Test
    void dataIntegrityViolation_returns409WithoutSql() throws Exception {
        mockMvc.perform(get("/t/integrity")).andExpect(status().isConflict())
                .andExpect(content().string(not(containsString("uk_users_email"))))
                .andExpect(content().string(not(containsString("statement"))));
    }

    @Test
    void constraintViolation_returns400() throws Exception {
        mockMvc.perform(get("/t/constraint")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors").isArray());
    }

    @Test
    void invalidBody_returns400WithFieldList() throws Exception {
        mockMvc.perform(post("/t/body").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].message").value("must not be blank"));
    }

    @Test
    void malformedJson_returnsRestErrorMessageNotProblemDetail() throws Exception {
        mockMvc.perform(post("/t/body").contentType(MediaType.APPLICATION_JSON).content("{nao-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists())
                .andExpect(jsonPath("$.title").doesNotExist())
                .andExpect(content().string(not(containsString("nao-json"))));
    }

    @Test
    void missingParameter_returns400RestErrorMessage() throws Exception {
        mockMvc.perform(get("/t/param")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value("400 BAD_REQUEST"));
    }

    @Test
    void maxUploadSize_returns413() throws Exception {
        mockMvc.perform(get("/t/upload")).andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value("413 PAYLOAD_TOO_LARGE"));
    }
}
