package com.example.financas.docs;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Garante por reflexao que toda rota exposta esta documentada no Swagger: @Tag na classe,
 * @Operation com summary, resposta de sucesso, 400 quando ha corpo validado e 403 quando ha @PreAuthorize.
 */
class SwaggerCoverageTest {

    private static final String BASE_PACKAGE = "com.example.financas";

    private static List<Class<?>> controllers() throws ClassNotFoundException {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        List<Class<?>> classes = new ArrayList<>();
        for (BeanDefinition definition : scanner.findCandidateComponents(BASE_PACKAGE)) {
            Class<?> type = Class.forName(definition.getBeanClassName());
            // ignora controllers auxiliares declarados em testes
            if (!type.getProtectionDomain().getCodeSource().getLocation().getPath().contains("test-classes")) {
                classes.add(type);
            }
        }
        return classes;
    }

    private static Set<String> codes(Method method) {
        Set<String> codes = new TreeSet<>();
        for (ApiResponse response : method.getAnnotationsByType(ApiResponse.class)) {
            codes.add(response.responseCode());
        }
        return codes;
    }

    @Test
    void controllers_scan_findsControllers() throws ClassNotFoundException {
        assertFalse(controllers().isEmpty(), "nenhum @RestController encontrado");
    }

    @Test
    void controllers_allRoutes_areDocumented() throws ClassNotFoundException {
        List<String> problems = new ArrayList<>();

        for (Class<?> controller : controllers()) {
            String className = controller.getSimpleName();
            if (!controller.isAnnotationPresent(Tag.class)) {
                problems.add(className + ": falta @Tag na classe");
            }
            for (Method method : controller.getDeclaredMethods()) {
                if (!AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)) {
                    continue;
                }
                String id = className + "#" + method.getName();
                Operation operation = method.getAnnotation(Operation.class);
                if (operation == null || operation.summary().isBlank()) {
                    problems.add(id + ": falta @Operation com summary");
                }
                Set<String> codes = codes(method);
                if (codes.stream().noneMatch(c -> c.startsWith("2"))) {
                    problems.add(id + ": falta @ApiResponse de sucesso (2xx)");
                }
                if (hasValidatedBody(method) && !codes.contains("400")) {
                    problems.add(id + ": tem @RequestBody @Valid mas nao declara 400");
                }
                if (method.isAnnotationPresent(PreAuthorize.class) && !codes.contains("403")) {
                    problems.add(id + ": tem @PreAuthorize mas nao declara 403");
                }
            }
        }

        assertTrue(problems.isEmpty(), "Swagger incompleto:\n" + String.join("\n", problems));
    }

    private static boolean hasValidatedBody(Method method) {
        return Arrays.stream(method.getParameters())
                .anyMatch(SwaggerCoverageTest::isValidatedBody);
    }

    private static boolean isValidatedBody(Parameter p) {
        return p.isAnnotationPresent(RequestBody.class) && p.isAnnotationPresent(Valid.class);
    }
}
