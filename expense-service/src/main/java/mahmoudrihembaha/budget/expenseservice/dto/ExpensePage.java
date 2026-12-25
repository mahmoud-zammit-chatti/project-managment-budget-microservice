package mahmoudrihembaha.budget.expenseservice.dto;

import org.springframework.data.domain.Page;

import java.util.List;

public record ExpensePage(List<ExpenseResponse> items, int page, int size, long totalElements, int totalPages) {
    public static ExpensePage from(Page<ExpenseResponse> result) {
        return new ExpensePage(result.getContent(), result.getNumber(), result.getSize(),
            result.getTotalElements(), result.getTotalPages());
    }
}
