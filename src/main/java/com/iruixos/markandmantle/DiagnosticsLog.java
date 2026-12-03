package com.iruixos.markandmantle;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

final class DiagnosticsLog implements AutoCloseable {
    private final Logger logger;
    private final FileHandler file;

    DiagnosticsLog(Logger logger, Path dataFolder) throws IOException {
        this.logger = logger;
        Path directory = Files.createDirectories(dataFolder.resolve("logs"));
        String pattern = directory.toAbsolutePath().toString().replace("%", "%%");
        file = new FileHandler(pattern + "/diagnostics-%g.log", 2 * 1024 * 1024, 5, true);
        try {
            file.setEncoding(StandardCharsets.UTF_8.name());
            file.setFormatter(new SimpleFormatter());
            file.setLevel(Level.WARNING);
            logger.addHandler(file);
        } catch (IOException | RuntimeException failure) {
            file.close();
            throw failure;
        }
    }

    void surveyRejection(String message) {
        LogRecord record = new LogRecord(Level.WARNING, message);
        record.setLoggerName(logger.getName());
        file.publish(record);
    }

    @Override
    public void close() {
        logger.removeHandler(file);
        file.close();
    }
}
