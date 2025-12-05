package org.taxdome.rule;


import org.taxdome.domain.LoadRequest;
import org.taxdome.service.LoadHistoryService;


import java.math.BigDecimal;
import java.time.DayOfWeek;

/**
 * Файл, содержащий интерфейс стратегии и их конкретные реализации.
 */
public class Strategies {

    public interface RuleStrategy {
        // currentAmount - это сумма, которая могла быть изменена предыдущими правилами (например, удвоена)
        RuleResult execute(LoadRequest request, BigDecimal currentAmount, int limitValue, FailureStatus failureStatus, LoadHistoryService history);
    }

    // --- MONDAY MODIFIER ---
    // В понедельник удваиваем "вес" транзакции для накопительных лимитов
    public static class MondayModifier implements RuleStrategy {
        @Override
        public RuleResult execute(LoadRequest request, BigDecimal currentAmount, int limitValue, FailureStatus failureStatus, LoadHistoryService history) {
            // MondayModifier сервис не нужен, он его просто игнорирует, но сигнатуру обязан соблюдать
            if (request.getTime().getDayOfWeek() == DayOfWeek.MONDAY) {
                return RuleResult.success(currentAmount.multiply(new BigDecimal("2")));
            }
            return RuleResult.success(currentAmount);
        }
    }

    // --- PRIME AMOUNT VALIDATOR ---
    // Лимит $9,999 на саму транзакцию. Проверяем request.getLoadAmount() (номинал),
    // чтобы удвоение понедельника не приводило к ложному отказу.
    public static class PrimeAmountValidator implements RuleStrategy {
        @Override
        public RuleResult execute(LoadRequest request, BigDecimal currentAmount, int limitValue, FailureStatus failureStatus, LoadHistoryService history) {
            long id = request.getId();
            if (isPrime(id)) {
                // ВАЖНО: Проверяем исходную сумму (request.getLoadAmount()), а не currentAmount
                if (request.getLoadAmount().compareTo(new BigDecimal(limitValue)) > 0) {
                    return RuleResult.failure(currentAmount, failureStatus);
                }
            }
            return RuleResult.success(currentAmount);
        }
    }
    // --- PRIME COUNT VALIDATOR ---
    // Разрешена только 1 Prime транзакция в день (независимо от суммы)
    public static class PrimeCountValidator implements RuleStrategy {
        @Override
        public RuleResult execute(LoadRequest request, BigDecimal currentAmount, int limitValue, FailureStatus failureStatus, LoadHistoryService history) {
            long id = request.getId();
            if (isPrime(id)) {
                if (history.isPrimeIdLoadToday()) {
                    return RuleResult.failure(currentAmount, failureStatus);
                }
            }
            return RuleResult.success(currentAmount);
        }
    }

    /**
     * Стратегия проверки дневного количества транзакций.
     */
    public static class DailyCountValidator implements RuleStrategy {
        @Override
        public RuleResult execute(LoadRequest request, BigDecimal currentAmount, int limitValue, FailureStatus failureStatus, LoadHistoryService history) {
            long dailyCount = history.getDailyLoadCount(request.getCustomerId(), request.getTime());

            if (dailyCount + 1 > limitValue) {
                return RuleResult.failure(currentAmount, failureStatus);
            }
            return RuleResult.success(currentAmount);
        }
    }

    /**
     * Стратегия проверки дневной суммы.
     */
    public static class DailyAmountValidator implements RuleStrategy {
        @Override
        public RuleResult execute(LoadRequest request, BigDecimal currentAmount, int limitValue, FailureStatus failureStatus, LoadHistoryService history) {
            BigDecimal dailySum = history.getDailyLoadSum(request.getCustomerId(), request.getTime());

            if (dailySum.add(currentAmount).compareTo(new BigDecimal(limitValue)) > 0) {
                return RuleResult.failure(currentAmount, failureStatus);
            }
            return RuleResult.success(currentAmount);
        }
    }

    /**
     * Стратегия проверки недельной суммы.
     */
    public static class WeeklyAmountValidator implements RuleStrategy {
        @Override
        public RuleResult execute(LoadRequest request, BigDecimal currentAmount, int limitValue, FailureStatus failureStatus, LoadHistoryService history) {
            BigDecimal weeklySum = history.getWeeklyLoadSum(request.getCustomerId(), request.getTime());

            if (weeklySum.add(currentAmount).compareTo(new BigDecimal(limitValue)) > 0) {
                return RuleResult.failure(currentAmount, failureStatus);
            }
            return RuleResult.success(currentAmount);
        }
    }

    /**
     * Проверяет, является ли число простым.
     * Перемещен сюда из LoadHistoryService, так как это часть логики стратегий.
     */
    public static boolean isPrime(long n) {
        if (n <= 1) return false;
        if (n <= 3) return true;
        if (n % 2 == 0 || n % 3 == 0) return false;
        for (long i = 5; i * i <= n; i = i + 6) {
            if (n % i == 0 || n % (i + 2) == 0) return false;
        }
        return true;
    }
}
