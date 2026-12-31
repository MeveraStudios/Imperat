package studio.mevera.imperat.bukkit.test;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/** Remembers the warnings and errors that are logged. */
final class LogRecorder extends Handler {

    private final List<LogRecord> problems = new ArrayList<>();

    static LogRecorder on(Logger logger) {
        LogRecorder recorder = new LogRecorder();
        logger.addHandler(recorder);
        return recorder;
    }

    List<LogRecord> problems() {
        return problems;
    }

    @Override
    public void publish(LogRecord record) {
        if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
            problems.add(record);
        }
    }

    @Override
    public void flush() {
    }

    @Override
    public void close() {
    }
}
