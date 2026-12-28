package mahmoudrihem.budget.auditservice.kafka;

import mahmoudrihem.budget.auditservice.dto.AuditEvent;
import mahmoudrihem.budget.auditservice.service.AuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class AuditConsumer {
    private static final Logger log = LoggerFactory.getLogger(AuditConsumer.class);
    private final ObjectMapper mapper;
    private final AuditService service;

    public AuditConsumer(ObjectMapper mapper, AuditService service) {
        this.mapper = mapper;
        this.service = service;
    }

    @KafkaListener(topics = "${audit.kafka.topic}")
    public void consume(String value) {
        AuditEvent event = mapper.readValue(value, AuditEvent.class);
        boolean inserted = service.record(event);
        log.debug("Audit event {} {}", event.eventId(), inserted ? "stored" : "already stored");
        // The database transaction has committed before the listener returns.
    }
}
