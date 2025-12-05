package org.taxdome.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.taxdome.domain.LoadRequest;
import org.taxdome.domain.LoadResponse;
import org.taxdome.exception.FatalProcessingException;
import org.taxdome.rule.RuleType;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LoadProcessorTest {

    private LoadProcessor processor;
    private LoadHistoryService historyService;

    @BeforeEach
    void setUp() {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        // Создаем новый сервис для каждого теста (DI)
        historyService = new LoadHistoryService();
        processor = new LoadProcessor(historyService, outputStream);
    }

    /**
     * Test for MONDAY_MODIFICATION rule
     * This rule doubles the amount if the request is made on a Monday
     */
    @Test
    @DisplayName("Rule: MondayModifier удваивает эффективную суммы в понедельник")
    void testMondayModification() {
        // Create a request with a Monday date
        ZonedDateTime mondayDate = ZonedDateTime.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        LoadRequest mondayRequest = new LoadRequest(1L, 1L, new BigDecimal("100"), mondayDate);

        // Create a request with a non-Monday date
        ZonedDateTime tuesdayDate = ZonedDateTime.now().with(TemporalAdjusters.next(DayOfWeek.TUESDAY));
        LoadRequest tuesdayRequest = new LoadRequest(2L, 1L, new BigDecimal("100"), tuesdayDate);

        // Process the requests through the rule directly
        RuleType rule = RuleType.MONDAY_MODIFICATION;

        // Monday's request should have amount doubled
        assertEquals(new BigDecimal("200"), rule.execute(mondayRequest, mondayRequest.getLoadAmount(), historyService).effectiveAmount());

        // Non-Monday request should have the same amount
        assertEquals(new BigDecimal("100"), rule.execute(tuesdayRequest, tuesdayRequest.getLoadAmount(), historyService).effectiveAmount());
    }

    /**
     * Test for PRIME_ID_AMOUNT_CHECK rule
     * This rule checks if the ID is prime and if the amount exceeds the limit (9999)
     */
    @Test
    @DisplayName("Rule: PrimeAmount проверяет лимит по номиналу (Raw Amount) и игнорирует множители")
    void testPrimeIdAmountCheck() {
        // Create a request with a prime ID and amount below limit
        LoadRequest validPrimeRequest = new LoadRequest(7L, 1L, new BigDecimal("9000"), ZonedDateTime.now());

        // Create a request with a prime ID and amount above limit
        LoadRequest invalidPrimeRequest = new LoadRequest(11L, 1L, new BigDecimal("10000"), ZonedDateTime.now());

        // Create a request with a non-prime ID and amount above limit
        LoadRequest nonPrimeRequest = new LoadRequest(4L, 1L, new BigDecimal("10000"), ZonedDateTime.now());

        // Process the requests through the rule directly
        RuleType rule = RuleType.PRIME_ID_AMOUNT_CHECK;

        // Prime ID with the amount below limit should be accepted
        assertTrue(rule.execute(validPrimeRequest, validPrimeRequest.getLoadAmount(), historyService).accepted());

        // Prime ID with the amount above limit should be rejected
        assertFalse(rule.execute(invalidPrimeRequest, invalidPrimeRequest.getLoadAmount(), historyService).accepted());

        // Non-prime ID with the amount above limit should be accepted
        assertTrue(rule.execute(nonPrimeRequest, nonPrimeRequest.getLoadAmount(), historyService).accepted());
    }

    /**
     * Test for PRIME_ID_COUNT_CHECK rule
     * This rule checks if the ID is prime and if there's already been a load for a prime ID today
     */
    @Test
    @DisplayName("Rule: PrimeCount запрещает вторую Prime транзакцию за день")
    void testPrimeIdCountCheck() {
        ZonedDateTime today = ZonedDateTime.now();

        // Create requests with prime IDs
        LoadRequest primeRequest1 = new LoadRequest(7L, 1L, new BigDecimal("100"), today);
        LoadRequest primeRequest2 = new LoadRequest(11L, 2L, new BigDecimal("100"), today);
        // Create a request with a non-prime ID
        LoadRequest nonPrimeRequest = new LoadRequest(4L, 3L, new BigDecimal("100"), today);

        // Process the requests through the rule directly
        RuleType rule = RuleType.PRIME_ID_COUNT_CHECK;

        // Init day
        historyService.prepareForRequest(today);

        // 1. First prime - Pass
        assertTrue(rule.execute(primeRequest1, primeRequest1.getLoadAmount(), historyService).accepted());
        historyService.updateStateOnAccept(primeRequest1, primeRequest1.getLoadAmount());

        // 2. Second prime - Fail
        assertFalse(rule.execute(primeRequest2, primeRequest2.getLoadAmount(), historyService).accepted());

        // 3. Non-prime - Pass
        assertTrue(rule.execute(nonPrimeRequest, nonPrimeRequest.getLoadAmount(), historyService).accepted());    }

    /**
     * Test for DAILY_COUNT_CHECK rule
     * This rule checks if the customer has exceeded the daily transaction count limit (3)
     */
    @Test
    @DisplayName("Rule: DailyCount соблюдает лимит количества транзакций в день (max 3)")
    void testDailyCountCheck() {
        ZonedDateTime today = ZonedDateTime.now();
        long customerId = 1L;

        // Create multiple requests for the same customer on the same day
        List<LoadRequest> requests = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            requests.add(new LoadRequest((long)i, customerId, new BigDecimal("100"), today));
        }

        // Process the requests through the rule directly
        RuleType rule = RuleType.DAILY_COUNT_CHECK;

        // The first 3 requests should be accepted
        for (int i = 0; i < 3; i++) {
            LoadRequest request = requests.get(i);
            assertTrue(rule.execute(request, request.getLoadAmount(), historyService).accepted());
            historyService.updateStateOnAccept(request, request.getLoadAmount());
        }

        // 4th request should be rejected (exceeds the daily limit of 3)
        LoadRequest fourthRequest = requests.get(3);
        assertFalse(rule.execute(fourthRequest, fourthRequest.getLoadAmount(), historyService).accepted());
    }

    /**
     * Test for DAILY_LIMIT_CHECK rule
     * This rule checks if the customer has exceeded the daily amount limit (5000)
     */
    @Test
    @DisplayName("Rule: DailyLimit соблюдает лимит суммы в день ($5000)")
    void testDailyLimitCheck() {
        ZonedDateTime today = ZonedDateTime.now();
        long customerId = 1L;

        // Create requests that will exceed the daily limit when combined
        LoadRequest request1 = new LoadRequest(1L, customerId, new BigDecimal("3000"), today);
        LoadRequest request2 = new LoadRequest(2L, customerId, new BigDecimal("2000"), today);
        LoadRequest request3 = new LoadRequest(3L, customerId, new BigDecimal("1000"), today); // This will exceed the limit

        // Process the requests through the rule directly
        RuleType rule = RuleType.DAILY_LIMIT_CHECK;

        // The first request should be accepted
        assertTrue(rule.execute(request1, request1.getLoadAmount(), historyService).accepted());
        historyService.updateStateOnAccept(request1, request1.getLoadAmount());

        // The second request should be accepted
        assertTrue(rule.execute(request2, request2.getLoadAmount(), historyService).accepted());
        historyService.updateStateOnAccept(request2, request2.getLoadAmount());

        // The third request should be rejected (exceeds the daily limit of 5000)
        assertFalse(rule.execute(request3, request3.getLoadAmount(), historyService).accepted());
    }

    /**
     * Test for WEEKLY_LIMIT_CHECK rule
     * This rule checks if the customer has exceeded the weekly amount limit (20000)
     */
    @Test
    @DisplayName("Rule: WeeklyLimit соблюдает лимит суммы за неделю ($20000 / 168 часов)")
    void testWeeklyLimitCheck() {
        ZonedDateTime today = ZonedDateTime.now();
        ZonedDateTime yesterday = today.minusDays(1);
        ZonedDateTime twoDaysAgo = today.minusDays(2);
        long customerId = 1L;

        // Create requests that will exceed the weekly limit when combined
        LoadRequest request1 = new LoadRequest(1L, customerId, new BigDecimal("8000"), twoDaysAgo);
        LoadRequest request2 = new LoadRequest(2L, customerId, new BigDecimal("7000"), yesterday);
        LoadRequest request3 = new LoadRequest(3L, customerId, new BigDecimal("6000"), today); // This will exceed the limit

        // Process the requests through the rule directly
        RuleType rule = RuleType.WEEKLY_LIMIT_CHECK;

        // The first request should be accepted
        assertTrue(rule.execute(request1, request1.getLoadAmount(), historyService).accepted());
        historyService.updateStateOnAccept(request1, request1.getLoadAmount());

        // The second request should be accepted
        assertTrue(rule.execute(request2, request2.getLoadAmount(), historyService).accepted());
        historyService.updateStateOnAccept(request2, request2.getLoadAmount());

        // The third request should be rejected (exceeds the weekly limit of 20000)
        assertFalse(rule.execute(request3, request3.getLoadAmount(), historyService).accepted());
    }

    /**
     * Test for a combination of rules
     * UPDATED LOGIC: Previously this test expected rejection.
     * Now, due to the fix (Raw Amount vs Effective Amount), this specific case should be ACCEPTED.
     * Scenario: Monday (x2) + Prime ID + 6000.
     * Raw: 6000 ( < 9999 Limit). Effective: 12000.
     * Result: ACCEPTED.
     */
    @Test
    @DisplayName("Integration: Monday Modifier x2 не должен ломать Prime Amount Limit (проверка коллизии)")
    void testCombinationOfRules() {
        // Create a request on Monday with a prime ID and amount that would exceed the limit after doubling
        ZonedDateTime mondayDate = ZonedDateTime.now().with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        LoadRequest request = new LoadRequest(7L, 1L, new BigDecimal("6000"), mondayDate);

        // First, apply the Monday modification rule
        RuleType mondayRule = RuleType.MONDAY_MODIFICATION;
        BigDecimal modifiedAmount = mondayRule.execute(request, request.getLoadAmount(), historyService).effectiveAmount();

        // The amount should be doubled to 12000
        assertEquals(new BigDecimal("12000"), modifiedAmount);

        // Then apply the prime ID amount check rule with the modified amount
        RuleType primeAmountRule = RuleType.PRIME_ID_AMOUNT_CHECK;

        // Validator uses request.getLoadAmount() (6000) which is < 9999.
        assertTrue(primeAmountRule.execute(request, modifiedAmount, historyService).accepted(),
                "Should be accepted because Prime Limit checks raw amount (6000), not effective (12000)");
    }

    /**
     * Test for the adjudicate method in LoadProcessor
     * This tests the full processing of a request through all rules
     */
    @Test
    @DisplayName("System: Метод adjudicate корректно обрабатывает Valid и Invalid запросы")
    void testAdjudicate() throws java.lang.reflect.InvocationTargetException, IllegalAccessException, NoSuchMethodException {
        java.lang.reflect.Method adjudicateMethod = LoadProcessor.class.getDeclaredMethod("adjudicate", LoadRequest.class);
        adjudicateMethod.setAccessible(true);

        // Create a valid request
        LoadRequest validRequest = new LoadRequest(4L, 1L, new BigDecimal("1000"), ZonedDateTime.now());

        // Invoke the adjudicate method
        LoadResponse response = (LoadResponse) adjudicateMethod.invoke(processor, validRequest);
        assertTrue(response.getAccepted());

        // Create a request that will be rejected (prime ID with amount > 9999)
        LoadRequest invalidRequest = new LoadRequest(7L, 1L, new BigDecimal("10000"), ZonedDateTime.now());

        // Invoke the adjudicate method
        response = (LoadResponse) adjudicateMethod.invoke(processor, invalidRequest);

        // The response should be rejected
        assertFalse(response.getAccepted());
    }

    @Test
    @DisplayName("Integrity: Фатальная ошибка, если время транзакции пошло вспять")
    void testTimeFlow_Backwards_ThrowsFatalException() throws Exception {
        // 1. Подготовка доступа к приватному методу adjudicate через Reflection
        java.lang.reflect.Method adjudicateMethod = LoadProcessor.class.getDeclaredMethod("adjudicate", LoadRequest.class);
        adjudicateMethod.setAccessible(true);

        ZonedDateTime timeT1 = ZonedDateTime.now();
        ZonedDateTime timeT0 = timeT1.minusMinutes(1); // Время в прошлом

        // 2. Первая транзакция (T1) - обрабатывается успешно
        LoadRequest req1 = new LoadRequest(1L, 1L, new BigDecimal("100"), timeT1);
        adjudicateMethod.invoke(processor, req1);

        // 3. Вторая транзакция (T0) - время "отскочило" назад
        LoadRequest req2 = new LoadRequest(2L, 1L, new BigDecimal("100"), timeT0);

        // Ожидаем, что метод выбросит исключение.
        // Так как мы вызываем через Reflection, реальное исключение будет внутри InvocationTargetException
        try {
            adjudicateMethod.invoke(processor, req2);
            fail("Должно быть выброшено исключение FatalProcessingException");
        } catch (java.lang.reflect.InvocationTargetException e) {
            // Проверяем, что причина ошибки именно наша FatalProcessingException
            Throwable cause = e.getCause();
            assertTrue(cause instanceof FatalProcessingException,"Ожидалось FatalProcessingException, но получено " + cause.getClass().getSimpleName());

            // Опционально: проверяем текст ошибки
            assertTrue(cause.getMessage().contains("Fatal validation error"));
        }
    }
}
