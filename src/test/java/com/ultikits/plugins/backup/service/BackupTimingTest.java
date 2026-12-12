package com.ultikits.plugins.backup.service;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Scheduled;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.beans.BeanOverrides;
import com.ultikits.ultitools.testkit.beans.ConfigureTestBeans;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.time.TestTime;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config = {
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.interval_seconds", value = "1"),
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false")
})
class BackupTimingTest {
    private static final Instant CAPTURE_TIME = Instant.parse("2026-01-02T03:04:05Z");

    @Autowired private BackupService backups;
    @Autowired private BackupConfig config;

    @ConfigureTestBeans
    static void replaceClock(BeanOverrides beans) {
        beans.replace(UltiBackup.class, Clock.class, Clock.fixed(CAPTURE_TIME, ZoneOffset.UTC));
    }

    @BeforeEach
    void resetRetentionLimit() {
        config.setMaxBackupsPerPlayer(10);
    }

    @Test
    void firstBackupRunsAtTheConfiguredTickAndWritesTheClockTime(ServerMock server) throws Exception {
        var player = server.addPlayer("BackupOwner");
        player.setOp(true);
        var ticks = new TestTime(server);
        var schedule = BackupService.class.getMethod("autoBackupIfEnabled").getAnnotation(Scheduled.class);

        ticks.advanceTicksFor(19, schedule);
        assertThat(backups.getBackups(player.getUniqueId())).isEmpty();
        player.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        ticks.advanceTicksFor(1, schedule);
        StorageFault.awaitWrites(backups);
        BackupMetadata saved = backups.getBackups(player.getUniqueId()).getFirst();
        assertThat(saved.getBackupReason()).isEqualTo("AUTO");
        assertThat(saved.getBackupTime()).isEqualTo(CAPTURE_TIME.toEpochMilli());
        assertThat(backups.verifyChecksum(saved)).isTrue();
        assertThat(backups.loadBackupContent(saved).getInventoryItems())
            .containsExactly(new ItemStack(Material.DIAMOND, 3));

        config.setAutoBackupEnabled(false);
        ticks.advanceTicksFor(20, schedule);
        assertThat(backups.getBackups(player.getUniqueId())).extracting(BackupMetadata::getId)
            .containsExactly(saved.getId());
    }

    @Test
    void aSecondBackupAtTheSameInstantDoesNotOverwriteTheFirst(ServerMock server) {
        var player = server.addPlayer("SameTickOwner");
        player.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        BackupMetadata first = backups.createBackup(player, "MANUAL");
        assertThat(first).isNotNull();
        assertThat(backups.verifyChecksum(first)).isTrue();
        assertThat(backups.loadBackupContent(first).getInventoryItems())
            .containsExactly(new ItemStack(Material.DIAMOND, 3));

        player.getInventory().setItem(0, new ItemStack(Material.EMERALD, 7));
        BackupMetadata second = backups.createBackup(player, "AUTO");
        assertThat(second).isNotNull();
        assertThat(backups.verifyChecksum(second)).isTrue();
        assertThat(backups.loadBackupContent(second).getInventoryItems())
            .containsExactly(new ItemStack(Material.EMERALD, 7));
        assertThat(backups.verifyChecksum(first)).as("the first backup still verifies after the second write").isTrue();
        assertThat(backups.loadBackupContent(first).getInventoryItems())
            .containsExactly(new ItemStack(Material.DIAMOND, 3));
    }

    @Test
    void retentionAtTheSameInstantDeletesOnlyOlderSnapshots(ServerMock server) {
        config.setMaxBackupsPerPlayer(1);
        var owner = server.addPlayer("BackupOwner");
        var other = server.addPlayer("OtherOwner");
        other.getInventory().setItem(0, new ItemStack(Material.GOLD_INGOT, 2));
        BackupMetadata unrelated = backups.createBackup(other, "MANUAL");
        owner.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        BackupMetadata first = backups.createBackup(owner, "MANUAL");
        owner.getInventory().setItem(0, new ItemStack(Material.EMERALD, 7));
        BackupMetadata second = backups.createBackup(owner, "AUTO");

        assertThat(backups.getBackups(owner.getUniqueId())).extracting(BackupMetadata::getId)
            .containsExactly(second.getId());
        assertThat(first.getBackupFile()).doesNotExist();
        assertThat(second.getBackupFile()).isFile();
        assertThat(backups.verifyChecksum(second)).isTrue();

        owner.getInventory().setItem(0, new ItemStack(Material.IRON_INGOT, 9));
        BackupMetadata third = backups.createBackup(owner, "DEATH");
        BackupMetadata retained = backups.getBackups(owner.getUniqueId()).getFirst();
        assertThat(retained.getId()).isEqualTo(third.getId());
        assertThat(retained.getBackupTime()).isEqualTo(CAPTURE_TIME.toEpochMilli());
        assertThat(second.getBackupFile()).doesNotExist();
        assertThat(backups.verifyChecksum(retained)).isTrue();
        assertThat(backups.loadBackupContent(retained).getInventoryItems())
            .containsExactly(new ItemStack(Material.IRON_INGOT, 9));
        assertThat(backups.getBackups(other.getUniqueId())).extracting(BackupMetadata::getId)
            .containsExactly(unrelated.getId());
        assertThat(backups.verifyChecksum(unrelated)).isTrue();
    }

    @Test
    void overlappingSameInstantWritesCommitInFileCreationOrderBeforePruning(ServerMock server) throws Exception {
        config.setMaxBackupsPerPlayer(1);
        var owner = server.addPlayer("ConcurrentOwner");
        owner.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        var older = backups.snapshot(owner, "MANUAL");
        owner.getInventory().setItem(0, new ItemStack(Material.EMERALD, 7));
        var newer = backups.snapshot(owner, "AUTO");
        var olderAtInsert = new CountDownLatch(1);
        var releaseOlder = new CountDownLatch(1);
        var committed = new ConcurrentLinkedQueue<String>();

        try (var fault = new StorageFault(backups, (actual, method, arguments) -> {
            if (!method.getName().equals("insert")) {
                return StorageFault.run(actual, method, arguments);
            }
            BackupMetadata row = (BackupMetadata) arguments[0];
            if (row.getBackupReason().equals("MANUAL")) {
                assertThat(row.getBackupFile()).isFile();
                olderAtInsert.countDown();
                assertThat(releaseOlder.await(10, TimeUnit.SECONDS)).isTrue();
            }
            Object result = StorageFault.run(actual, method, arguments);
            committed.add(row.getBackupReason());
            return result;
        })) {
            var olderWrite = new FutureTask<>(() -> backups.write(older));
            var newerWrite = new FutureTask<>(() -> backups.write(newer));
            Thread olderWriter = Thread.ofPlatform().daemon().start(olderWrite);
            Thread newerWriter = Thread.ofPlatform().daemon().unstarted(newerWrite);
            try {
                assertThat(olderAtInsert.await(5, TimeUnit.SECONDS)).isTrue();
                newerWriter.start();
                awaitBlockedOnOrFinished(newerWriter, olderWriter, newerWrite);
            } finally {
                releaseOlder.countDown();
                assertThat(olderWriter.join(Duration.ofSeconds(10))).isTrue();
                assertThat(newerWriter.join(Duration.ofSeconds(10))).isTrue();
            }

            BackupMetadata first = olderWrite.get(1, TimeUnit.SECONDS);
            BackupMetadata second = newerWrite.get(1, TimeUnit.SECONDS);
            assertThat(committed).containsExactly("MANUAL", "AUTO");
            assertThat(backups.getBackups(owner.getUniqueId())).extracting(BackupMetadata::getId)
                .containsExactly(second.getId());
            assertThat(first.getBackupFile()).doesNotExist();
            assertThat(backups.verifyChecksum(second)).isTrue();
            assertThat(backups.loadBackupContent(second).getInventoryItems())
                .containsExactly(new ItemStack(Material.EMERALD, 7));
        }
    }

    private static void awaitBlockedOnOrFinished(Thread contender, Thread holder, FutureTask<?> write)
            throws InterruptedException {
        var threads = ManagementFactory.getThreadMXBean();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (!write.isDone()) {
            var info = threads.getThreadInfo(contender.threadId());
            if (info != null && info.getThreadState() == Thread.State.BLOCKED
                    && info.getLockOwnerId() == holder.threadId()) {
                return;
            }
            assertThat(System.nanoTime()).as("the contender reaches the write boundary").isLessThan(deadline);
            Thread.sleep(1);
        }
    }

    @Test
    void forceRestoreUsesThePathPersistedForTheSelectedSameInstantSnapshot(ServerMock server) {
        var player = server.addPlayer("RestoreOwner");
        player.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        BackupMetadata first = backups.createBackup(player, "MANUAL");
        player.getInventory().setItem(0, new ItemStack(Material.EMERALD, 7));
        BackupMetadata second = backups.createBackup(player, "AUTO");
        player.getInventory().setItem(0, new ItemStack(Material.DIRT, 5));

        assertThat(backups.forceRestore(player, backups.getBackup(first.getId())))
            .isEqualTo(BackupService.RestoreResult.SUCCESS);
        assertThat(player.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
        assertThat(backups.forceRestore(player, backups.getBackup(second.getId())))
            .isEqualTo(BackupService.RestoreResult.SUCCESS);
        assertThat(player.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.EMERALD, 7));
    }

    @Test
    void existingFileWithoutARowIsNeverReplaced(ServerMock server) throws Exception {
        var player = server.addPlayer("OrphanOwner");
        BackupMetadata occupied = BackupMetadata.builder().playerUuid(player.getUniqueId().toString())
            .backupTime(CAPTURE_TIME.toEpochMilli()).build();
        occupied.setFilePath(occupied.generateFilePath());
        var original = occupied.getBackupFile().toPath();
        Files.writeString(original, "Existing backup from an earlier interrupted write\n");

        player.getInventory().setItem(0, new ItemStack(Material.DIAMOND));
        BackupMetadata saved = backups.createBackup(player, "MANUAL");
        assertThat(saved).isNotNull();
        assertThat(saved.getFilePath()).endsWith("-1.yml");
        assertThat(Files.readString(original)).isEqualTo("Existing backup from an earlier interrupted write\n");
        assertThat(backups.verifyChecksum(backups.getBackup(saved.getId()))).isTrue();
    }

    @Test
    void databaseOutageKeepsTheNewSnapshotWithoutOverwritingAnExistingFile(ServerMock server) throws Exception {
        var player = server.addPlayer("OutageOwner");
        player.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        BackupMetadata first = backups.createBackup(player, "MANUAL");
        byte[] original = Files.readAllBytes(first.getBackupFile().toPath());
        var unconfirmed = new AtomicReference<BackupMetadata>();

        player.getInventory().setItem(0, new ItemStack(Material.EMERALD, 7));
        try (var fault = new StorageFault(backups, (actual, method, arguments) -> {
            if (method.getName().equals("query")) {
                throw new IllegalStateException("database unavailable");
            }
            if (method.getName().equals("insert")) {
                unconfirmed.set((BackupMetadata) arguments[0]);
                throw new IllegalStateException("database unavailable");
            }
            return StorageFault.run(actual, method, arguments);
        })) {
            assertThat(backups.createBackup(player, "AUTO")).isNull();
        }

        var sibling = first.getBackupFile().toPath().resolveSibling(
            first.getBackupFile().getName().replace(".yml", "-1.yml"));
        assertThat(sibling).as("a recoverable snapshot survives the outage").isRegularFile();
        assertThat(Files.readAllBytes(first.getBackupFile().toPath())).isEqualTo(original);
        BackupMetadata saved = unconfirmed.get();
        assertThat(saved.getBackupFile().toPath()).isEqualTo(sibling);
        assertThat(backups.verifyChecksum(saved)).isTrue();
        assertThat(backups.loadBackupContent(saved).getInventoryItems())
            .containsExactly(new ItemStack(Material.EMERALD, 7));
        assertThat(backups.getBackups(player.getUniqueId())).extracting(BackupMetadata::getId)
            .containsExactly(first.getId());
    }

}
