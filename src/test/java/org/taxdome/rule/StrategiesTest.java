package org.taxdome.rule;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.taxdome.domain.CustomerLoadHistory;
import org.taxdome.domain.LoadRequest;
import org.taxdome.service.LoadHistoryService;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class StrategiesTest {

    private LoadHistoryService history;

    @BeforeEach
    void setUp() throws Exception {
        history = new LoadHistoryService();

        // 2. Сброс флага primeIdLoadToday
        Field primeField = LoadHistoryService.class.getDeclaredField("primeIdLoadToday");
        primeField.setAccessible(true);
        primeField.setBoolean(history, false);

        // 3. Сброс lastProcessedDay
//        Field dateField = LoadHistoryService.class.getDeclaredField("lastProcessedDay");
//        dateField.setAccessible(true);
//        dateField.set(history, null);
    }

    // --- MONDAY MODIFIER TESTS ---

    @Test
    @DisplayName("MondayModifier: Удваивает сумму, если день - понедельник")
    void testMondayModifier_Positive() {
        Strategies.MondayModifier strategy = new Strategies.MondayModifier();
        // 2023-12-04 - это Понедельник
        LoadRequest request = createRequest(1L, "100.00", "2023-12-04T10:00:00Z");

        RuleResult result = strategy.execute(request, request.getLoadAmount(), 0, FailureStatus.NONE, history);

        assertEquals(FailureStatus.NONE, result.failureStatus());
        assertEquals(new BigDecimal("200.00"), result.effectiveAmount());
    }

    @Test
    @DisplayName("MondayModifier: НЕ меняет сумму в другие дни")
    void testMondayModifier_Negative() {
        Strategies.MondayModifier strategy = new Strategies.MondayModifier();
        // 2023-12-05 - это Вторник
        LoadRequest request = createRequest(1L, "100.00", "2023-12-05T10:00:00Z");

        RuleResult result = strategy.execute(request, request.getLoadAmount(), 0, FailureStatus.NONE, history);

        assertEquals(FailureStatus.NONE, result.failureStatus());
        assertEquals(new BigDecimal("100.00"), result.effectiveAmount());
    }

    // --- PRIME AMOUNT VALIDATOR TESTS ---

    @Test
    @DisplayName("PrimeAmount: Отклоняет, если ID простое число и сумма > лимита")
    void testPrimeAmount_Negative() {
        Strategies.PrimeAmountValidator strategy = new Strategies.PrimeAmountValidator();
        // 7 - простое число. Лимит ставим 100. Сумма 150.
        LoadRequest request = createRequest(7L, "150.00", "2023-01-01T10:00:00Z");

        RuleResult result = strategy.execute(request, request.getLoadAmount(), 100, FailureStatus.DECLINED_PRIME_SANCTION_AMOUNT, history);

        assertEquals(FailureStatus.DECLINED_PRIME_SANCTION_AMOUNT, result.failureStatus());
    }

    @Test
    @DisplayName("PrimeAmount: Принимает, если ID простое число, но сумма <= лимита")
    void testPrimeAmount_Positive_WithinLimit() {
        Strategies.PrimeAmountValidator strategy = new Strategies.PrimeAmountValidator();
        LoadRequest request = createRequest(7L, "50.00", "2023-01-01T10:00:00Z");

        RuleResult result = strategy.execute(request, request.getLoadAmount(), 100, FailureStatus.NONE, history);

        assertEquals(FailureStatus.NONE, result.failureStatus());
    }

    @Test
    @DisplayName("PrimeAmount: Принимает любую сумму, если ID НЕ простое число")
    void testPrimeAmount_Positive_NotPrime() {
        Strategies.PrimeAmountValidator strategy = new Strategies.PrimeAmountValidator();
        // 4 - не простое число. Сумма 500 (больше лимита 100).
        LoadRequest request = createRequest(4L, "500.00", "2023-01-01T10:00:00Z");

        RuleResult result = strategy.execute(request, request.getLoadAmount(), 100, FailureStatus.NONE, history);

        assertEquals(FailureStatus.NONE, result.failureStatus());
    }

    // --- PRIME COUNT VALIDATOR TESTS ---

    @Test
    @DisplayName("PrimeCount: Отклоняет вторую Prime загрузку за день")
    void testPrimeCount_Negative() {
        Strategies.PrimeCountValidator strategy = new Strategies.PrimeCountValidator();

        // 1. Симулируем успешную Prime загрузку в истории
        LoadRequest prevRequest = createRequest(5L, "10.00", "2023-01-01T09:00:00Z");
        history.updateStateOnAccept(prevRequest, prevRequest.getLoadAmount());

        // 2. Пытаемся загрузить еще одну Prime (ID=7)
        LoadRequest newRequest = createRequest(7L, "10.00", "2023-01-01T10:00:00Z");

        RuleResult result = strategy.execute(newRequest, newRequest.getLoadAmount(), 1, FailureStatus.DECLINED_PRIME_SANCTION_DAILY, history);

        assertEquals(FailureStatus.DECLINED_PRIME_SANCTION_DAILY, result.failureStatus());
    }

    // --- DAILY COUNT VALIDATOR TESTS ---
    @Test
    @DisplayName("PrimeCount: Принимает, если ID простое, но загрузок сегодня еще не было")
    void testPrimeCount_Positive() {
        Strategies.PrimeCountValidator strategy = new Strategies.PrimeCountValidator();
        LoadRequest request = createRequest(5L, "50.00", "2023-01-01T10:00:00Z");

        RuleResult result = strategy.execute(request, request.getLoadAmount(), 1, FailureStatus.NONE, history);

        assertEquals(FailureStatus.NONE, result.failureStatus());
    }

    @Test
    @DisplayName("DailyCount: Отклоняет, если количество транзакций за день превысит лимит")
    void testDailyCount_Negative() {
        long customerId = 123L;
        // Важно: добавляем в хронологическом порядке, так как сервис теперь проверяет сортировку!
        // Добавляем 3 истории за этот день (последовательно по времени)
        addHistory(customerId, "10.00", "2023-01-01T08:00:00Z");
        addHistory(customerId, "10.00", "2023-01-01T09:00:00Z");
        addHistory(customerId, "10.00", "2023-01-01T10:00:00Z");

        Strategies.DailyCountValidator strategy = new Strategies.DailyCountValidator();
        LoadRequest request = createRequest(1L, customerId, "10.00", "2023-01-01T12:00:00Z");

        // Лимит 3. Сейчас будет 4-я.
        RuleResult result = strategy.execute(request, request.getLoadAmount(), 3, FailureStatus.DECLINED_DAILY_COUNT, history);

        assertEquals(FailureStatus.DECLINED_DAILY_COUNT, result.failureStatus());
    }

    @Test
    @DisplayName("DailyCount: Принимает, если лимит не превышен")
    void testDailyCount_Positive() {
        long customerId = 123L;
        addHistory(customerId, "10.00", "2023-01-01T08:00:00Z");

        Strategies.DailyCountValidator strategy = new Strategies.DailyCountValidator();
        LoadRequest request = createRequest(1L, customerId, "10.00", "2023-01-01T12:00:00Z");

        // Лимит 3. Это будет 2-я.
        RuleResult result = strategy.execute(request, request.getLoadAmount(), 3, FailureStatus.NONE, history);

        assertEquals(FailureStatus.NONE, result.failureStatus());
    }

    // Проверяем важный нюанс бизнес-логики: Calendar Day vs Rolling Window (Календарный день против Скользящего окна)
    @Test
    @DisplayName("DailyCount: Игнорирует транзакции за прошлые дни")
    void testDailyCount_IgnoreYesterday() {
        long customerId = 123L;
        // 3 транзакции ВЧЕРА
        addHistory(customerId, "10.00", "2022-12-31T23:00:00Z");
        addHistory(customerId, "10.00", "2022-12-31T23:30:00Z");
        addHistory(customerId, "10.00", "2022-12-31T23:59:59Z");

        Strategies.DailyCountValidator strategy = new Strategies.DailyCountValidator();
        LoadRequest request = createRequest(1L, customerId, "10.00", "2023-01-01T12:00:00Z");

        history.prepareForRequest(request.getTime());
        // Лимит 3. Сегодня это 1-я.
        RuleResult result = strategy.execute(request, request.getLoadAmount(), 3, FailureStatus.NONE, history);

        assertEquals(FailureStatus.NONE, result.failureStatus());
    }

    // --- DAILY AMOUNT VALIDATOR TESTS ---

    @Test
    @DisplayName("DailyAmount: Отклоняет, если сумма за день превысит лимит")
    void testDailyAmount_Negative() {
        long customerId = 555L;
        // Уже загружено 4000
        addHistory(customerId, "4000.00", "2023-01-01T08:00:00Z");

        Strategies.DailyAmountValidator strategy = new Strategies.DailyAmountValidator();
        // Пытаемся загрузить 1001. Итого 5001 > 5000.
        LoadRequest request = createRequest(1L, customerId, "1001.00", "2023-01-01T12:00:00Z");

        RuleResult result = strategy.execute(request, request.getLoadAmount(), 5000, FailureStatus.DECLINED_DAILY_LIMIT, history);

        assertEquals(FailureStatus.DECLINED_DAILY_LIMIT, result.failureStatus());
    }

    @Test
    @DisplayName("DailyAmount: Принимает граничное значение")
    void testDailyAmount_Boundary() {
        long customerId = 555L;
        addHistory(customerId, "4000.00", "2023-01-01T08:00:00Z");

        Strategies.DailyAmountValidator strategy = new Strategies.DailyAmountValidator();
        // Пытаемся загрузить 1000. Итого 5000 == 5000.
        LoadRequest request = createRequest(1L, customerId, "1000.00", "2023-01-01T12:00:00Z");

        RuleResult result = strategy.execute(request, request.getLoadAmount(), 5000, FailureStatus.NONE, history);

        assertEquals(FailureStatus.NONE, result.failureStatus());
    }

    // --- WEEKLY AMOUNT VALIDATOR TESTS ---

    @Test
    @DisplayName("WeeklyAmount: Отклоняет, если сумма за 7 дней превысит лимит")
    void testWeeklyAmount_Negative() {
        long customerId = 777L;
        // 5 дней назад было загружено 15000
        addHistory(customerId, "15000.00", "2023-01-05T08:00:00Z");

        Strategies.WeeklyAmountValidator strategy = new Strategies.WeeklyAmountValidator();
        // Сейчас 10-е число. 5-е число входит в окно недели.
        // Пытаемся загрузить 6000. Итого 21000 > 20000.
        LoadRequest request = createRequest(1L, customerId, "6000.00", "2023-01-10T12:00:00Z");

        RuleResult result = strategy.execute(request, request.getLoadAmount(), 20000, FailureStatus.DECLINED_WEEKLY_LIMIT, history);

        assertEquals(FailureStatus.DECLINED_WEEKLY_LIMIT, result.failureStatus());
    }

    @Test
    @DisplayName("WeeklyAmount: Игнорирует транзакции старше 7 дней")
    void testWeeklyAmount_IgnoreOld() {
        long customerId = 777L;
        // 8 дней назад было загружено 15000
        addHistory(customerId, "15000.00", "2023-01-01T08:00:00Z");

        Strategies.WeeklyAmountValidator strategy = new Strategies.WeeklyAmountValidator();
        // Сейчас 9-е число. 1-е число вышло из окна (9 - 7 = 2).
        LoadRequest request = createRequest(1L, customerId, "6000.00", "2023-01-09T12:00:00Z");

        // Итого в окне только 6000 < 20000.
        RuleResult result = strategy.execute(request, request.getLoadAmount(), 20000, FailureStatus.NONE, history);

        assertEquals(FailureStatus.NONE, result.failureStatus());
    }

    // --- HELPER METHODS ---

    private LoadRequest createRequest(Long id, String amount, String timeIso) {
        return createRequest(id, 100L, amount, timeIso);
    }

    private LoadRequest createRequest(Long id, Long customerId, String amount, String timeIso) {
        return new LoadRequest(
                id,
                customerId,
                new BigDecimal(amount),
                ZonedDateTime.parse(timeIso)
        );
    }

    private void addHistory(Long customerId, String amount, String timeIso) {
        // Используем публичный API сервиса вместо рефлексии
        LoadRequest request = createRequest(1L, customerId, amount, timeIso);
        history.prepareForRequest(request.getTime());
        history.updateStateOnAccept(request, request.getLoadAmount());
    }
}
