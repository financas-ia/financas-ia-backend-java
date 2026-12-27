package com.example.financas.pluggy.service.forecast;

import com.example.financas.category.domain.entity.Category;
import com.example.financas.category.repository.CategoryRepository;
import com.example.financas.pluggy.domain.dto.MonthlyExpenseDTO;
import com.example.financas.pluggy.domain.entity.Forecast;
import com.example.financas.pluggy.repository.ForecastRepository;
import com.example.financas.pluggy.repository.TransactionsRepository;
import com.example.financas.user.domain.entity.User;
import com.example.financas.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ForecastServiceTest {

    private static final YearMonth TARGET = YearMonth.of(2026, 7);

    @Mock private ForecastRepository forecastRepository;
    @Mock private TransactionsRepository transactionsRepository;
    @Mock private UserRepository userRepository;
    @Mock private CategoryRepository categoryRepository;

    private final UUID userId = UUID.randomUUID();
    private ForecastService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(Instant.parse("2026-07-10T12:00:00Z"), ZoneOffset.UTC);
        ForecastProvider provider = new WeightedMovingAverageForecastProvider(6, new BigDecimal("0.20"));
        service = new ForecastService(provider, forecastRepository, transactionsRepository, userRepository,
                categoryRepository, clock, 6);
    }

    private List<MonthlyExpenseDTO> sixMonths(UUID category, String value) {
        return List.of("01", "02", "03", "04", "05", "06").stream()
                .map(m -> new MonthlyExpenseDTO(m + "/2026", category, new BigDecimal(value))).toList();
    }

    @Test
    void generateForUser_noTransactions_savesNothing() {
        when(transactionsRepository.findFirstDateByUserId(userId)).thenReturn(null);

        assertThat(service.generateForUser(userId, TARGET)).isEmpty();

        verify(forecastRepository, never()).saveAll(anyList());
    }

    @Test
    void generateForUser_historyWithoutExpenses_savesNothing() {
        when(transactionsRepository.findFirstDateByUserId(userId))
                .thenReturn(OffsetDateTime.parse("2026-01-05T12:00:00Z"));
        when(transactionsRepository.sumMonthlyExpensesByCategory(any(), any(), any())).thenReturn(List.of());

        assertThat(service.generateForUser(userId, TARGET)).isEmpty();

        verify(forecastRepository, never()).saveAll(anyList());
    }

    @Test
    void generateForUser_newForecast_insertsTotalAndPerCategory() {
        UUID food = UUID.randomUUID();
        Category foodRef = new Category();
        when(transactionsRepository.findFirstDateByUserId(userId))
                .thenReturn(OffsetDateTime.parse("2026-01-05T12:00:00Z"));
        when(transactionsRepository.sumMonthlyExpensesByCategory(any(), any(), any()))
                .thenReturn(sixMonths(food, "100.00"));
        when(userRepository.getReferenceById(userId)).thenReturn(new User());
        when(forecastRepository.findByUserIdAndMonthYear(userId, "07/2026")).thenReturn(List.of());
        when(categoryRepository.getReferenceById(food)).thenReturn(foodRef);
        when(forecastRepository.saveAll(anyList())).thenAnswer(i -> i.getArgument(0));

        List<Forecast> saved = service.generateForUser(userId, TARGET);

        assertThat(saved).hasSize(2);
        Forecast total = saved.stream().filter(f -> f.getCategory() == null).findFirst().orElseThrow();
        assertThat(total.getMonthYear()).isEqualTo("07/2026");
        assertThat(total.getPredictedAmount()).isEqualByComparingTo("100.00");
        assertThat(total.getHistoryMonths()).isEqualTo(6);
        assertThat(total.getMethod()).isEqualTo("WMA");
        assertThat(saved.stream().filter(f -> f.getCategory() == foodRef)).hasSize(1);
    }

    @Test
    void generateForUser_refundInAnotherCategory_reducesTotalAndNeverPredictsNegative() {
        List<MonthlyExpenseDTO> rows = new java.util.ArrayList<>(sixMonths(UUID.randomUUID(), "100.00"));
        rows.addAll(sixMonths(UUID.randomUUID(), "-30.00"));
        when(transactionsRepository.findFirstDateByUserId(userId))
                .thenReturn(OffsetDateTime.parse("2026-01-05T12:00:00Z"));
        when(transactionsRepository.sumMonthlyExpensesByCategory(any(), any(), any())).thenReturn(rows);
        when(userRepository.getReferenceById(userId)).thenReturn(new User());
        when(forecastRepository.findByUserIdAndMonthYear(userId, "07/2026")).thenReturn(List.of());
        when(categoryRepository.getReferenceById(any())).thenAnswer(i -> new Category());
        when(forecastRepository.saveAll(anyList())).thenAnswer(i -> i.getArgument(0));

        List<Forecast> saved = service.generateForUser(userId, TARGET);

        Forecast total = saved.stream().filter(f -> f.getCategory() == null).findFirst().orElseThrow();
        assertThat(total.getPredictedAmount()).isEqualByComparingTo("70.00");
        assertThat(saved).allSatisfy(f -> assertThat(f.getPredictedAmount()).isNotNegative());
    }

    @Test
    void generateForUser_existingForecast_updatesSameRowWithoutDuplicating() {
        Forecast existing = new Forecast();
        existing.setPredictedAmount(new BigDecimal("1.00"));
        existing.setMonthYear("07/2026");
        UUID food = UUID.randomUUID();
        Category foodRef = new Category();
        foodRef.setId(food);
        Forecast existingCat = new Forecast();
        existingCat.setCategory(foodRef);
        when(transactionsRepository.findFirstDateByUserId(userId))
                .thenReturn(OffsetDateTime.parse("2026-01-05T12:00:00Z"));
        when(transactionsRepository.sumMonthlyExpensesByCategory(any(), any(), any()))
                .thenReturn(sixMonths(food, "100.00"));
        when(userRepository.getReferenceById(userId)).thenReturn(new User());
        when(forecastRepository.findByUserIdAndMonthYear(userId, "07/2026"))
                .thenReturn(List.of(existing, existingCat));
        when(categoryRepository.getReferenceById(food)).thenReturn(foodRef);
        when(forecastRepository.saveAll(anyList())).thenAnswer(i -> i.getArgument(0));

        List<Forecast> saved = service.generateForUser(userId, TARGET);

        ArgumentCaptor<List<Forecast>> captor = ArgumentCaptor.forClass(List.class);
        verify(forecastRepository).saveAll(captor.capture());
        assertThat(captor.getValue()).hasSize(2).contains(existing, existingCat);
        assertThat(saved).hasSize(2);
        assertThat(existing.getPredictedAmount()).isEqualByComparingTo("100.00");
    }

    @Test
    void generateForUser_categoryDroppedFromResult_deletesStaleRow() {
        UUID food = UUID.randomUUID();
        UUID transport = UUID.randomUUID();
        Category foodRef = new Category();
        foodRef.setId(food);
        Category transportRef = new Category();
        transportRef.setId(transport);
        Forecast existingFood = new Forecast();
        existingFood.setCategory(foodRef);
        Forecast staleTransport = new Forecast();
        staleTransport.setCategory(transportRef);
        when(transactionsRepository.findFirstDateByUserId(userId))
                .thenReturn(OffsetDateTime.parse("2026-01-05T12:00:00Z"));
        when(transactionsRepository.sumMonthlyExpensesByCategory(any(), any(), any()))
                .thenReturn(sixMonths(food, "100.00"));
        when(userRepository.getReferenceById(userId)).thenReturn(new User());
        when(forecastRepository.findByUserIdAndMonthYear(userId, "07/2026"))
                .thenReturn(List.of(existingFood, staleTransport));
        when(categoryRepository.getReferenceById(food)).thenReturn(foodRef);
        when(forecastRepository.saveAll(anyList())).thenAnswer(i -> i.getArgument(0));

        List<Forecast> saved = service.generateForUser(userId, TARGET);

        verify(forecastRepository).deleteAll(List.of(staleTransport));
        assertThat(saved).hasSize(2).contains(existingFood).doesNotContain(staleTransport);
    }

    @Test
    void generateForUser_noLongerEnoughData_deletesExistingRowsOfMonth() {
        Forecast oldTotal = new Forecast();
        when(transactionsRepository.findFirstDateByUserId(userId))
                .thenReturn(OffsetDateTime.parse("2026-01-05T12:00:00Z"));
        when(transactionsRepository.sumMonthlyExpensesByCategory(any(), any(), any())).thenReturn(List.of());
        when(forecastRepository.findByUserIdAndMonthYear(userId, "07/2026")).thenReturn(List.of(oldTotal));

        assertThat(service.generateForUser(userId, TARGET)).isEmpty();

        verify(forecastRepository).deleteAll(List.of(oldTotal));
        verify(forecastRepository, never()).saveAll(anyList());
    }

    @Test
    void findForUser_storedForecast_returnsWithoutRecalculating() {
        Category food = new Category();
        food.setId(UUID.randomUUID());
        food.setName("Food");
        Forecast total = forecast(null, "300.00");
        Forecast cat = forecast(food, "120.00");
        when(forecastRepository.findByUserIdAndMonthYear(userId, "07/2026")).thenReturn(List.of(total, cat));

        var dto = service.findForUser(userId, "2026-07");

        assertThat(dto.insufficientData()).isFalse();
        assertThat(dto.total()).isEqualByComparingTo("300.00");
        assertThat(dto.categories()).hasSize(1);
        assertThat(dto.categories().get(0).categoryName()).isEqualTo("Food");
        verify(transactionsRepository, never()).findFirstDateByUserId(any());
    }

    @Test
    void findForUser_noRowAndNoData_returnsInsufficient() {
        when(forecastRepository.findByUserIdAndMonthYear(userId, "07/2026")).thenReturn(List.of());
        when(transactionsRepository.findFirstDateByUserId(userId)).thenReturn(null);

        var dto = service.findForUser(userId, null);

        assertThat(dto.insufficientData()).isTrue();
        assertThat(dto.total()).isNull();
        assertThat(dto.categories()).isEmpty();
        assertThat(dto.month()).isEqualTo("2026-07");
    }

    @Test
    void findForUser_invalidMonth_throwsBadRequest() {
        for (String bad : List.of("2026-13", "abc", "1999-12", "2027-08")) {
            org.junit.jupiter.api.Assertions.assertThrows(
                    com.example.financas.shared.exception.dto.BadRequestException.class,
                    () -> service.findForUser(userId, bad));
        }
        verify(forecastRepository, never()).findByUserIdAndMonthYear(any(), any());
    }

    @Test
    void findForUser_limitMonths_accepted() {
        when(forecastRepository.findByUserIdAndMonthYear(any(), any())).thenReturn(List.of());
        when(transactionsRepository.findFirstDateByUserId(userId)).thenReturn(null);

        assertThat(service.findForUser(userId, "2027-07").month()).isEqualTo("2027-07");
        assertThat(service.findForUser(userId, "2000-01").month()).isEqualTo("2000-01");
    }

    @Test
    void generateTotalForUser_noData_returnsEmpty() {
        when(transactionsRepository.findFirstDateByUserId(userId)).thenReturn(null);

        assertThat(service.generateTotalForUser(userId, TARGET)).isEmpty();
    }

    private Forecast forecast(Category category, String amount) {
        Forecast f = new Forecast();
        f.setCategory(category);
        f.setPredictedAmount(new BigDecimal(amount));
        return f;
    }
}
