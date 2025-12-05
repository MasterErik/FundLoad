package org.taxdome;

import org.taxdome.config.Constant;
import org.taxdome.service.LoadHistoryService;
import org.taxdome.service.LoadProcessor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class Main {
    public static void main(String[] args) {
        String filePath = args.length < 1 ? Constant.DEFAULT_INPUT_FILE : args[0];
        Path inputPath = Paths.get(filePath);

        if (!Files.exists(inputPath)) {
            System.err.println("Ошибка: Входной файл не найден по пути: " + inputPath.toAbsolutePath());
            return;
        }
        LoadHistoryService service = new LoadHistoryService(); // Обычный класс, не синглтон


        // Внедряем System.out как поток вывода для процессора
        LoadProcessor processor = new LoadProcessor(service, System.out);
        processor.process(filePath);
    }
}
