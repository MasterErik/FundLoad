package org.taxdome.service;

import org.taxdome.domain.CustomerLoadHistory;
import org.taxdome.domain.LoadRequest;
import org.taxdome.rule.Strategies;

import java.math.BigDecimal;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

public class LoadHistoryService {

    // Хранилище истории
    private final Map<Long, List<CustomerLoadHistory>> customerHistory = new HashMap<>();

    // Состояние для Prime ID и проверки сортировки
    private boolean primeIdLoadToday = false;
    // Храним время в UTC для гарантии порядка
    private ZonedDateTime lastProcessedTimeUtc = null;

    // Для очистки памяти
    private ZonedDateTime lastCleanupTimeUtc = null;
    private static final int HISTORY_RETENTION_DAYS = 8;


    public boolean isPrimeIdLoadToday() {
        return primeIdLoadToday;
    }

    /**
     * Вызывается перед обработкой каждого запроса.
     * Гарантирует хронологический порядок и сбрасывает дневные флаги.
     */
    public void prepareForRequest(ZonedDateTime requestTime) {
        // 4. Приводим все к UTC
        ZonedDateTime currentUtc = requestTime.withZoneSameInstant(ZoneOffset.UTC);

        // 2. Проверка сортировки: если время пошло вспять - ошибка
        if (lastProcessedTimeUtc != null && currentUtc.isBefore(lastProcessedTimeUtc)) {
            throw new IllegalStateException("Input data is not sorted! " +
                    "Current: " + currentUtc + ", Last: " + lastProcessedTimeUtc);
        }

        // Сброс флага Prime, если наступил новый день (по UTC)
        if (lastProcessedTimeUtc == null ||
                !currentUtc.toLocalDate().equals(lastProcessedTimeUtc.toLocalDate())) {
            primeIdLoadToday = false;
        }
    }

    public void updateStateOnAccept(LoadRequest request, BigDecimal effectiveAmount) {
        ZonedDateTime currentUtc = request.getTime().withZoneSameInstant(ZoneOffset.UTC);

        // Обновляем флаг Prime
        if (Strategies.isPrime(request.getId())) {
            primeIdLoadToday = true;
        }

        // Обновляем глобальное время
        lastProcessedTimeUtc = currentUtc;

        // Добавляем запись в историю
        List<CustomerLoadHistory> history = customerHistory.computeIfAbsent(request.getCustomerId(), k -> new ArrayList<>());
        history.add(new CustomerLoadHistory(currentUtc, effectiveAmount));

        // 5. Очистка памяти (Memory Management)
        cleanupOldHistoryIfNeeded(currentUtc);
    }

    /**
     * Удаляет записи старше 8 дней.
     * Срабатывает не чаще, чем раз в день (виртуальный), чтобы не нагружать CPU.
     */
    private void cleanupOldHistoryIfNeeded(ZonedDateTime currentUtc) {
        // Если это первый запуск или наступил новый день с момента последней очистки
        if (lastCleanupTimeUtc == null ||
                currentUtc.toLocalDate().isAfter(lastCleanupTimeUtc.toLocalDate())) {

            ZonedDateTime retentionThreshold = currentUtc.minusDays(HISTORY_RETENTION_DAYS);

            // Проходим по всем клиентам и удаляем старые записи
            // Используем итератор для безопасного удаления
            customerHistory.values().forEach(list ->
                    list.removeIf(record -> record.getTime().isBefore(retentionThreshold))
            );

            // Если у клиента пустая история, можно удалить и ключ (опционально)
            customerHistory.entrySet().removeIf(entry -> entry.getValue().isEmpty());

            lastCleanupTimeUtc = currentUtc;
            // System.out.println("DEBUG: Memory cleanup performed at " + currentUtc);
        }
    }

    // Методы для получения сумм (с учетом UTC и 168 часов)

    public long getDailyLoadCount(Long customerId, ZonedDateTime currentTime) {
        ZonedDateTime currentUtc = currentTime.withZoneSameInstant(ZoneOffset.UTC);
        ZonedDateTime startOfDay = currentUtc.toLocalDate().atStartOfDay(ZoneOffset.UTC);

        return getHistory(customerId).stream()
                .filter(load -> !load.getTime().isBefore(startOfDay))
                .count();
    }

    public BigDecimal getDailyLoadSum(Long customerId, ZonedDateTime currentTime) {
        ZonedDateTime currentUtc = currentTime.withZoneSameInstant(ZoneOffset.UTC);
        ZonedDateTime startOfDay = currentUtc.toLocalDate().atStartOfDay(ZoneOffset.UTC);

        return getHistory(customerId).stream()
                .filter(load -> !load.getTime().isBefore(startOfDay))
                .map(CustomerLoadHistory::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal getWeeklyLoadSum(Long customerId, ZonedDateTime currentTime) {
        ZonedDateTime currentUtc = currentTime.withZoneSameInstant(ZoneOffset.UTC);
        // 5. Комментарий: это скользящее окно 168 часов (7 * 24)
        ZonedDateTime weekAgoWindow = currentUtc.minus(7, ChronoUnit.DAYS);

        return getHistory(customerId).stream()
                .filter(load -> load.getTime().isAfter(weekAgoWindow))
                .map(CustomerLoadHistory::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private List<CustomerLoadHistory> getHistory(Long customerId) {
        return customerHistory.getOrDefault(customerId, Collections.emptyList());
    }
}
