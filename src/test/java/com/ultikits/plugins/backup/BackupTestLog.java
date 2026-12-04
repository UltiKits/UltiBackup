package com.ultikits.plugins.backup;

import org.bukkit.Bukkit;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

public final class BackupTestLog extends Handler implements AutoCloseable {
    private static final String PREFIX = "[UltiBackup] ";
    private final Logger logger = Bukkit.getPluginManager().getPlugin("UltiTools").getLogger();
    private final List<LogRecord> records = new CopyOnWriteArrayList<>();

    public BackupTestLog() {
        logger.addHandler(this);
    }

    @Override
    public void publish(LogRecord record) {
        if (record.getMessage().startsWith(PREFIX)) {
            records.add(record);
        }
    }

    public List<LogRecord> records(Level level) {
        return records.stream().filter(record -> record.getLevel().equals(level)).toList();
    }

    public List<String> messages(Level level) {
        return records(level).stream().map(record -> record.getMessage().substring(PREFIX.length())).toList();
    }

    @Override
    public void flush() {
    }

    @Override
    public void close() {
        logger.removeHandler(this);
    }
}
