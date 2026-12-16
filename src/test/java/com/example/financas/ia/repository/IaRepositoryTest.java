package com.example.financas.ia.repository;

import com.example.financas.ia.domain.Ia;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@ActiveProfiles("test")
class IaRepositoryTest {

    @Autowired
    private IaRepository iaRepository;

    @Autowired
    private UserRepository userRepository;

    private User saveUser() {
        User user = new User();
        user.setCpf("12345678901");
        user.setEmail("ia@test.com");
        user.setName("Ia User");
        user.setPassword("secret");
        user.setDateOfBirth(LocalDate.of(1990, 1, 1));
        user.setPhoneNumber("11999999999");
        return userRepository.saveAndFlush(user);
    }

    private Ia saveIa(User user) {
        Ia ia = new Ia();
        ia.setInsight("Gaste menos");
        ia.setUser(user);
        return iaRepository.saveAndFlush(ia);
    }

    @Test
    void save_iaWithUser_isFoundById() {
        User user = saveUser();
        Ia saved = saveIa(user);

        Ia found = iaRepository.findById(saved.getId()).orElseThrow();

        assertEquals(user.getId(), found.getUser().getId());
        assertEquals("Gaste menos", found.getInsight());
    }

    @Test
    void save_iaPopulatesCreatedAtAndUpdatedAt() {
        Ia saved = saveIa(saveUser());

        Instant createdAt = saved.getCreatedAt();
        Instant updatedAt = saved.getUpdatedAt();
        assertNotNull(createdAt);
        assertNotNull(updatedAt);
    }
}
