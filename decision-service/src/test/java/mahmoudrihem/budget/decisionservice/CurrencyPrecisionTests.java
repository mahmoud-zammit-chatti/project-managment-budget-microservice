package mahmoudrihem.budget.decisionservice;

import jakarta.validation.Validation;
import mahmoudrihem.budget.decisionservice.domain.Budget;
import mahmoudrihem.budget.decisionservice.domain.CurrencyPrecision;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CurrencyPrecisionTests {
    @Test
    void respectsCurrencyFractionDigits() {
        assertTrue(CurrencyPrecision.isValid("EUR", new BigDecimal("1.2300")));
        assertFalse(CurrencyPrecision.isValid("EUR", new BigDecimal("1.234")));
        assertTrue(CurrencyPrecision.isValid("TND", new BigDecimal("1.234")));
        assertFalse(CurrencyPrecision.isValid("JPY", new BigDecimal("1.1")));
        assertFalse(CurrencyPrecision.isValid("ZZZ", BigDecimal.ONE));
    }

    @Test
    void budgetValidationRejectsExcessPrecision() {
        Budget budget = new Budget();
        budget.setCurrency("EUR");
        budget.setTotalAmount(new BigDecimal("1.234"));
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertFalse(factory.getValidator().validate(budget).isEmpty());
            budget.setTotalAmount(new BigDecimal("1.23"));
            assertTrue(factory.getValidator().validate(budget).isEmpty());
        }
    }
}