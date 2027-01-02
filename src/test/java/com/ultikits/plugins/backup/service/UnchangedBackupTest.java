package com.ultikits.plugins.backup.service;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupContent;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config =
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "max_backups_per_player", value = "3"))
class UnchangedBackupTest {
    @Autowired private UltiBackup module;
    @Autowired private BackupService backups;
    @Autowired private BackupConfig config;
    private PlayerMock player;

    @BeforeEach
    void setUp(ServerMock server) {
        player = server.addPlayer("Owner");
        player.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.auto", true);
        var sword = new ItemStack(Material.DIAMOND_SWORD);
        sword.addEnchantment(Enchantment.SHARPNESS, 3);
        sword.addEnchantment(Enchantment.LOOTING, 2);
        player.getInventory().setItem(0, sword);
        player.getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));
        player.getInventory().setItemInOffHand(new ItemStack(Material.TORCH, 5));
        player.getEnderChest().setItem(4, new ItemStack(Material.EMERALD, 7));
        player.setLevel(12);
        player.setExp(0.37f);
    }

    @AfterEach
    void reset() {
        config.setBackupArmor(true);
        config.setBackupEnderchest(true);
        config.setBackupExp(true);
    }

    private void quit() throws Exception {
        Bukkit.getPluginManager().callEvent(new PlayerQuitEvent(player, Component.text("left"),
            PlayerQuitEvent.QuitReason.DISCONNECTED));
        StorageFault.awaitWrites(backups);
    }

    private List<String> reasons() {
        return backups.getBackups(player.getUniqueId()).stream().map(BackupMetadata::getBackupReason).toList();
    }

    @Test
    void automaticBackupsAreNotRepeatedWhileContentIsUnchanged() throws Exception {
        var manual = backups.createBackup(player, "MANUAL");
        player.getInventory().setItem(1, new ItemStack(Material.DIAMOND, 3));
        for (int i = 0; i < 5; i++) quit();
        for (int i = 0; i < 5; i++) {
            backups.autoBackupIfEnabled();
            StorageFault.awaitWrites(backups);
        }
        assertThat(reasons()).containsExactly("QUIT", "MANUAL");
        assertThat(manual.getBackupFile()).isFile();
    }

    @Test
    void positionGameModeAndEffectsAreNotContent() throws Exception {
        quit();
        player.teleport(new Location(player.getWorld(), 900, 70, -300));
        player.setGameMode(GameMode.ADVENTURE);
        player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 2000, 0));
        quit();
        assertThat(reasons()).containsExactly("QUIT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"inventory", "amount", "armor", "offhand", "enderchest", "level", "progress",
        "backup_armor", "backup_enderchest", "backup_exp"})
    void changedContentIsSaved(String change) throws Exception {
        quit();
        switch (change) {
            case "inventory" -> player.getInventory().setItem(20, new ItemStack(Material.DIRT));
            case "amount" -> player.getEnderChest().setItem(4, new ItemStack(Material.EMERALD, 8));
            case "armor" -> player.getInventory().setHelmet(null);
            case "offhand" -> player.getInventory().setItemInOffHand(null);
            case "enderchest" -> player.getEnderChest().clear();
            case "level" -> player.setLevel(13);
            case "progress" -> player.setExp(0.38f);
            case "backup_armor" -> config.setBackupArmor(false);
            case "backup_enderchest" -> config.setBackupEnderchest(false);
            default -> config.setBackupExp(false);
        }
        quit();
        assertThat(reasons()).containsExactly("QUIT", "QUIT");
        quit();
        assertThat(reasons()).as("the changed state is saved once").containsExactly("QUIT", "QUIT");
    }

    @Test
    void comparisonUsesOnlyTheNewestBackup() throws Exception {
        quit();
        player.setLevel(1);
        quit();
        player.setLevel(12);
        quit();
        assertThat(reasons()).hasSize(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MANUAL", "DEATH", "ADMIN"})
    void requestedAndDeathBackupsAreAlwaysSaved(String reason) {
        assertThat(backups.createBackup(player, reason)).isNotNull();
        assertThat(backups.createBackup(player, reason)).isNotNull();
        assertThat(reasons()).containsExactly(reason, reason);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "changed", "invalid"})
    void unusableNewestBackupIsReplacedByAnIntactOne(String damage) throws Exception {
        quit();
        var newest = backups.getBackups(player.getUniqueId()).getFirst();
        var path = newest.getBackupFile().toPath();
        switch (damage) {
            case "missing" -> Files.delete(path);
            case "changed" -> Files.writeString(path, "# changed\n", StandardOpenOption.APPEND);
            default -> rewrite(newest, "not_a_backup: true\n");
        }
        quit();
        quit();
        assertThat(reasons()).containsExactly("QUIT", "QUIT");
        assertThat(backups.verifyChecksum(backups.getBackups(player.getUniqueId()).getFirst())).isTrue();
    }

    private void quitWhileComparisonThrows(Error error) throws Exception {
        var thrown = new AtomicBoolean();
        try (var ignored = new StorageFault(backups, (actual, method, arguments) -> {
            if (method.getName().equals("query") && thrown.compareAndSet(false, true)) throw error;
            return StorageFault.run(actual, method, arguments);
        })) {
            quit();
        }
        assertThat(thrown).as("the comparison was reached").isTrue();
    }

    @Test
    void stackOverflowWhileComparingStillSavesTheBackup() throws Exception {
        quit();
        quitWhileComparisonThrows(new StackOverflowError("comparison"));
        assertThat(reasons()).containsExactly("QUIT", "QUIT");
    }

    @Test
    void outOfMemoryWhileComparingIsNotSwallowed() throws Exception {
        quit();
        quitWhileComparisonThrows(new OutOfMemoryError("comparison"));
        assertThat(reasons()).containsExactly("QUIT");
    }

    @Test
    void earlierFormatAndItemKeyOrderDoNotCount() throws Exception {
        quit();
        var newest = backups.getBackups(player.getUniqueId()).getFirst();
        String yaml = player(newest);
        String earlier = yaml.replace("format: 2\n", "").replace("complete: true\n", "");
        var lines = new java.util.ArrayList<>(earlier.lines().toList());
        int sharpness = index(lines, "sharpness"), looting = index(lines, "looting");
        java.util.Collections.swap(lines, sharpness, looting);
        rewrite(newest, String.join("\n", lines) + "\n");
        assertThat(backups.verifyChecksum(backups.getBackup(newest.getId()))).isTrue();
        quit();
        assertThat(reasons()).containsExactly("QUIT");
    }

    private static int index(List<String> lines, String text) {
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).contains(text)) return i;
        throw new AssertionError(text + " not in " + lines);
    }

    private static String player(BackupMetadata row) throws Exception {
        String file = Files.readString(row.getBackupFile().toPath());
        return file.substring(file.indexOf("format:"));
    }

    private void rewrite(BackupMetadata row, String body) throws Exception {
        Files.writeString(row.getBackupFile().toPath(), body);
        row.setChecksum(BackupContent.calculateChecksum(body));
        module.getDataOperator(BackupMetadata.class).update(row);
    }

    @Test
    void anotherServersBackupIsNotCompared() throws Exception {
        quit();
        var remote = backups.getBackups(player.getUniqueId()).getFirst();
        remote.setServerId(java.util.UUID.randomUUID().toString());
        module.getDataOperator(BackupMetadata.class).update(remote);
        quit();
        quit();
        assertThat(reasons()).containsExactly("QUIT");
    }
}
