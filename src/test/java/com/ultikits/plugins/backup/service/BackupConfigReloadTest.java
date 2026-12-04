package com.ultikits.plugins.backup.service;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.beans.BeanOverrides;
import com.ultikits.ultitools.testkit.beans.ConfigureTestBeans;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config =
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "max_backups_per_player", value = "10"))
class BackupConfigReloadTest {
    @Autowired private UltiBackup module;
    @Autowired private BackupConfig config;
    @Autowired private BackupService backups;

    @ConfigureTestBeans
    static void fixedClock(BeanOverrides beans) {
        beans.replace(UltiBackup.class, Clock.class, Clock.fixed(Instant.parse("2026-02-01T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void loweringRetentionByReloadPrunesExactlyTheOldBackupsOnTheNextWrite(ServerMock server) throws Exception {
        assertThat(backups.getConfig()).isSameAs(config);
        assertThat(config.getMaxBackupsPerPlayer()).isEqualTo(10);
        var player = server.addPlayer("Tester3");
        player.getInventory().setItem(0, new ItemStack(Material.DIAMOND));
        BackupMetadata first = backups.createBackup(player, "MANUAL");
        BackupMetadata second = backups.createBackup(player, "MANUAL");
        BackupMetadata third = backups.createBackup(player, "MANUAL");
        assertThat(backups.getBackups(player.getUniqueId())).hasSize(3).allMatch(backups::verifyChecksum);

        var configFile = Path.of(module.getResourceFolderPath(), "config/backup.yml").toFile();
        var yaml = YamlConfiguration.loadConfiguration(configFile);
        yaml.set("max_backups_per_player", 2);
        yaml.save(configFile);
        assertThat(server.dispatchCommand(server.getConsoleSender(), "ul reload UltiBackup")).isTrue();
        assertThat(backups.getConfig()).isSameAs(config);
        assertThat(config.getMaxBackupsPerPlayer()).isEqualTo(2);
        assertThat(backups.getBackups(player.getUniqueId())).hasSize(3).allMatch(backups::verifyChecksum);

        BackupMetadata fourth = backups.createBackup(player, "MANUAL");
        assertThat(backups.getBackups(player.getUniqueId())).extracting(BackupMetadata::getId)
            .containsExactly(fourth.getId(), third.getId());
        assertThat(first.getBackupFile()).doesNotExist();
        assertThat(second.getBackupFile()).doesNotExist();
        assertThat(backups.verifyChecksum(third)).isTrue();
        assertThat(backups.verifyChecksum(fourth)).isTrue();
    }
}
