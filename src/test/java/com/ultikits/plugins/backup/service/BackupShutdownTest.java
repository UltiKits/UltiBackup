package com.ultikits.plugins.backup.service;

import com.ultikits.plugins.backup.BackupTestLog;
import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.ultitools.UltiTools;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.beans.BeanOverrides;
import com.ultikits.ultitools.testkit.beans.ConfigureTestBeans;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config = {
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false"),
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "max_backups_per_player", value = "1")
})
class BackupShutdownTest {
    @Autowired private BackupService backups;

    @Autowired private UltiBackup module;

    @ConfigureTestBeans
    static void clock(BeanOverrides beans) {
        beans.replace(UltiBackup.class, Clock.class, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    }

    @Test
    void shutdownDrainsInCaptureOrderBeforeReturning(ServerMock server) throws Exception {
        var player = server.addPlayer("Owner");
        var writer = StorageFault.writer(backups);
        var inserting = new CountDownLatch(1);
        var uncaught = new AtomicReference<Throwable>();
        var worker = new AtomicReference<Thread>();
        var committed = new ArrayList<String>();
        var last = new ItemStack(Material.EMERALD);
        try (var log = new BackupTestLog(); var fault = new StorageFault(backups, (actual, method, args) -> {
            if (!method.getName().equals("insert")) {
                return StorageFault.run(actual, method, args);
            }
            // Hold the first insert until the framework actually starts draining the queue.
            worker.compareAndSet(null, Thread.currentThread());
            Thread.currentThread().setUncaughtExceptionHandler((thread, error) -> uncaught.set(error));
            inserting.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!writer.isShutdown() && System.nanoTime() < deadline) {
                Thread.sleep(1);
            }
            Object result = StorageFault.run(actual, method, args);
            committed.add(((BackupMetadata) args[0]).getBackupReason());
            return result;
        })) {
            player.getInventory().setItem(0, new ItemStack(Material.DIAMOND));
            backups.createBackupAsync(player, "DEATH");
            assertThat(inserting.await(5, TimeUnit.SECONDS)).isTrue();
            backups.createBackupAsync(player, "MANUAL", ignored -> {});
            player.getInventory().setItem(0, last);
            backups.createBackupAsync(player, "QUIT");
            player.getInventory().clear();

            UltiTools.getInstance().getPluginManager().unregister(module);
            assertThat(writer.isTerminated()).isTrue();
            worker.get().join(5000);
            assertThat(uncaught.get()).isNull();
            assertThat(committed).containsExactly("DEATH", "MANUAL", "QUIT");
            assertThat(log.messages(Level.INFO)).hasSize(3).allSatisfy(line ->
                assertThat(line).contains("Owner", "backups/", ".yml"));
        }

        var rows = backups.getBackups(player.getUniqueId());
        assertThat(rows).extracting(BackupMetadata::getBackupReason).containsExactly("QUIT");
        assertThat(backups.loadBackupContent(rows.getFirst()).getInventoryItems()).containsExactly(last);
    }
}
