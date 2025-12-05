package org.taxdome.rule;

import org.taxdome.domain.LoadRequest;
import org.taxdome.rule.Strategies.RuleStrategy;
import org.taxdome.service.LoadHistoryService;

import java.math.BigDecimal;

/**
 * Таблица правил. Определяет порядок, конфигурацию и используемые стратегии.
 */
public enum RuleType {

    MONDAY_MODIFICATION("Double amount on Mondays", new Strategies.MondayModifier(), Status.MODIFY, FailureStatus.NONE,0),
    PRIME_ID_AMOUNT_CHECK("Prime ID max amount check", new Strategies.PrimeAmountValidator(), Status.VALIDATE, FailureStatus.DECLINED_PRIME_SANCTION_AMOUNT, 9999),
    PRIME_ID_COUNT_CHECK("Prime ID max count check", new Strategies.PrimeCountValidator(), Status.VALIDATE, FailureStatus.DECLINED_PRIME_SANCTION_DAILY, 1),
    DAILY_COUNT_CHECK("Daily max load count", new Strategies.DailyCountValidator(), Status.VALIDATE, FailureStatus.DECLINED_DAILY_COUNT, 3),
    DAILY_LIMIT_CHECK("Daily max amount limit", new Strategies.DailyAmountValidator(), Status.VALIDATE, FailureStatus.DECLINED_DAILY_LIMIT, 5000),
    WEEKLY_LIMIT_CHECK("Weekly max amount limit", new Strategies.WeeklyAmountValidator(), Status.VALIDATE, FailureStatus.DECLINED_WEEKLY_LIMIT, 20000);

    private final String description;
    private final RuleStrategy strategy;
    private final Status status;
    private final FailureStatus failureStatus;
    private final int limitValue;

    RuleType(String description, RuleStrategy strategy, Status status, FailureStatus failureStatus, int limitValue) {
        this.description = description;
        this.strategy = strategy;
        this.status = status;
        this.failureStatus = failureStatus;
        this.limitValue = limitValue;
    }

    public RuleResult execute(LoadRequest request, BigDecimal currentAmount, LoadHistoryService historyService) {
        return strategy.execute(request, currentAmount, limitValue, failureStatus, historyService);
    }

    public enum Status {
        MODIFY,
        VALIDATE
    }
}
