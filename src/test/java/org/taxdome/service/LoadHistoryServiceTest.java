package org.taxdome.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.taxdome.domain.LoadRequest;

import java.math.BigDecimal;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.*;

class LoadHistoryServiceTest {

    private LoadHistoryService service;

    @BeforeEach
    void setUp() {
        service = new LoadHistoryService();
    }

    // --- INTEGRITY & TIME ORDER TESTS ---

    @Test
    @DisplayName("prepareForRequest: Успешно принимает транзакции в хронологическом порядке")
    void testPrepare_ChronologicalOrder_Success() {
        ZonedDateTime t1 = ZonedDateTime.now();
        ZonedDateTime t2 = t1.plusSeconds(1);

        assertDoesNotThrow(() -> service.prepareForRequest(t1));
        // Симулируем принятие, чтобы обновить внутреннее время сервиса
        service.updateStateOnAccept(createRequest(1L, 100L, "10", t1), BigDecimal.TEN);

        assertDoesNotThrow(() -> service.prepareForRequest(t2));
    }

    @Test
    @DisplayName("prepareForRequest: Выбрасывает ошибку, если время пошло вспять")
    void testPrepare_BackwardsTime_ThrowsException() {
        ZonedDateTime t1 = ZonedDateTime.now();
        ZonedDateTime t2_past = t1.minusSeconds(1);

        service.prepareForRequest(t1);
        service.updateStateOnAccept(createRequest(1L, 100L, "10", t1), BigDecimal.TEN);

        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> {
            service.prepareForRequest(t2_past);
        });

        assertTrue(ex.getMessage().contains("Input data is not sorted"));
    }

    @Test
    @DisplayName("prepareForRequest: Сбрасывает флаг PrimeId при смене суток")
    void testPrepare_ResetsPrimeFlagOnNewDay() {
        ZonedDateTime day1 = ZonedDateTime.now();
        ZonedDateTime day2 = day1.plusDays(1);

        // 1. День 1: загружаем Prime ID (7)
        LoadRequest req1 = createRequest(7L, 100L, "100", day1);
        service.prepareForRequest(day1);
        service.updateStateOnAccept(req1, req1.getLoadAmount());

        assertTrue(service.isPrimeIdLoadToday(), "Флаг должен быть TRUE после загрузки Prime ID");

        // 2. День 2: вызываем prepareForRequest
        service.prepareForRequest(day2);

        assertFalse(service.isPrimeIdLoadToday(), "Флаг должен сброситься (FALSE) при переходе на новый день");
    }

    // --- AGGREGATION TESTS (SUM & COUNT) ---

    @Test
    @DisplayName("getDailyLoadSum: Считает сумму только за текущий календарный день (UTC)")
    void testDailySum() {
        ZonedDateTime today = ZonedDateTime.now();
        ZonedDateTime yesterday = today.minusDays(1).minusMinutes(1); // Точно вчера
        long customerId = 555L;

        // ИСПРАВЛЕНО: Добавляем строго в хронологическом порядке (сначала старое)
        addHistory(customerId, "1000.00", yesterday);
        addHistory(customerId, "500.00", today);

        BigDecimal sum = service.getDailyLoadSum(customerId, today);

        // Ожидаем только 500, так как 1000 была вчера
        assertEquals(new BigDecimal("500.00"), sum);
    }

    @Test
    @DisplayName("getDailyLoadCount: Считает количество только за текущий календарный день")
    void testDailyCount() {
        ZonedDateTime today = ZonedDateTime.now();
        long customerId = 555L;

        // ИСПРАВЛЕНО: Сначала добавляем "Вчера", потом "Сегодня"
        // Иначе сработает защита от несортированных данных
        addHistory(customerId, "10.00", today.minusDays(1)); // Вчера
        addHistory(customerId, "10.00", today.minusHours(2)); // Сегодня (раньше)
        addHistory(customerId, "10.00", today.minusHours(1)); // Сегодня (позже)

        long count = service.getDailyLoadCount(customerId, today);

        assertEquals(2, count, "Должно быть 2 транзакции за сегодня (вчерашняя игнорируется)");
    }

    @Test
    @DisplayName("getWeeklyLoadSum: Считает сумму за скользящее окно 7 дней (168 часов)")
    void testWeeklySum_RollingWindow() {
        ZonedDateTime now = ZonedDateTime.now();
        long customerId = 777L;

        // Порядок: T-8 -> T-6 -> T-0. Хронология соблюдена.

        // 1. Транзакция 8 дней назад (должна игнорироваться)
        addHistory(customerId, "1000.00", now.minusDays(8));

        // 2. Транзакция 6 дней назад (должна учитываться)
        addHistory(customerId, "2000.00", now.minusDays(6));

        // 3. Транзакция сегодня (должна учитываться)
        addHistory(customerId, "3000.00", now);

        BigDecimal weeklySum = service.getWeeklyLoadSum(customerId, now);

        // 2000 + 3000 = 5000
        assertEquals(new BigDecimal("5000.00"), weeklySum);
    }

    // --- MEMORY CLEANUP TESTS ---

    @Test
    @DisplayName("Memory Cleanup: Удаляет старые записи при переходе через порог 8 дней")
    void testCleanupOldHistory() {
        ZonedDateTime day1 = ZonedDateTime.now();
        ZonedDateTime day10 = day1.plusDays(9); // Спустя 9 дней
        long customerId = 999L;

        // 1. Добавляем "древнюю" запись в День 1 (100.00)
        LoadRequest oldReq = createRequest(1L, customerId, "100.00", day1);
        service.prepareForRequest(day1);
        service.updateStateOnAccept(oldReq, oldReq.getLoadAmount());

        // 2. Перемещаемся в День 10 (50.00)
        // Это должно триггернуть очистку: порог = Day 10 - 8 = Day 2.
        // Day 1 < Day 2 -> запись Day 1 удаляется.
        LoadRequest newReq = createRequest(2L, customerId, "50.00", day10);
        service.prepareForRequest(day10);
        service.updateStateOnAccept(newReq, newReq.getLoadAmount());

        // 3. Проверяем результат.
        // Запрашиваем WeeklySum на "День 7".
        // Окно "неделя назад" от Дня 7 захватывает День 1.
        // Окно "вперед" (так работает фильтр) захватывает День 10.
        // Если Day 1 НЕ удален: сумма = 100 + 50 = 150.
        // Если Day 1 УДАЛЕН: сумма = 50.

        BigDecimal checkSum = service.getWeeklyLoadSum(customerId, day1.plusDays(6));

        assertEquals(new BigDecimal("50.00"), checkSum,
                "Старая запись (100.00) должна быть удалена, осталась только новая (50.00)");
    }

    // --- HELPER METHODS ---

    private LoadRequest createRequest(Long id, Long customerId, String amount, ZonedDateTime time) {
        return new LoadRequest(id, customerId, new BigDecimal(amount), time);
    }

    private void addHistory(Long customerId, String amount, ZonedDateTime time) {
        service.prepareForRequest(time);
        service.updateStateOnAccept(
                createRequest(1L, customerId, amount, time),
                new BigDecimal(amount)
        );
    }

    @Test
    @DisplayName("Integrity: Фатальная ошибка, если указать время прошлой транзакции в будущем")
    void testUnsortedInputThrowsException() {
        ZonedDateTime now = ZonedDateTime.now();
        ZonedDateTime past = now.minusHours(1);

        // 1. OK
        service.prepareForRequest(now);
        service.updateStateOnAccept(new LoadRequest(1L, 1L, BigDecimal.TEN, now), BigDecimal.TEN);

        // 2. Fatal Error (Back to past)
        assertThrows(IllegalStateException.class, () -> {
            service.prepareForRequest(past);
        });
    }
}
