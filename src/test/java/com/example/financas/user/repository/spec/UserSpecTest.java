package com.example.financas.user.repository.spec;

import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DataJpaTest
@ActiveProfiles("test")
class UserSpecTest {

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        saveUser("Ana Silva", "ana.silva@empresa.com", "11111111111");
        saveUser("Mariana Souza", "mariana@outro.com", "22222222222");
        saveUser("Bruno Lima", "bruno@empresa.com", "33333333333");
        saveUser("100% Real", "real_user@x.com", "44444444444");
        saveUser("Barra \\ Invertida", "realxuser@x.com", "55555555555");
    }

    private void saveUser(String name, String email, String cpf) {
        User user = new User();
        user.setCpf(cpf);
        user.setEmail(email);
        user.setName(name);
        user.setPassword("secret");
        user.setDateOfBirth(LocalDate.of(1990, 1, 1));
        user.setPhoneNumber("11999999999");
        userRepository.saveAndFlush(user);
    }

    private List<String> names(Specification<User> spec) {
        return userRepository.findAll(spec, Sort.by("name")).stream().map(User::getName).toList();
    }

    @Test
    void hasName_substringWithDifferentCase_returnsMatches() {
        assertEquals(List.of("Ana Silva", "Mariana Souza"), names(UserSpec.hasName("  ANA ")));
    }

    @Test
    void hasEmail_substringWithDifferentCase_returnsMatches() {
        assertEquals(List.of("Ana Silva", "Bruno Lima"), names(UserSpec.hasEmail("  @EMPRESA ")));
    }

    @Test
    void hasName_likeWildcards_areLiteral() {
        assertEquals(List.of("100% Real"), names(UserSpec.hasName("%")));
        assertEquals(List.of(), names(UserSpec.hasName("_")));
        assertEquals(List.of("Barra \\ Invertida"), names(UserSpec.hasName("\\")));
    }

    @Test
    void hasEmail_likeWildcards_areLiteral() {
        assertEquals(List.of("100% Real"), names(UserSpec.hasEmail("l_u")));
        assertEquals(List.of(), names(UserSpec.hasEmail("%")));
    }

    @Test
    void hasNameAndHasEmail_combined_appliesAnd() {
        Specification<User> spec = Specification.where(UserSpec.hasName("ana")).and(UserSpec.hasEmail("empresa"));

        assertEquals(List.of("Ana Silva"), names(spec));
    }

    @Test
    void hasEmail_paginated_returnsPageAndTotal() {
        Page<User> page = userRepository.findAll(UserSpec.hasEmail("empresa"),
                PageRequest.of(1, 1, Sort.by("name")));

        assertEquals(2, page.getTotalElements());
        assertEquals(2, page.getTotalPages());
        assertEquals(List.of("Bruno Lima"), page.getContent().stream().map(User::getName).toList());
    }
}
