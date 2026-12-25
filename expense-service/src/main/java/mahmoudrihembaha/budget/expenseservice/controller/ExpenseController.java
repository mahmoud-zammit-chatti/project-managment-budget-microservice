package mahmoudrihembaha.budget.expenseservice.controller;

import jakarta.validation.Valid;
import mahmoudrihembaha.budget.expenseservice.dto.CreateExpenseRequest;
import mahmoudrihembaha.budget.expenseservice.dto.ExpensePage;
import mahmoudrihembaha.budget.expenseservice.dto.ExpenseResponse;
import mahmoudrihembaha.budget.expenseservice.dto.SpendingRequest;
import mahmoudrihembaha.budget.expenseservice.service.ExpenseService;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/expenses")
public class ExpenseController {

    private final ExpenseService service;

    public ExpenseController(ExpenseService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ExpenseResponse> create(@Valid @RequestBody CreateExpenseRequest request) {
        ExpenseResponse response = service.create(request);
        return ResponseEntity.created(URI.create("/api/expenses/" + response.requestId())).body(response);
    }

    @GetMapping("/{requestId}")
    public ExpenseResponse get(@PathVariable UUID requestId) {
        return service.get(requestId);
    }

    @GetMapping
    public ExpensePage list(@RequestParam String employeeId,
                            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
                            Pageable pageable) {
        return service.list(employeeId, pageable);
    }

    @PatchMapping("/{requestId}/spending")
    public ExpenseResponse updateSpending(@PathVariable UUID requestId,
                                          @Valid @RequestBody SpendingRequest request) {
        return service.updateSpending(requestId, request.amount());
    }

    @PostMapping("/{requestId}/finalize")
    public ExpenseResponse finalizeSpending(@PathVariable UUID requestId,
                                            @Valid @RequestBody SpendingRequest request) {
        return service.finalizeSpending(requestId, request.amount());
    }
}

