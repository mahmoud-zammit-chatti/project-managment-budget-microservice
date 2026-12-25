package mahmoudrihembaha.budget.expenseservice.config;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import mahmoudrihembaha.budget.audit.v1.AuditServiceGrpc;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AuditGrpcConfig {

    @Bean(destroyMethod = "shutdownNow")
    public ManagedChannel auditChannel(@Value("${audit.grpc.host}") String host,
                                       @Value("${audit.grpc.port}") int port) {
        // Local Compose/development connection.
        return ManagedChannelBuilder.forAddress(host, port).usePlaintext().build();
    }

    @Bean
    public AuditServiceGrpc.AuditServiceFutureStub auditStub(ManagedChannel auditChannel) {
        return AuditServiceGrpc.newFutureStub(auditChannel);
    }
}

