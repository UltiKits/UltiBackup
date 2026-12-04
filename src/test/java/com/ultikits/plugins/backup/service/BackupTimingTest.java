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
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;

import java.nio.file.Files;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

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

}
