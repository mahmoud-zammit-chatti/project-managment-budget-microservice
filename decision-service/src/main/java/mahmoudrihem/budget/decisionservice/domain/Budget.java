package mahmoudrihem.budget.decisionservice.domain;

import jakarta.persistence.*;
import jakarta.validation.constraints.AssertTrue;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "budgets")
public class Budget {
    @Id
    private UUID id;
    @Column(name = "project_id", nullable = false, unique = true)
    private UUID projectId;
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(nullable = false, length = 3, updatable = false, columnDefinition = "char(3)")
    private String currency;
    @Column(name = "total_amount", nullable = false, precision = 19, scale = 4)
    private BigDecimal totalAmount;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @AssertTrue(message = "Budget amount must use the currency's precision")
    @Transient
    public boolean isCurrencyPrecisionValid() {
        return CurrencyPrecision.isValid(currency, totalAmount);
    }
}