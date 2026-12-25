package mahmoudrihembaha.budget.expenseservice.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI expenseOpenApi() {
        return new OpenAPI().info(new Info()
            .title("Budget — Expense Service")
            .version("1.0")
            .description("API REST des demandes et dépenses déclarées. En local, Swagger permet de tester les appels HTTP. "
                + "Les décisions et allocations arrivent de Decision Service par Kafka. "
                + "Les champs employeeId servent au filtrage local et ne prouvent pas l’identité de l’appelant."));
    }
}
