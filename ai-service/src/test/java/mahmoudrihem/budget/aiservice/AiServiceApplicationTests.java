package mahmoudrihem.budget.aiservice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {"server.port=0", "ai.grpc.port=0", "ai.provider.api-key=",
        "spring.datasource.url=jdbc:h2:mem:ai-service-test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false"})
class AiServiceApplicationTests {
    @Test
    void contextLoads() {}
}
