package mahmoudrihem.budget.decisionservice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import mahmoudrihem.budget.decisionservice.audit.AuditKafkaEvent;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditRecord;
import mahmoudrihem.budget.decisionservice.audit.KafkaBudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.domain.OutboxEvent;
import mahmoudrihem.budget.decisionservice.repository.OutboxEventRepository;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AuditEventContractTests {
    private static final UUID EVENT_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID REQUEST_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID PROJECT_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID EMPLOYEE_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final Instant OCCURRED_AT = Instant.parse("2026-01-02T03:04:05Z");

    @Test
    void decisionAuditPublisherUsesSharedVersionedAuditContract() throws Exception {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        KafkaBudgetAuditPublisher publisher = new KafkaBudgetAuditPublisher(repository);
        publisher.publish(new BudgetAuditRecord(EVENT_ID, "EXPENSE_REQUEST", REQUEST_ID.toString(),
                "expense.request.submitted.v1", PROJECT_ID, EMPLOYEE_ID, BudgetRole.EMPLOYEE,
                OCCURRED_AT, REQUEST_ID, Map.of(
                        "requestId", REQUEST_ID.toString(),
                        "employeeId", EMPLOYEE_ID.toString(),
                        "amount", "125.50",
                        "currency", "USD")));

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(repository).save(captor.capture());
        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        JsonNode actual = mapper.readTree(captor.getValue().getPayload());
        JsonNode expected = mapper.readTree(Files.readString(Path.of("..", "integration-contracts", "v1",
                "audit-event-v1.json")));
        assertEquals(expected, actual);
        assertEquals(1, mapper.treeToValue(actual, AuditKafkaEvent.class).eventVersion());
    }
}
