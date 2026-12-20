package com.example.financas.category.controller;

import com.example.financas.category.domain.dto.CategoryResponseDTO;
import com.example.financas.category.domain.entity.CategoryKind;
import com.example.financas.category.service.CategoryService;
import com.example.financas.shared.exception.ConflictException;
import com.example.financas.shared.exception.ForbiddenException;
import com.example.financas.shared.exception.NotFoundException;
import com.example.financas.shared.exception.RestExceptionHandle;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.core.MethodParameter;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CategoryControllerTest {

    @Mock
    private CategoryService service;
    @InjectMocks
    private CategoryController controller;

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        MockitoAnnotations.openMocks(this);
        User user = new User();
        user.setId(UUID.randomUUID());
        HandlerMethodArgumentResolver userResolver = new HandlerMethodArgumentResolver() {
            @Override
            public boolean supportsParameter(MethodParameter p) {
                return User.class.equals(p.getParameterType());
            }

            @Override
            public Object resolveArgument(MethodParameter p, ModelAndViewContainer m, NativeWebRequest r, WebDataBinderFactory b) {
                return user;
            }
        };
        mockMvc = MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new RestExceptionHandle())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver(), userResolver).build();
    }

    private CategoryResponseDTO dto() {
        return new CategoryResponseDTO(UUID.randomUUID(), "Pets", null, CategoryKind.EXPENSE, true, false);
    }

    @Test
    void findAll_ok_retorna200() throws Exception {
        when(service.findAll(any(), any(), any())).thenReturn(new PageImpl<>(List.of(dto()), org.springframework.data.domain.PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/categories").param("kind", "EXPENSE")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("Pets"));
    }

    @Test
    void create_valido_retorna201() throws Exception {
        when(service.create(any(), any())).thenReturn(dto());

        mockMvc.perform(post("/categories").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Pets\",\"kind\":\"EXPENSE\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void create_nomeVazioLongoOuSemTipo_retorna400() throws Exception {
        mockMvc.perform(post("/categories").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"\",\"kind\":\"EXPENSE\"}")).andExpect(status().isBadRequest());
        mockMvc.perform(post("/categories").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + "a".repeat(101) + "\",\"kind\":\"EXPENSE\"}")).andExpect(status().isBadRequest());
        mockMvc.perform(post("/categories").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"X\"}")).andExpect(status().isBadRequest());
    }

    @Test
    void create_nomeRepetido_retorna409() throws Exception {
        when(service.create(any(), any())).thenThrow(new ConflictException("dup"));

        mockMvc.perform(post("/categories").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Pets\",\"kind\":\"EXPENSE\"}")).andExpect(status().isConflict());
    }

    @Test
    void update_padrao_retorna403() throws Exception {
        when(service.update(any(), any(), any())).thenThrow(new ForbiddenException("padrao"));

        mockMvc.perform(patch("/categories/" + UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"X\"}")).andExpect(status().isForbidden());
    }

    @Test
    void delete_deOutroUsuario_retorna404() throws Exception {
        when(service.delete(any(), any())).thenThrow(new NotFoundException("nf"));

        mockMvc.perform(delete("/categories/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void delete_ok_retorna200ComEstadoFinal() throws Exception {
        when(service.delete(any(), any())).thenReturn(new CategoryResponseDTO(UUID.randomUUID(), "Pets", null,
                CategoryKind.EXPENSE, false, false));

        mockMvc.perform(delete("/categories/" + UUID.randomUUID())).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));
    }
}
