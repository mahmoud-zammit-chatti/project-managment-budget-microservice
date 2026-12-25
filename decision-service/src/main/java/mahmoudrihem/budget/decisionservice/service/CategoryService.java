package mahmoudrihem.budget.decisionservice.service;

import mahmoudrihem.budget.decisionservice.audit.BudgetAuditPublisher;
import mahmoudrihem.budget.decisionservice.audit.BudgetAuditRecord;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.Category;
import mahmoudrihem.budget.decisionservice.domain.CurrencyPrecision;
import mahmoudrihem.budget.decisionservice.repository.AllocationRepository;
import mahmoudrihem.budget.decisionservice.repository.BudgetRepository;
import mahmoudrihem.budget.decisionservice.repository.CategoryRepository;
import mahmoudrihem.budget.decisionservice.repository.ReviewRepository;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetAccessContext;
import mahmoudrihem.budget.decisionservice.service.dto.BudgetRole;
import mahmoudrihem.budget.decisionservice.service.dto.CategoryView;
import mahmoudrihem.budget.decisionservice.service.dto.CreateCategoryRequest;
import mahmoudrihem.budget.decisionservice.service.dto.ReactivateCategoryRequest;
import mahmoudrihem.budget.decisionservice.service.dto.UpdateCategoryRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Service
public class CategoryService {
    private static final int MAX_INTEGER_DIGITS = 15;

    private final BudgetRepository budgetRepository;
    private final CategoryRepository categoryRepository;
    private final AllocationRepository allocationRepository;
    private final ReviewRepository reviewRepository;
    private final BudgetAuditPublisher auditPublisher;

    public CategoryService(
            BudgetRepository budgetRepository,
            CategoryRepository categoryRepository,
            AllocationRepository allocationRepository,
            ReviewRepository reviewRepository,
            BudgetAuditPublisher auditPublisher
    ) {
        this.budgetRepository = budgetRepository;
        this.categoryRepository = categoryRepository;
        this.allocationRepository = allocationRepository;
        this.reviewRepository = reviewRepository;
        this.auditPublisher = auditPublisher;
    }

    @Transactional
    public CategoryView createCategory(UUID budgetId, CreateCategoryRequest request, BudgetAccessContext actor) {
        requireBudgetId(budgetId);
        if (request == null) {
            throw invalidRequest("Category name and limit are required");
        }
        Budget budget = lockBudget(budgetId);
        authorizeProject(actor, budget.getProjectId());

        String name = normalizeName(request.name());
        validateAmount(request.limitAmount(), budget.getCurrency());
        ensureNameAvailable(budgetId, name, null);
        BigDecimal updatedCategoryTotal = categoryTotal(budgetId).add(request.limitAmount());
        ensureWithinBudget(updatedCategoryTotal, budget);

        Instant now = Instant.now();
        Category category = new Category();
        category.setId(UUID.randomUUID());
        category.setBudget(budget);
        category.setName(name);
        category.setLimitAmount(request.limitAmount());
        category.setArchived(false);
        category.setCreatedAt(now);
        category.setUpdatedAt(now);
        try {
            category = categoryRepository.saveAndFlush(category);
        } catch (DataIntegrityViolationException exception) {
            throw categoryNameExists(name, exception);
        }

        auditPublisher.publish(auditRecord("CATEGORY_CREATED", category, actor, null, category.getLimitAmount(), Map.of()));
        return toView(category);
    }

    @Transactional
    public List<CategoryView> listCategories(UUID budgetId, BudgetAccessContext actor) {
        requireBudgetId(budgetId);
        Budget budget = budgetRepository.findById(budgetId)
                .orElseThrow(() -> budgetNotFound(budgetId));
        authorizeProject(actor, budget.getProjectId());
        List<Category> categories = categoryRepository.findByBudget_IdOrderByCreatedAtAsc(budgetId);
        List<CategoryView> views = categories.stream().map(CategoryService::toView).toList();
        auditPublisher.publish(new BudgetAuditRecord(
                UUID.randomUUID(),
                "CATEGORY_COLLECTION",
                budgetId.toString(),
                "CATEGORY_LISTED",
                budget.getProjectId(),
                actor.actorId(),
                actor.role(),
                Instant.now(),
                actor.correlationId(),
                Map.of(
                        "categoryCount", Integer.toString(views.size()),
                        "categoryIds", views.stream().map(category -> category.id().toString()).sorted().reduce((left, right) -> left + "," + right).orElse("")
                )
        ));
        return views;
    }

    @Transactional
    public CategoryView getCategory(UUID categoryId, BudgetAccessContext actor) {
        Category category = findCategory(categoryId);
        authorizeProject(actor, category.getBudget().getProjectId());
        auditPublisher.publish(auditRecord("CATEGORY_READ", category, actor, null, category.getLimitAmount(), Map.of()));
        return toView(category);
    }

    @Transactional
    public CategoryView updateCategory(UUID categoryId, UpdateCategoryRequest request, BudgetAccessContext actor) {
        if (request == null) {
            throw invalidRequest("Category name and limit are required");
        }
        Category category = lockCategoryForChange(categoryId, actor);
        if (category.isArchived()) {
            throw new BudgetException(BudgetException.Code.CATEGORY_ARCHIVED, "An archived category must be reactivated before it can be updated");
        }

        String name = normalizeName(request.name());
        validateAmount(request.limitAmount(), category.getBudget().getCurrency());
        ensureNameAvailable(category.getBudget().getId(), name, category.getId());
        BigDecimal committedAmount = committedAmount(category.getId());
        if (request.limitAmount().compareTo(committedAmount) < 0) {
            throw new BudgetException(
                    BudgetException.Code.CATEGORY_LIMIT_BELOW_COMMITTED,
                    "Category limit cannot be lower than its current reservations and finalized spending"
            );
        }

        BigDecimal updatedCategoryTotal = categoryTotal(category.getBudget().getId())
                .subtract(category.getLimitAmount())
                .add(request.limitAmount());
        ensureWithinBudget(updatedCategoryTotal, category.getBudget());

        String previousName = category.getName();
        BigDecimal previousLimit = category.getLimitAmount();
        category.setName(name);
        category.setLimitAmount(request.limitAmount());
        category.setUpdatedAt(Instant.now());
        try {
            categoryRepository.flush();
        } catch (DataIntegrityViolationException exception) {
            throw categoryNameExists(name, exception);
        }

        auditPublisher.publish(auditRecord("CATEGORY_UPDATED", category, actor, previousLimit, category.getLimitAmount(), Map.of("previousName", previousName)));
        return toView(category);
    }

    @Transactional
    public CategoryView archiveCategory(UUID categoryId, BudgetAccessContext actor) {
        Category category = lockCategoryForChange(categoryId, actor);
        if (category.isArchived()) {
            throw new BudgetException(BudgetException.Code.CATEGORY_ARCHIVED, "Category is already archived");
        }
        if (reviewRepository.existsByCategory_Id(categoryId)
                || allocationRepository.existsByCategory_IdAndCompletedAtIsNull(categoryId)) {
            throw new BudgetException(
                    BudgetException.Code.CATEGORY_HAS_OPEN_WORK,
                    "A category can be archived only after its related reviews and allocations are completed"
            );
        }

        BigDecimal previousLimit = category.getLimitAmount();
        BigDecimal finalizedSpending = committedAmount(categoryId);
        if (finalizedSpending.compareTo(previousLimit) > 0) {
            throw new BudgetException(
                    BudgetException.Code.CATEGORY_LIMIT_BELOW_COMMITTED,
                    "Category limit is below its finalized spending"
            );
        }
        category.setLimitAmount(finalizedSpending);
        category.setArchived(true);
        category.setUpdatedAt(Instant.now());
        categoryRepository.flush();

        auditPublisher.publish(auditRecord(
                "CATEGORY_ARCHIVED",
                category,
                actor,
                previousLimit,
                finalizedSpending,
                Map.of("returnedToUnassigned", previousLimit.subtract(finalizedSpending).toPlainString())
        ));
        return toView(category);
    }

    @Transactional
    public CategoryView reactivateCategory(UUID categoryId, ReactivateCategoryRequest request, BudgetAccessContext actor) {
        if (request == null) {
            throw invalidRequest("A new available amount is required to reactivate the category");
        }
        Category category = lockCategoryForChange(categoryId, actor);
        if (!category.isArchived()) {
            throw new BudgetException(BudgetException.Code.CATEGORY_NOT_ARCHIVED, "Only an archived category can be reactivated");
        }
        validateAmount(request.newAvailableAmount(), category.getBudget().getCurrency());

        BigDecimal historicalSpending = committedAmount(categoryId);
        BigDecimal newLimit = historicalSpending.add(request.newAvailableAmount());
        validateAmount(newLimit, category.getBudget().getCurrency());
        BigDecimal updatedCategoryTotal = categoryTotal(category.getBudget().getId())
                .subtract(category.getLimitAmount())
                .add(newLimit);
        ensureWithinBudget(updatedCategoryTotal, category.getBudget());

        BigDecimal previousLimit = category.getLimitAmount();
        category.setLimitAmount(newLimit);
        category.setArchived(false);
        category.setUpdatedAt(Instant.now());
        categoryRepository.flush();

        auditPublisher.publish(auditRecord(
                "CATEGORY_REACTIVATED",
                category,
                actor,
                previousLimit,
                newLimit,
                Map.of(
                        "historicalSpending", historicalSpending.toPlainString(),
                        "newAvailableAmount", request.newAvailableAmount().toPlainString()
                )
        ));
        return toView(category);
    }

    private Budget lockBudget(UUID budgetId) {
        return budgetRepository.lockById(budgetId).orElseThrow(() -> budgetNotFound(budgetId));
    }

    private Category lockCategoryForChange(UUID categoryId, BudgetAccessContext actor) {
        requireCategoryId(categoryId);
        Category reference = findCategory(categoryId);
        UUID budgetId = reference.getBudget().getId();
        Budget budget = lockBudget(budgetId);
        authorizeProject(actor, budget.getProjectId());
        return categoryRepository.lockById(categoryId).orElseThrow(() -> categoryNotFound(categoryId));
    }

    private Category findCategory(UUID categoryId) {
        requireCategoryId(categoryId);
        return categoryRepository.findById(categoryId).orElseThrow(() -> categoryNotFound(categoryId));
    }

    private BigDecimal categoryTotal(UUID budgetId) {
        BigDecimal total = categoryRepository.sumLimitAmountByBudgetId(budgetId);
        return total == null ? BigDecimal.ZERO : total;
    }

    private BigDecimal committedAmount(UUID categoryId) {
        BigDecimal amount = allocationRepository.sumCommittedAmountByCategoryId(categoryId);
        return amount == null ? BigDecimal.ZERO : amount;
    }

    private static void ensureWithinBudget(BigDecimal categoryTotal, Budget budget) {
        if (categoryTotal.compareTo(budget.getTotalAmount()) > 0) {
            throw new BudgetException(
                    BudgetException.Code.TOTAL_BELOW_CATEGORY_LIMITS,
                    "The sum of category limits cannot exceed the project budget total"
            );
        }
    }

    private void ensureNameAvailable(UUID budgetId, String name, UUID categoryId) {
        Optional<Category> existing = categoryRepository.findByBudget_IdAndName(budgetId, name);
        if (existing.isPresent() && !existing.get().getId().equals(categoryId)) {
            throw categoryNameExists(name, null);
        }
    }

    private static String normalizeName(String name) {
        if (name == null || name.isBlank()) {
            throw invalidRequest("Category name is required");
        }
        String normalized = name.strip();
        if (normalized.length() > 255) {
            throw invalidRequest("Category name cannot exceed 255 characters");
        }
        return normalized;
    }

    private static void validateAmount(BigDecimal amount, String currency) {
        if (amount == null || amount.signum() <= 0 || amount.precision() - amount.scale() > MAX_INTEGER_DIGITS
                || !CurrencyPrecision.isValid(currency, amount)) {
            throw new BudgetException(
                    BudgetException.Code.INVALID_AMOUNT,
                    "Category limit must be positive, fit numeric(19,4), and use the budget currency's precision"
            );
        }
    }

    private static void requireBudgetId(UUID budgetId) {
        if (budgetId == null) {
            throw invalidRequest("A budget ID is required");
        }
    }

    private static void requireCategoryId(UUID categoryId) {
        if (categoryId == null) {
            throw invalidRequest("A category ID is required");
        }
    }

    private static void requireManager(BudgetAccessContext actor) {
        if (actor == null || (actor.role() != BudgetRole.PROJECT_MANAGER && actor.role() != BudgetRole.ADMINISTRATOR)) {
            throw new BudgetException(BudgetException.Code.FORBIDDEN, "Only assigned project managers or administrators may manage categories");
        }
    }

    private static void authorizeProject(BudgetAccessContext actor, UUID projectId) {
        requireManager(actor);
        if (!actor.assignedProjectIds().contains(projectId)) {
            throw new BudgetException(BudgetException.Code.FORBIDDEN, "The caller is not assigned to this project");
        }
    }

    private static BudgetAuditRecord auditRecord(
            String action,
            Category category,
            BudgetAccessContext actor,
            BigDecimal previousLimit,
            BigDecimal newLimit,
            Map<String, String> additionalDetails
    ) {
        Map<String, String> details = new HashMap<>(additionalDetails);
        details.put("name", category.getName());
        details.put("archived", Boolean.toString(category.isArchived()));
        if (previousLimit != null) {
            details.put("previousLimitAmount", previousLimit.toPlainString());
        }
        if (newLimit != null) {
            details.put("newLimitAmount", newLimit.toPlainString());
        }
        return new BudgetAuditRecord(
                UUID.randomUUID(),
                "CATEGORY",
                category.getId().toString(),
                action,
                category.getBudget().getProjectId(),
                actor.actorId(),
                actor.role(),
                Instant.now(),
                actor.correlationId(),
                details
        );
    }

    private static CategoryView toView(Category category) {
        return new CategoryView(
                category.getId(),
                category.getBudget().getId(),
                category.getBudget().getProjectId(),
                category.getBudget().getCurrency(),
                category.getName(),
                category.getLimitAmount(),
                category.isArchived(),
                category.getCreatedAt(),
                category.getUpdatedAt()
        );
    }

    private static BudgetException budgetNotFound(UUID budgetId) {
        return new BudgetException(BudgetException.Code.NOT_FOUND, "Budget not found: " + budgetId);
    }

    private static BudgetException categoryNotFound(UUID categoryId) {
        return new BudgetException(BudgetException.Code.CATEGORY_NOT_FOUND, "Category not found: " + categoryId);
    }

    private static BudgetException categoryNameExists(String name, Throwable cause) {
        String message = "A category named '" + name + "' already exists in this budget";
        return cause == null
                ? new BudgetException(BudgetException.Code.CATEGORY_NAME_EXISTS, message)
                : new BudgetException(BudgetException.Code.CATEGORY_NAME_EXISTS, message, cause);
    }

    private static BudgetException invalidRequest(String message) {
        return new BudgetException(BudgetException.Code.INVALID_REQUEST, message);
    }
}
