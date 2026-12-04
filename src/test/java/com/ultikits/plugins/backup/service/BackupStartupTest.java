package com.ultikits.plugins.backup.service;

import com.ultikits.plugins.backup.BackupTestLog;
import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Level;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config =
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.interval", value = "60"))
class BackupStartupTest {
    @Autowired private BackupService backups;
    @Autowired private UltiBackup module;

    @Test
    void startupWarnsAboutLegacyMinutesWithoutSavingConfiguration() throws Exception {
        Path config = Path.of(module.getResourceFolderPath(), "config/backup.yml");
        var before = Files.readAllBytes(config);
        assertThat(backups.getConfig().getAutoBackupInterval()).isEqualTo(60);
        assertThat(backups.getConfig().getAutoBackupIntervalSeconds()).isEqualTo(1800);
        try (var log = new BackupTestLog()) {
            backups.init();
            assertThat(log.messages(Level.WARNING)).singleElement().asString()
                .contains("auto_backup.interval", "auto_backup.interval_seconds", "60");
        }
        assertThat(config).hasBinaryContent(before);
    }
}
