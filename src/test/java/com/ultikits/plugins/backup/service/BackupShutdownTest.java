package com.ultikits.plugins.backup.service;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config = {
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false"),
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "max_backups_per_player", value = "1")
})
class BackupShutdownTest {
    @Autowired private BackupService backups;

    @Test
    void shutdownDrainsInCaptureOrderBeforeReturning(ServerMock server) {
        var player = server.addPlayer("Owner");
        player.getInventory().setItem(0, new ItemStack(Material.DIAMOND));
        backups.createBackupAsync(player, "DEATH");
        var last = new ItemStack(Material.EMERALD);
        player.getInventory().setItem(0, last);
        backups.createBackupAsync(player, "QUIT");
        player.getInventory().clear();

        backups.finishWrites();

        var rows = backups.getBackups(player.getUniqueId());
        assertThat(rows).extracting(BackupMetadata::getBackupReason).containsExactly("QUIT");
        assertThat(backups.loadBackupContent(rows.getFirst()).getInventoryItems()).containsExactly(last);
    }
}
