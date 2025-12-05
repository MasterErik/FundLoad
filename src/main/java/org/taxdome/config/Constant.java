package org.taxdome.config;

import java.math.BigDecimal;

/**
 * Класс для хранения всех конфигурационных констант, используемых в приложении,
 * таких как лимиты загрузки и имя входного файла по умолчанию.
 */
public final class Constant {

    // Приватный конструктор, чтобы запретить создание экземпляров
    private Constant() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }

    // --- ЛИМИТЫ ЗАГРУЗКИ ---

    /** Максимальная сумма загрузки в день (USD). */
    public static final BigDecimal DAILY_MAX_AMOUNT = new BigDecimal("5000.00");

    /** Максимальное количество загрузок в день. */
    public static final int DAILY_MAX_COUNT = 3;

    /** Максимальная сумма загрузки за скользящие 7 дней (USD). */
    public static final BigDecimal WEEKLY_MAX_AMOUNT = new BigDecimal("20000.00");

    /** Максимальная сумма загрузки для транзакций с Prime ID (Extra Credit). */
    public static final BigDecimal PRIME_ID_MAX_AMOUNT = new BigDecimal("9999.00");

    // --- КОНФИГУРАЦИЯ ФАЙЛА ---

    /** Имя входного файла по умолчанию, если не указано в аргументах командной строки. */
    public static final String DEFAULT_INPUT_FILE = "input.txt";
}
