package com.ultikits.plugins.backup.service;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.time.TestTime;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config =
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.enabled", value = "false"))
class BackupAsyncTest {
    @Autowired private BackupService backups;

    @Test
    void asyncWriteCompletesBeforeCallbackAndPersistsTheMainThreadSnapshot(ServerMock server) {
        var player = server.addPlayer("AsyncOwner");
        var completed = new CompletableFuture<BackupMetadata>();
        Thread main = Thread.currentThread();
        player.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        backups.createBackupAsync(player, "MANUAL", saved -> {
            if (Thread.currentThread() != main) {
                completed.completeExceptionally(new AssertionError("Backup callback did not run on the server thread"));
            } else {
                completed.complete(saved);
            }
        });
        assertThat(completed).isNotDone();
        player.getInventory().setItem(0, new ItemStack(Material.EMERALD, 7));
        var time = new TestTime(server);
        for (int tick = 0; tick < 400 && !completed.isDone(); tick++) {
            time.advanceTicks(1);
            if (!completed.isDone()) {
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(25));
            }
        }
        assertThat(completed).isCompletedWithValueMatching(saved -> saved != null);
        BackupMetadata row = backups.getBackup(completed.join().getId());
        assertThat(backups.verifyChecksum(row)).isTrue();
        assertThat(backups.loadBackupContent(row).getInventoryItems())
            .containsExactly(new ItemStack(Material.DIAMOND, 3));
    }
}
