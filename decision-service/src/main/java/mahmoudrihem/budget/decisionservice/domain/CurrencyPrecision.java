package mahmoudrihem.budget.decisionservice.domain;

import java.math.BigDecimal;
import java.util.Currency;

public final class CurrencyPrecision {
    private CurrencyPrecision() {
    }

    public static boolean isValid(String currencyCode, BigDecimal amount) {
        if (currencyCode == null || amount == null) {
            return false;
        }
        try {
            int fractionDigits = Currency.getInstance(currencyCode).getDefaultFractionDigits();
            return fractionDigits >= 0 && amount.stripTrailingZeros().scale() <= Math.min(fractionDigits, 4);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}