package mahmoudrihem.budget.decisionservice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import mahmoudrihem.budget.decisionservice.security.DecisionActorPrincipal;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.CreateBudgetRequest;
import mahmoudrihem.budget.decisionservice.service.dto.CreateCategoryRequest;
import mahmoudrihem.budget.decisionservice.service.dto.ReactivateCategoryRequest;
import mahmoudrihem.budget.decisionservice.service.dto.UpdateBudgetRequest;
import mahmoudrihem.budget.decisionservice.service.dto.UpdateCategoryRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "decision-service.audit.kafka.publisher-enabled=false",
        "decision-service.expense.kafka.consumer-enabled=false",
        "decision-service.expense.kafka.allocation-consumer-enabled=false",
        "decision-service.expense.kafka.publisher-enabled=false",
        "decision-service.ai.grpc.dispatch-enabled=false",
        "decision-service.allocation.deadline.enabled=false"
})
@AutoConfigureMockMvc
class BudgetCategoryControllerApiTests {
    @Autowired private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @Transactional
    void budgetAndCategoryEndpointsCompleteManagementLifecycle() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        DecisionActorPrincipal manager = new TestDecisionActorPrincipal(
                UUID.randomUUID(), BudgetRole.PROJECT_MANAGER, Set.of(projectId));

        String budgetJson = mockMvc.perform(post("/api/v1/budgets")
                        .principal(manager)
                        .header("X-Correlation-Id", correlationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateBudgetRequest(projectId, "USD", new BigDecimal("5000.00")))))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andReturn().getResponse().getContentAsString();
        String budgetId = objectMapper.readTree(budgetJson).path("id").asText();

        mockMvc.perform(get("/api/v1/budgets").principal(manager).header("X-Correlation-Id", correlationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(budgetId));
        mockMvc.perform(get("/api/v1/budgets/{budgetId}", budgetId)
                        .principal(manager).header("X-Correlation-Id", correlationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projectId").value(projectId.toString()));
        mockMvc.perform(get("/api/v1/projects/{projectId}/budget", projectId)
                        .principal(manager).header("X-Correlation-Id", correlationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(budgetId));
        mockMvc.perform(put("/api/v1/budgets/{budgetId}", budgetId)
                        .principal(manager)
                        .header("X-Correlation-Id", correlationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new UpdateBudgetRequest(new BigDecimal("6000.00")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(6000.00));

        String categoryJson = mockMvc.perform(post("/api/v1/budgets/{budgetId}/categories", budgetId)
                        .principal(manager)
                        .header("X-Correlation-Id", correlationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateCategoryRequest("Travel", new BigDecimal("1500.00")))))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andReturn().getResponse().getContentAsString();
        String categoryId = objectMapper.readTree(categoryJson).path("id").asText();

        mockMvc.perform(get("/api/v1/budgets/{budgetId}/categories", budgetId)
                        .principal(manager).header("X-Correlation-Id", correlationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(categoryId));
        mockMvc.perform(get("/api/v1/categories/{categoryId}", categoryId)
                        .principal(manager).header("X-Correlation-Id", correlationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Travel"));
        mockMvc.perform(put("/api/v1/categories/{categoryId}", categoryId)
                        .principal(manager)
                        .header("X-Correlation-Id", correlationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new UpdateCategoryRequest("Work travel", new BigDecimal("1800.00")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Work travel"));
        mockMvc.perform(post("/api/v1/categories/{categoryId}/archive", categoryId)
                        .principal(manager).header("X-Correlation-Id", correlationId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(true));
        mockMvc.perform(post("/api/v1/categories/{categoryId}/reactivate", categoryId)
                        .principal(manager)
                        .header("X-Correlation-Id", correlationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ReactivateCategoryRequest(new BigDecimal("500.00")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archived").value(false));

        UUID emptyProjectId = UUID.randomUUID();
        DecisionActorPrincipal emptyProjectManager = new TestDecisionActorPrincipal(
                UUID.randomUUID(), BudgetRole.PROJECT_MANAGER, Set.of(emptyProjectId));
        String emptyBudgetJson = mockMvc.perform(post("/api/v1/budgets")
                        .principal(emptyProjectManager)
                        .header("X-Correlation-Id", correlationId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new CreateBudgetRequest(emptyProjectId, "USD", new BigDecimal("1000.00")))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode emptyBudget = objectMapper.readTree(emptyBudgetJson);
        String emptyBudgetId = emptyBudget.path("id").asText();
        mockMvc.perform(delete("/api/v1/budgets/{budgetId}", emptyBudgetId)
                        .principal(emptyProjectManager).header("X-Correlation-Id", correlationId))
                .andExpect(status().isNoContent());

        assertEquals(emptyProjectId.toString(), emptyBudget.path("projectId").asText());
    }

    private record TestDecisionActorPrincipal(UUID actorId, BudgetRole role, Set<UUID> assignedProjectIds)
            implements DecisionActorPrincipal { }
}