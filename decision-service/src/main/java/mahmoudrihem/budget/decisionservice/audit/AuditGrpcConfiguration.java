package mahmoudrihem.budget.decisionservice.audit;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import mahmoudrihem.budget.audit.v1.AuditServiceGrpc;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AuditGrpcConfiguration {
    @Bean(destroyMethod = "shutdown")
    ManagedChannel auditManagedChannel(
            @Value("${decision-service.audit.grpc.host}") String host,
            @Value("${decision-service.audit.grpc.port}") int port,
            @Value("${decision-service.audit.grpc.plaintext}") boolean plaintext
    ) {
        ManagedChannelBuilder<?> builder = ManagedChannelBuilder.forAddress(host, port);
        if (plaintext) {
            builder.usePlaintext();
        }
        return builder.build();
    }

    @Bean
    AuditServiceGrpc.AuditServiceStub auditServiceStub(ManagedChannel auditManagedChannel) {
        return AuditServiceGrpc.newStub(auditManagedChannel);
    }
}