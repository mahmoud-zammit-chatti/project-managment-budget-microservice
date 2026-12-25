package mahmoudrihembaha.budget.expenseservice;

import mahmoudrihembaha.budget.expenseservice.dto.CreateExpenseRequest;
import mahmoudrihembaha.budget.expenseservice.outbox.OutboxWriter;
import mahmoudrihembaha.budget.expenseservice.repository.ExpenseRepository;
import mahmoudrihembaha.budget.expenseservice.service.ExpenseService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
@ActiveProfiles("test")
class OutboxTransactionTests {

    @Autowired private ExpenseService service;
    @Autowired private ExpenseRepository expenses;
    @MockitoBean private OutboxWriter outbox;

    @Test
    void rollsBackExpenseWhenOutboxWriteFails() {
        doThrow(new IllegalStateException("Outbox unavailable")).when(outbox)
            .append(any(), any(), any(), any());
        String employee = "rollback-" + UUID.randomUUID();
        var request = new CreateExpenseRequest(UUID.randomUUID(), employee, "Training",
            "Conference", BigDecimal.TEN, "TND");

        assertThatThrownBy(() -> service.create(request)).isInstanceOf(IllegalStateException.class);
        assertThat(expenses.findByEmployeeId(employee, PageRequest.of(0, 10)).isEmpty()).isTrue();
    }
}
