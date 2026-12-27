package mahmoudrihem.budget.aiservice.config;

import io.grpc.Server;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import mahmoudrihem.budget.aiservice.grpc.AiGrpcService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.concurrent.TimeUnit;

@Component
public class GrpcServerLifecycle implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(GrpcServerLifecycle.class);
    private final AiGrpcService service;
    private final String host;
    private final int port;
    private Server server;

    public GrpcServerLifecycle(AiGrpcService service, @Value("${ai.grpc.host}") String host,
                               @Value("${ai.grpc.port}") int port) {
        this.service = service;
        this.host = host;
        this.port = port;
    }

    @Override
    public synchronized void start() {
        if (isRunning()) {
            return;
        }
        try {
            server = NettyServerBuilder.forAddress(new InetSocketAddress(host, port))
                    .addService(service).build().start();
            log.info("AI gRPC listening on {}:{}", host, server.getPort());
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start AI gRPC server", exception);
        }
    }

    @Override
    public synchronized void stop() {
        if (server != null) {
            server.shutdown();
            try {
                if (!server.awaitTermination(3, TimeUnit.SECONDS)) {
                    server.shutdownNow();
                }
            } catch (InterruptedException exception) {
                server.shutdownNow();
                Thread.currentThread().interrupt();
            }
            server = null;
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return server != null && !server.isShutdown();
    }
}
