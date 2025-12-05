package org.taxdome.rule;

import java.math.BigDecimal;

/**
 * Класс-контейнер для результата проверки правила.
 */
public record RuleResult(boolean accepted, BigDecimal effectiveAmount, FailureStatus failureStatus) {

    /**
     * Создает успешный результат.
     */
    public static RuleResult success(BigDecimal effectiveAmount) {
        return new RuleResult(true, effectiveAmount, FailureStatus.NONE);
    }

    /**
     * Создает результат отклонения.
     */
    public static RuleResult failure(BigDecimal effectiveAmount, FailureStatus status) {
        return new RuleResult(false, effectiveAmount, status);
    }
}
