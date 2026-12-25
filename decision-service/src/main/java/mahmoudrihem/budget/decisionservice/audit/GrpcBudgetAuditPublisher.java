package mahmoudrihem.budget.decisionservice.audit;

import io.grpc.stub.StreamObserver;
import mahmoudrihem.budget.audit.v1.AuditAcknowledgement;
import mahmoudrihem.budget.audit.v1.AuditServiceGrpc;
import mahmoudrihem.budget.audit.v1.AuditEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
public class GrpcBudgetAuditPublisher implements BudgetAuditPublisher {
    private static final Logger logger = LoggerFactory.getLogger(GrpcBudgetAuditPublisher.class);

    private final AuditServiceGrpc.AuditServiceStub auditStub;
    private final long timeoutMillis;

    public GrpcBudgetAuditPublisher(
            AuditServiceGrpc.AuditServiceStub auditStub,
            @Value("${decision-service.audit.grpc.timeout-ms}") long timeoutMillis
    ) {
        this.auditStub = auditStub;
        this.timeoutMillis = timeoutMillis;
    }

    @Override
    public void publish(BudgetAuditRecord record) {
        AuditEvent request = AuditEvent.newBuilder()
                .setEventId(record.eventId().toString())
                .setEntityType(record.entityType())
                .setEntityId(record.entityId())
                .setAction(record.action())
                .setProjectId(record.projectId() == null ? "" : record.projectId().toString())
                .setActorId(record.actorId().toString())
                .setActorRole(record.actorRole().name())
                .setOccurredAtEpochMillis(record.occurredAt().toEpochMilli())
                .setCorrelationId(record.correlationId() == null ? "" : record.correlationId().toString())
                .putAllDetails(record.details())
                .build();

        try {
            auditStub.withDeadlineAfter(timeoutMillis, TimeUnit.MILLISECONDS)
                    .recordEvent(request, new StreamObserver<>() {
                        @Override
                        public void onNext(AuditAcknowledgement acknowledgement) {
                            if (!acknowledgement.getRecorded()) {
                                logger.warn("Audit Service did not record budget action {}", record.eventId());
                            }
                        }

                        @Override
                        public void onError(Throwable error) {
                            logger.warn("Could not send budget audit action {}", record.eventId(), error);
                        }

                        @Override
                        public void onCompleted() {
                        }
                    });
        } catch (RuntimeException error) {
            logger.warn("Could not start budget audit action {}", record.eventId(), error);
        }
    }
}