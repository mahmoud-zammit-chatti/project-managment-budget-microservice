package mahmoudrihembaha.budget.expenseservice;

import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.StatusRuntimeException;
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.stub.StreamObserver;
import mahmoudrihembaha.budget.audit.v1.*;
import mahmoudrihembaha.budget.expenseservice.dto.CreateExpenseRequest;
import mahmoudrihembaha.budget.expenseservice.grpc.AuditGrpcClient;
import mahmoudrihembaha.budget.expenseservice.grpc.AuditResilience;
import mahmoudrihembaha.budget.expenseservice.grpc.AuditOutboxSender;
import mahmoudrihembaha.budget.expenseservice.outbox.*;
import mahmoudrihembaha.budget.expenseservice.service.ExpenseService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AuditGrpcTests {

    private static final ConcurrentHashMap<String, RecordEventRequest> history = new ConcurrentHashMap<>();
    private static Server server;
    private static ManagedChannel channel;
    private static AuditGrpcClient client;

    @Autowired private ExpenseService expenses;
    @Autowired private OutboxRepository outbox;
    @Autowired private OutboxDeliveryWorker worker;
    @Autowired private ObjectMapper mapper;

    @BeforeAll
    static void startAuditServer() throws Exception {
        var service = new AuditServiceGrpc.AuditServiceImplBase() {
            @Override
            public void recordEvent(RecordEventRequest request, StreamObserver<RecordEventResponse> observer) {
                if (request.getActorId().equals("slow")) {
                    return;
                }
                if (request.getActorId().equals("bad-ack")) {
                    observer.onNext(RecordEventResponse.newBuilder()
                        .setEventId("wrong-id").setStatus(RecordStatus.RECORDED).build());
                    observer.onCompleted();
                    return;
                }
                var previous = history.putIfAbsent(request.getEventId(), request);
                observer.onNext(RecordEventResponse.newBuilder().setEventId(request.getEventId())
                    .setStatus(previous == null ? RecordStatus.RECORDED : RecordStatus.ALREADY_RECORDED).build());
                observer.onCompleted();
            }
        };
        server = NettyServerBuilder.forAddress(new InetSocketAddress("127.0.0.1", 0))
            .addService(service).build().start();
        channel = NettyChannelBuilder.forAddress("127.0.0.1", server.getPort()).usePlaintext().build();
        client = new AuditGrpcClient(AuditServiceGrpc.newFutureStub(channel), 5000, AuditResilience.defaults(5000));
    }

    @AfterAll
    static void stopAuditServer() {
        if (channel != null) { channel.shutdownNow(); }
        if (server != null) { server.shutdownNow(); }
        history.clear();
    }

    @Test
    void acceptsDuplicateAcknowledgmentAndPreservesFields() {
        UUID eventId = UUID.randomUUID();
        var event = event(eventId, "employee");
        client.record(event);
        client.record(event);
        var stored = history.get(eventId.toString());
        assertThat(stored.getAmount()).isEqualTo("12.345");
        assertThat(stored.getProjectId()).isEqualTo(event.projectId().toString());
        assertThat(stored.getTimestamp().getSeconds()).isEqualTo(event.timestamp().getEpochSecond());
    }

    @Test
    void rejectsInvalidAckAndBoundsRpcDuration() {
        assertThatThrownBy(() -> client.record(event(UUID.randomUUID(), "bad-ack")))
            .isInstanceOf(IllegalStateException.class);
        var shortDeadline = new AuditGrpcClient(AuditServiceGrpc.newFutureStub(channel), 200, AuditResilience.defaults(200));
        assertThatThrownBy(() -> shortDeadline.record(event(UUID.randomUUID(), "slow")))
            .isInstanceOf(RuntimeException.class);
    }

    @Test
    void auditFailureLeavesKafkaDelivered() {
        var expense = expenses.create(new CreateExpenseRequest(UUID.randomUUID(), "bad-ack", "Training",
            "Conference", BigDecimal.TEN, "TND"));
        var event = outbox.findByRequestId(expense.requestId()).getFirst();
        var calls = new AtomicInteger();
        var kafka = new OutboxSender() {
            public Destination destination() { return Destination.KAFKA; }
            public void send(OutboxEvent e) { calls.incrementAndGet(); }
        };
        worker.deliver(event.getEventId(), kafka);
        worker.deliver(event.getEventId(), new AuditOutboxSender(client, mapper));
        worker.deliver(event.getEventId(), kafka);
        assertThat(calls.get()).isEqualTo(1);
        assertThat(event.getKafkaStatus()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(event.getAuditStatus()).isEqualTo(DeliveryStatus.PENDING);
        assertThat(event.getAuditAttempts()).isEqualTo(1);
    }

    @Test
    void acknowledgesBothDestinationsWithoutResending() {
        var expense = expenses.create(new CreateExpenseRequest(UUID.randomUUID(), "audit-success",
            "Training", "Conference", BigDecimal.TEN, "TND"));
        var event = outbox.findByRequestId(expense.requestId()).getFirst();
        var calls = new AtomicInteger();
        var kafka = new OutboxSender() {
            public Destination destination() { return Destination.KAFKA; }
            public void send(OutboxEvent e) { calls.incrementAndGet(); }
        };
        var audit = new AuditOutboxSender(client, mapper);
        worker.deliver(event.getEventId(), kafka);
        worker.deliver(event.getEventId(), audit);
        worker.deliver(event.getEventId(), audit);
        worker.deliver(event.getEventId(), kafka);
        assertThat(event.isFullyDelivered()).isTrue();
        assertThat(calls.get()).isEqualTo(1);
        assertThat(history).containsKey(event.getEventId().toString());
    }
    private ExpenseEvent event(UUID eventId, String actor) {
        return new ExpenseEvent(eventId, UUID.randomUUID(), UUID.randomUUID(), null,
            EventType.SPENDING_UPDATED, new BigDecimal("12.345"), "TND", Instant.now(), actor);
    }
}


