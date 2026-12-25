package mahmoudrihem.budget.decisionservice.controller;

import mahmoudrihem.budget.decisionservice.service.BudgetException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class BudgetApiExceptionHandler {
    @ExceptionHandler(BudgetException.class)
    public ResponseEntity<ApiError> handleBudgetException(BudgetException exception) {
        return ResponseEntity.status(statusFor(exception.getCode()))
                .body(new ApiError(exception.getCode().name(), exception.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleInvalidBody(MethodArgumentNotValidException exception) {
        String message = exception.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(error -> error.getField() + " " + error.getDefaultMessage())
                .orElse("Request body is invalid");
        return ResponseEntity.badRequest().body(new ApiError("INVALID_REQUEST", message));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> handleInvalidHeader(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(new ApiError("INVALID_REQUEST", "Request contains an invalid identifier"));
    }

    private static HttpStatus statusFor(BudgetException.Code code) {
        return switch (code) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CATEGORY_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case REVIEW_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case ALLOCATION_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case SELF_APPROVAL -> HttpStatus.FORBIDDEN;
            case INVALID_REQUEST, INVALID_AMOUNT, INVALID_CURRENCY -> HttpStatus.BAD_REQUEST;
            case ALLOCATION_NOT_OPEN, FINAL_SPENDING_ALREADY_PENDING -> HttpStatus.CONFLICT;
            case PROJECT_BUDGET_EXISTS, DEPENDENTS_EXIST, TOTAL_BELOW_CATEGORY_LIMITS,
                    CATEGORY_NAME_EXISTS, CATEGORY_ARCHIVED, CATEGORY_NOT_ARCHIVED,
                    CATEGORY_HAS_OPEN_WORK, CATEGORY_LIMIT_BELOW_COMMITTED, CATEGORY_NOT_IN_BUDGET,
                    CATEGORY_CAPACITY_INSUFFICIENT -> HttpStatus.CONFLICT;
        };
    }

    public record ApiError(String code, String message) {
    }
}