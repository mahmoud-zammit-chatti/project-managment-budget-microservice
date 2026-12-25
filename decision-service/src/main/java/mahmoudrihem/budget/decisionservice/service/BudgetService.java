package mahmoudrihem.budget.decisionservice.service;

import mahmoudrihem.budget.decisionservice.audit.BudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditRecord;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.CurrencyPrecision;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetView;
import mahmoudrihem.budget.decisionservice.service.dto.CreateBudgetRequest;
import mahmoudrihem.budget.decisionservice.service.dto.UpdateBudgetRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@Slf4j
public class BudgetService {
    private static final int MAX_INTEGER_DIGITS = 15;

    private final BudgetRepository budgetRepository;
    private final CategoryRepository categoryRepository;
    private final ReviewRepository reviewRepository;
    private final BudgetAuditPublisher auditPublisher;

    public BudgetService(
            BudgetRepository budgetRepository,
            CategoryRepository categoryRepository,
            ReviewRepository reviewRepository,
            BudgetAuditPublisher auditPublisher
    ) {
        this.budgetRepository = budgetRepository;
        this.categoryRepository = categoryRepository;
        this.reviewRepository = reviewRepository;
        this.auditPublisher = auditPublisher;
    }

    @Transactional
    public BudgetView createBudget(CreateBudgetRequest request, BudgetAccessContext actor) {
        if (request == null || request.projectId() == null) {
            throw new BudgetException(BudgetException.Code.INVALID_REQUEST, "A project ID is required");
        }
        authorizeProject(actor, request.projectId());

        String currency = normalizeCurrency(request.currency());
        validateAmount(request.totalAmount(), currency);
        if (budgetRepository.findByProjectId(request.projectId()).isPresent()) {
            throw projectBudgetExists(request.projectId());
        }

        Instant now = Instant.now();
        Budget budget = new Budget();
        budget.setId(UUID.randomUUID());
        budget.setProjectId(request.projectId());
        budget.setCurrency(currency);
        budget.setTotalAmount(request.totalAmount());
        budget.setCreatedAt(now);
        budget.setUpdatedAt(now);

        try {
            budget = budgetRepository.saveAndFlush(budget);
        } catch (DataIntegrityViolationException exception) {
            throw new BudgetException(
                    BudgetException.Code.PROJECT_BUDGET_EXISTS,
                    "A budget already exists for project " + request.projectId(),
                    exception
            );
        }

        auditAfterCommit(auditRecord("BUDGET_CREATED", budget, actor, null, budget.getTotalAmount(), now));
        return toView(budget);
    }

    @Transactional(readOnly = true)
    public BudgetView getBudget(UUID budgetId, BudgetAccessContext actor) {
        requireBudgetId(budgetId);
        Budget budget = budgetRepository.findById(budgetId)
                .orElseThrow(() -> notFound(budgetId));
        authorizeProject(actor, budget.getProjectId());
        auditAfterCommit(auditRecord("BUDGET_READ", budget, actor, null, budget.getTotalAmount(), Instant.now()));
        return toView(budget);
    }

    @Transactional(readOnly = true)
    public BudgetView getBudgetForProject(UUID projectId, BudgetAccessContext actor) {
        authorizeProject(actor, projectId);
        Budget budget = budgetRepository.findByProjectId(projectId)
                .orElseThrow(() -> notFoundForProject(projectId));
        auditAfterCommit(auditRecord("BUDGET_READ", budget, actor, null, budget.getTotalAmount(), Instant.now()));
        return toView(budget);
    }

    @Transactional(readOnly = true)
    public List<BudgetView> listBudgets(BudgetAccessContext actor) {
        requireManager(actor);
        Set<UUID> projectIds = actor.assignedProjectIds();
        List<BudgetView> budgets = projectIds.isEmpty()
                ? List.of()
                : budgetRepository.findByProjectIdIn(projectIds).stream()
                .map(BudgetService::toView)
                .toList();
        Map<String, String> details = Map.of(
                "budgetCount", Integer.toString(budgets.size()),
                "budgetIds", budgets.stream().map(budget -> budget.id().toString()).sorted().reduce((left, right) -> left + "," + right).orElse("")
        );
        auditAfterCommit(new BudgetAuditRecord(
                UUID.randomUUID(),
                "BUDGET",
                "",
                "BUDGET_LISTED",
                null,
                actor.actorId(),
                actor.role(),
                Instant.now(),
                actor.correlationId(),
                details
        ));
        return budgets;
    }

    @Transactional
    public BudgetView updateBudget(UUID budgetId, UpdateBudgetRequest request, BudgetAccessContext actor) {
        requireBudgetId(budgetId);
        if (request == null) {
            throw new BudgetException(BudgetException.Code.INVALID_REQUEST, "A budget total is required");
        }
        Budget budget = budgetRepository.lockById(budgetId)
                .orElseThrow(() -> notFound(budgetId));
        authorizeProject(actor, budget.getProjectId());
        validateAmount(request.totalAmount(), budget.getCurrency());

        BigDecimal categoryTotal = categoryRepository.sumLimitAmountByBudgetId(budgetId);
        if (categoryTotal == null) {
            categoryTotal = BigDecimal.ZERO;
        }
        if (request.totalAmount().compareTo(categoryTotal) < 0) {
            throw new BudgetException(
                    BudgetException.Code.TOTAL_BELOW_CATEGORY_LIMITS,
                    "Budget total cannot be lower than the sum of its category limits"
            );
        }

        BigDecimal previousAmount = budget.getTotalAmount();
        budget.setTotalAmount(request.totalAmount());
        Instant now = Instant.now();
        budget.setUpdatedAt(now);
        budgetRepository.flush();

        auditAfterCommit(auditRecord("BUDGET_UPDATED", budget, actor, previousAmount, request.totalAmount(), now));
        return toView(budget);
    }

    @Transactional
    public void deleteBudget(UUID budgetId, BudgetAccessContext actor) {
        requireBudgetId(budgetId);
        Budget budget = budgetRepository.lockById(budgetId)
                .orElseThrow(() -> notFound(budgetId));
        authorizeProject(actor, budget.getProjectId());
        if (categoryRepository.existsByBudget_Id(budgetId) || reviewRepository.existsByBudget_Id(budgetId)) {
            throw new BudgetException(
                    BudgetException.Code.DEPENDENTS_EXIST,
                    "A budget can only be deleted when it has no categories or review records"
            );
        }

        try {
            budgetRepository.delete(budget);
            budgetRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            throw new BudgetException(
                    BudgetException.Code.DEPENDENTS_EXIST,
                    "A budget with dependent records cannot be deleted",
                    exception
            );
        }

        Instant now = Instant.now();
        auditAfterCommit(auditRecord("BUDGET_DELETED", budget, actor, budget.getTotalAmount(), null, now));
    }

    private static String normalizeCurrency(String currencyCode) {
        if (currencyCode == null) {
            throw new BudgetException(BudgetException.Code.INVALID_CURRENCY, "A budget currency is required");
        }
        String normalized = currencyCode.strip().toUpperCase(Locale.ROOT);
        try {
            if (!normalized.matches("[A-Z]{3}") || Currency.getInstance(normalized).getDefaultFractionDigits() < 0) {
                throw new IllegalArgumentException("Unsupported currency");
            }
        } catch (IllegalArgumentException exception) {
            throw new BudgetException(BudgetException.Code.INVALID_CURRENCY, "Currency must be a supported ISO 4217 code");
        }
        return normalized;
    }

    private static void validateAmount(BigDecimal amount, String currency) {
        if (amount == null || amount.signum() <= 0 || amount.precision() - amount.scale() > MAX_INTEGER_DIGITS
                || !CurrencyPrecision.isValid(currency, amount)) {
            throw new BudgetException(
                    BudgetException.Code.INVALID_AMOUNT,
                    "Budget total must be positive, fit numeric(19,4), and use the currency's precision"
            );
        }
    }

    private static void requireBudgetId(UUID budgetId) {
        if (budgetId == null) {
            throw new BudgetException(BudgetException.Code.INVALID_REQUEST, "A budget ID is required");
        }
    }

    private static void requireManager(BudgetAccessContext actor) {
        if (actor == null || (actor.role() != BudgetRole.PROJECT_MANAGER && actor.role() != BudgetRole.ADMINISTRATOR)) {
            throw new BudgetException(BudgetException.Code.FORBIDDEN, "Only assigned project managers or administrators may access budgets");
        }
    }

    private static void authorizeProject(BudgetAccessContext actor, UUID projectId) {
        if (projectId == null) {
            throw new BudgetException(BudgetException.Code.INVALID_REQUEST, "A project ID is required");
        }
        requireManager(actor);
        if (!actor.assignedProjectIds().contains(projectId)) {
            throw new BudgetException(BudgetException.Code.FORBIDDEN, "The caller is not assigned to this project");
        }
    }

    private void auditAfterCommit(BudgetAuditRecord record) {
        Runnable publish = () -> {
            try {
                auditPublisher.publish(record);
            } catch (RuntimeException exception) {
                log.warn("Could not publish budget audit action {}", record.eventId(), exception);
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            publish.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publish.run();
            }
        });
    }

    private static BudgetAuditRecord auditRecord(
            String action,
            Budget budget,
            BudgetAccessContext actor,
            BigDecimal previousAmount,
            BigDecimal newAmount,
            Instant occurredAt
    ) {
        Map<String, String> details = new HashMap<>();
        details.put("currency", budget.getCurrency());
        if (previousAmount != null) {
            details.put("previousTotalAmount", previousAmount.toPlainString());
        }
        if (newAmount != null) {
            details.put("newTotalAmount", newAmount.toPlainString());
        }
        return new BudgetAuditRecord(
                UUID.randomUUID(),
                "BUDGET",
                budget.getId().toString(),
                action,
                budget.getProjectId(),
                actor.actorId(),
                actor.role(),
                occurredAt,
                actor.correlationId(),
                details
        );
    }

    private static BudgetView toView(Budget budget) {
        return new BudgetView(
                budget.getId(),
                budget.getProjectId(),
                budget.getCurrency(),
                budget.getTotalAmount(),
                budget.getCreatedAt(),
                budget.getUpdatedAt()
        );
    }

    private static BudgetException notFound(UUID budgetId) {
        return new BudgetException(BudgetException.Code.NOT_FOUND, "Budget not found: " + budgetId);
    }

    private static BudgetException notFoundForProject(UUID projectId) {
        return new BudgetException(BudgetException.Code.NOT_FOUND, "Budget not found for project: " + projectId);
    }

    private static BudgetException projectBudgetExists(UUID projectId) {
        return new BudgetException(BudgetException.Code.PROJECT_BUDGET_EXISTS, "A budget already exists for project " + projectId);
    }
}