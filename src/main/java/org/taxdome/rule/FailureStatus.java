package org.taxdome.rule;

/**
 * Перечисление возможных причин отклонения транзакции.
 */
public enum FailureStatus {
    NONE, // Ошибки нет, транзакция принята
    DECLINED_PRIME_SANCTION_AMOUNT,
    DECLINED_PRIME_SANCTION_DAILY,
    DECLINED_DAILY_COUNT,
    DECLINED_DAILY_LIMIT,
    DECLINED_WEEKLY_LIMIT
}
