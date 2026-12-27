package mahmoudrihem.budget.aiservice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {"server.port=0", "ai.grpc.port=0", "ai.provider.api-key="})
class AiServiceApplicationTests {
    @Test
    void contextLoads() {}
}
