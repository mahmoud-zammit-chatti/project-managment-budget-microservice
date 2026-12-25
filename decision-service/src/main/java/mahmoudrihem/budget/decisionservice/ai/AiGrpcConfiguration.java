package mahmoudrihem.budget.decisionservice.ai;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import mahmoudrihem.budget.ai.v1.AiServiceGrpc;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AiGrpcConfiguration {
    @Bean(destroyMethod = "shutdown")
    ManagedChannel aiManagedChannel(
            @Value("${decision-service.ai.grpc.host}") String host,
            @Value("${decision-service.ai.grpc.port}") int port,
            @Value("${decision-service.ai.grpc.plaintext}") boolean plaintext
    ) {
        ManagedChannelBuilder<?> builder = ManagedChannelBuilder.forAddress(host, port);
        if (plaintext) {
            builder.usePlaintext();
        }
        return builder.build();
    }

    @Bean
    AiServiceGrpc.AiServiceBlockingStub aiServiceBlockingStub(ManagedChannel aiManagedChannel) {
        return AiServiceGrpc.newBlockingStub(aiManagedChannel);
    }
}