package org.taxdome.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.module.kotlin.KotlinModule;
import org.taxdome.domain.LoadRequest;
import org.taxdome.domain.LoadResponse;
import org.taxdome.exception.FatalProcessingException;
import org.taxdome.rule.RuleResult;
import org.taxdome.rule.RuleType;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.stream.Stream;

/**
 * Сервис обработки загрузок.
 * Выполняет чтение, валидацию через Rule Engine и запись результатов.
 */
public class LoadProcessor {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .registerModule(new KotlinModule.Builder().build());

    // Маркер для невалидных запросов. Идентификаторы -1 сигнализируют о полной ошибке парсинга.
    private static final LoadRequest INVALID_REQUEST = new LoadRequest(-1L, -1L, BigDecimal.ZERO, java.time.ZonedDateTime.now());
    private static final byte[] NEW_LINE = "\n".getBytes(StandardCharsets.UTF_8);

    private final LoadHistoryService historyService;
    private final OutputStream outputStream;

    public LoadProcessor(LoadHistoryService historyService, OutputStream outputStream) {
        this.historyService = historyService;
        this.outputStream = outputStream;
    }

    public void process(String filePath) {
        try (Stream<String> linesStream = Files.lines(Paths.get(filePath))) {

            // Мы намеренно НЕ сортируем входные данные здесь.
            // Причина: размер входного файла может превышать доступный объем оперативной памяти,
            // что делает загрузку всего файла в List для сортировки невозможной или неэффективной.
            // При потоковой обработке мы не можем "смотреть в будущее" (lookahead),
            // поэтому архитектурно предполагается, что входной файл заранее отсортирован по времени.
            linesStream
                    .map(this::readInputLine) // String -> LoadRequest (Typed)
                    .map(this::adjudicate)    // LoadRequest -> LoadResponse
                    .forEach(this::output);   // Write Result
        } catch (IOException e) {
            throw new FatalProcessingException("Critical I/O error reading file: " + filePath, e);
        }
    }

    /**
     * Парсит строку в типизированный LoadRequest.
     * При ошибке пытается восстановить ID для корректного отказа.
     */
    private LoadRequest readInputLine(String line) {
        try {
            return MAPPER.readValue(line, LoadRequest.class);
        } catch (IOException e) {
            try {
                // Fallback: пробуем прочитать ID как текст, если строгая типизация не прошла
                JsonNode rootNode = MAPPER.readTree(line);
                if (rootNode != null && rootNode.has("id") && rootNode.has("customer_id")) {
                    // Парсим как Long
                    long id = Long.parseLong(rootNode.get("id").asText());
                    long customerId = Long.parseLong(rootNode.get("customer_id").asText());

                    // Возвращаем LoadRequest с null суммой, чтобы сигнализировать adjudicate об ошибке
                    // но передать ID для формирования ответа в output.
                    return new LoadRequest(id, customerId, null, null);
                }
            } catch (Exception innerE) {
                throw new FatalProcessingException("Fatal error: Failed to parse input line and fallback failed. Line: " + line, innerE);
            }
            return INVALID_REQUEST;
        }
    }

    /**
     * Записывает ответ в поток вывода.
     */
    private void output(LoadResponse response) {
        if (response != null) {
            writeResponse(response);
        }
    }

    private void writeResponse(LoadResponse response) {
        try {
            outputStream.write(MAPPER.writeValueAsBytes(response));
            outputStream.write(NEW_LINE);
        } catch (IOException e) {
            System.err.println("Ошибка записи ответа: " + e.getMessage());
        }
    }

    /**
     * Бизнес-логика проверки транзакции.
     * Теперь работает со строгими типами без ручного парсинга.
     */
    private LoadResponse adjudicate(LoadRequest request) {
        // Если запрос полностью невалиден (не удалось даже ID извлечь) -> возвращаем технический отказ.
        // Это гарантирует, что количество строк в выводе совпадет с вводом, даже для битых строк.
        if (request == INVALID_REQUEST) {
            return new LoadResponse(request.getId(), request.getCustomerId(), false);
        }

        // Если это частично распарсенный запрос (сумма null) -> формируем отказ сразу
        if (request.getLoadAmount() == null) {
            return new LoadResponse(request.getId(), request.getCustomerId(), false);
        }

        // --- Нормальная обработка ---

        try {
            historyService.prepareForRequest(request.getTime());
        } catch (IllegalStateException e) {
            // Если порядок нарушен - это критическая ошибка для данного потока данных
            throw new FatalProcessingException("Fatal validation error: " + e.getMessage(), e);
        }

        BigDecimal effectiveAmount = request.getLoadAmount();
        boolean accepted = true;

        for (RuleType rule : RuleType.values()) {
            RuleResult result = rule.execute(request, effectiveAmount, historyService);
            effectiveAmount = result.effectiveAmount();

            if (!result.accepted()) {
                accepted = false;
                break;
            }
        }

        if (accepted) {
            historyService.updateStateOnAccept(request, effectiveAmount);
        }

        return new LoadResponse(request.getId(), request.getCustomerId(), accepted);
    }
}
