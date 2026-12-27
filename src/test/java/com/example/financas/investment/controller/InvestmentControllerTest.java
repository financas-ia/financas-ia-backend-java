package com.example.financas.investment.controller;

import com.example.financas.investment.domain.dto.InvestmentSummaryDTO;
import com.example.financas.investment.service.InvestmentService;
import com.example.financas.user.domain.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class InvestmentControllerTest {

    private final InvestmentService service = mock(InvestmentService.class);
    private final InvestmentController controller = new InvestmentController(service);

    @Test
    void routes_authenticatedUser_useOnlyOwnId() {
        User user = new User();
        user.setId(UUID.randomUUID());
        var summary = new InvestmentSummaryDTO(new BigDecimal("0.00"), null, List.of());
        var pageable = PageRequest.of(0, 20);
        when(service.summary(user.getId())).thenReturn(summary);
        when(service.list(user.getId(), pageable)).thenReturn(Page.empty());

        assertThat(controller.summary(user).getBody()).isSameAs(summary);
        assertThat(controller.list(pageable, user).getBody()).isEmpty();
    }
}
