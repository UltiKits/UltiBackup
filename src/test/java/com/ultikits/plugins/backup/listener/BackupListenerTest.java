package com.ultikits.plugins.backup.listener;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.commands.BackupCommand;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupContent;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.gui.BackupGUI;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.service.StorageFault;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.text.MessageAssertions;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.ui.GridSession;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config = {
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.enabled", value = "false"),
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false")
})
class BackupListenerTest {
    @Autowired private UltiBackup module;
    @Autowired private BackupService backups;
    @Autowired private BackupConfig config;
    @Autowired private BackupGUI browser;
    @Autowired private BackupCommand command;
    @Autowired private Messages messages;
    private PlayerMock viewer;
    private PlayerMock target;
    private Plugin framework;
    private TestTime time;

    @BeforeEach
    void setUp(ServerMock server) {
        viewer = server.addPlayer("Viewer");
        target = server.addPlayer("OtherOwner");
        framework = Bukkit.getPluginManager().getPlugin("UltiTools");
        time = new TestTime(server);
        viewer.addAttachment(framework, "ultibackup.create", true);
        command.getCooldownValidator().clearCooldowns(viewer.getUniqueId());
        viewer.addAttachment(framework, "ultibackup.admin", false);
        viewer.addAttachment(framework, "ultibackup.delete", false);
        for (var player : new PlayerMock[]{viewer, target}) {
            while (player.nextComponentMessage() != null) {
                continue;
            }
        }
    }

    @AfterEach
    void reset() {
        config.setBackupOnDeath(true);
        config.setBackupOnQuit(false);
        viewer.disconnect();
        target.disconnect();
    }

    @ParameterizedTest
    @ValueSource(strings = {"AUTO", "DEATH", "QUIT", "MANUAL"})
    void creationWritesOffServerThread(String reason) throws Exception {
        viewer.addAttachment(framework, "ultibackup.auto", true);
        config.setBackupOnQuit(true);
        var inserted = new CompletableFuture<Thread>();
        Thread serverThread = Thread.currentThread();
        try (var fault = new StorageFault(backups, (actual, method, arguments) -> {
            Object result = StorageFault.run(actual, method, arguments);
            if (method.getName().equals("insert")) {
                inserted.complete(Thread.currentThread());
            }
            return result;
        })) {
            switch (reason) {
                case "AUTO" -> {
                    config.setAutoBackupEnabled(true);
                    backups.autoBackupIfEnabled();
                }
                case "DEATH" -> Bukkit.getPluginManager().callEvent(new PlayerDeathEvent(viewer,
                    DamageSource.builder(DamageType.GENERIC).build(), new ArrayList<>(), 0,
                    Component.text("died"), true));
                case "QUIT" -> Bukkit.getPluginManager().callEvent(new PlayerQuitEvent(viewer,
                    Component.text("left"), PlayerQuitEvent.QuitReason.DISCONNECTED));
                default -> {
                    browser.open(viewer, viewer.getUniqueId(), viewer.getName());
                    time.advanceTicks(1);
                    click(47, ClickType.LEFT, InventoryAction.PICKUP_ALL);
                }
            }
            assertThat(inserted.get(5, TimeUnit.SECONDS)).as(reason).isNotSameAs(serverThread);
            StorageFault.awaitWrites(backups);
            time.advanceTicks(2);
        } finally {
            config.setAutoBackupEnabled(false);
        }
    }

    @ParameterizedTest
    @CsvSource({"DEATH,true,true", "DEATH,false,true", "DEATH,true,false",
        "QUIT,true,true", "QUIT,false,true", "QUIT,true,false"})
    void deathAndQuitEventsApplyTheirOwnSettingAndPermission(String reason, boolean enabled, boolean permitted) throws Exception {
        viewer.addAttachment(framework, "ultibackup.auto", permitted);
        var item = new ItemStack(Material.DIAMOND, 5);
        viewer.getInventory().setItem(0, item);
        if (reason.equals("DEATH")) {
            config.setBackupOnDeath(enabled);
            var source = DamageSource.builder(DamageType.GENERIC).build();
            Bukkit.getPluginManager().callEvent(new PlayerDeathEvent(viewer, source, new ArrayList<>(), 0,
                Component.text("died"), true));
        } else {
            config.setBackupOnQuit(enabled);
            Bukkit.getPluginManager().callEvent(new PlayerQuitEvent(viewer, Component.text("left"),
                PlayerQuitEvent.QuitReason.DISCONNECTED));
        }

        StorageFault.awaitWrites(backups);
        var rows = backups.getBackups(viewer.getUniqueId());
        if (enabled && permitted) {
            assertThat(rows).hasSize(1);
            assertThat(rows.getFirst().getBackupReason()).isEqualTo(reason);
            assertThat(backups.verifyChecksum(rows.getFirst())).isTrue();
            assertThat(backups.loadBackupContent(rows.getFirst()).getInventoryItems()).containsExactly(item);
        } else {
            assertThat(rows).isEmpty();
        }
    }

    @Test
    void nonModuleInventoryIsNotCancelled() {
        viewer.openInventory(Bukkit.createInventory(null, 54));
        assertThat(click(0, ClickType.LEFT, InventoryAction.PICKUP_ALL).isCancelled()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 46, 49})
    void emptyAndFillerSlotsDoNotAct(int slot) {
        var session = open();
        assertThat(click(slot, ClickType.LEFT, InventoryAction.PICKUP_ALL).isCancelled()).isTrue();
        assertThat(session.isOpen()).isTrue();
        assertThat(backups.getBackups(target.getUniqueId())).isEmpty();
        assertThat(viewer.nextComponentMessage()).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void openingAnotherOwnersMenuDoesNotGrantCreationPermission(boolean admin) throws Exception {
        viewer.addAttachment(framework, "ultibackup.admin", admin);
        open();
        click(47, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        if (admin) {
            StorageFault.awaitWrites(backups);
            time.advanceTicks(2);
            assertReply(viewer, "created");
            assertThat(backups.getBackups(target.getUniqueId())).singleElement().satisfies(row -> {
                assertThat(row.getBackupReason()).isEqualTo("MANUAL");
                assertThat(backups.verifyChecksum(row)).isTrue();
            });
            assertThat(viewer.getOpenInventory().getTopInventory().getItem(0).getType()).isEqualTo(Material.CHEST);
        } else {
            assertThat(viewer.nextComponentMessage()).isNull();
            assertThat(backups.getBackups(target.getUniqueId())).isEmpty();
        }
        assertThat(backups.getBackups(viewer.getUniqueId())).isEmpty();
    }

    @Test
    void creationFailureSendsMessageAndDoesNotAddAnIcon() throws Exception {
        viewer.addAttachment(framework, "ultibackup.admin", true);
        open();
        try (var fault = new StorageFault(backups, (actual, method, arguments) -> {
            if (method.getName().equals("insert")) {
                throw new IllegalStateException("Simulated insert failure");
            }
            return StorageFault.run(actual, method, arguments);
        })) {
            click(47, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            StorageFault.awaitWrites(backups);
            time.advanceTicks(2);
        }
        assertReply(viewer, "create_failed");
        assertThat(backups.getBackups(target.getUniqueId())).isEmpty();
        assertEmptyFirstSlot();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 47})
    void rejectsRestoreAndCreationForOfflineTarget(int slot) {
        viewer.addAttachment(framework, "ultibackup.admin", true);
        save();
        var session = open();
        target.disconnect();
        click(slot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertReply(viewer, "player_offline", Arg.string("player", target.getName()));
        assertThat(session.isOpen()).isTrue();
        assertThat(backups.getBackups(target.getUniqueId())).hasSize(1);
    }

    @Test
    void successfulAdminRestoreNotifiesBothPlayers() {
        viewer.addAttachment(framework, "ultibackup.admin", true);
        save();
        var session = open();
        target.getInventory().clear();
        click(0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertReply(viewer, "restored");
        assertReply(target, "restored_by_admin", Arg.string("admin", viewer.getName()));
        assertThat(target.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
        assertThat(session.isOpen()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"load_failed", "restore_failed"})
    void restoreErrorsKeepBrowserOpenAndDoNotMutateTarget(String reply) throws Exception {
        viewer.addAttachment(framework, "ultibackup.admin", true);
        var row = save();
        String body = reply.equals("load_failed") ? "not_a_backup: true\n"
            : "inventory: 'items: broken'\nexpLevel: 4\nexpProgress: 0.25\n";
        Files.writeString(row.getBackupFile().toPath(), body);
        row.setChecksum(BackupContent.calculateChecksum(body));
        module.getDataOperator(BackupMetadata.class).update(row);
        assertThat(backups.verifyChecksum(backups.getBackup(row.getId()))).isTrue();
        var session = open();
        var sentinel = new ItemStack(Material.EMERALD, 7);
        target.getInventory().setItem(0, sentinel);
        click(0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        assertReply(viewer, reply);
        assertThat(session.isOpen()).isTrue();
        assertThat(target.getInventory().getItem(0)).isEqualTo(sentinel);
    }

    @Test
    void browserDeleteQueuesBehindPendingWriteWithoutBlockingTheClick() throws Exception {
        viewer.addAttachment(framework, "ultibackup.admin", true);
        var old = save();
        open();
        var inserting = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var writer = new CompletableFuture<Thread>();
        var deleting = new CompletableFuture<Thread>();
        try (var fault = new StorageFault(backups, (actual, method, arguments) -> {
            if (method.getName().equals("insert")) {
                writer.complete(Thread.currentThread());
                inserting.countDown();
                release.await(5, TimeUnit.SECONDS);
            } else if (method.getName().equals("delById")) {
                deleting.complete(Thread.currentThread());
            }
            return StorageFault.run(actual, method, arguments);
        })) {
            backups.createBackupAsync(target, "DEATH");
            try {
                assertThat(inserting.await(5, TimeUnit.SECONDS)).isTrue();
                click(0, ClickType.RIGHT, InventoryAction.PICKUP_HALF);
                assertThat(deleting).isNotDone();
            } finally {
                release.countDown();
            }
            StorageFault.awaitWrites(backups);
            assertThat(deleting).isCompletedWithValue(writer.join());
            time.advanceTicks(2);
            assertReply(viewer, "deleted");
            assertThat(backups.getBackup(old.getId())).isNull();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void adminDeleteReportsWhetherTheRowWasAlreadyGone(boolean stale) throws Exception {
        viewer.addAttachment(framework, "ultibackup.admin", true);
        var row = save();
        open();
        if (stale) {
            assertThat(backups.deleteBackup(row)).isTrue();
        }
        click(0, ClickType.RIGHT, InventoryAction.PICKUP_HALF);
        StorageFault.awaitWrites(backups);
        time.advanceTicks(2);
        assertReply(viewer, stale ? "not_found" : "deleted");
        assertThat(backups.getBackup(row.getId())).isNull();
        assertThat(row.getBackupFile()).doesNotExist();
        assertEmptyFirstSlot();
    }

    private void assertEmptyFirstSlot() {
        ItemStack first = viewer.getOpenInventory().getTopInventory().getItem(0);
        assertThat(first == null || first.isEmpty()).isTrue();
    }

    private BackupMetadata save() {
        target.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        return backups.createBackup(target, "MANUAL");
    }

    private GridSession open() {
        var session = browser.open(viewer, target.getUniqueId(), target.getName());
        time.advanceTicks(1);
        return session;
    }

    private InventoryClickEvent click(int slot, ClickType type, InventoryAction action) {
        var event = new InventoryClickEvent(viewer.getOpenInventory(), InventoryType.SlotType.CONTAINER,
            slot, type, action);
        Bukkit.getPluginManager().callEvent(event);
        time.advanceTicks(2);
        return event;
    }

    private void assertReply(PlayerMock recipient, String key, Arg... args) {
        new MessageAssertions(messages).assertMessage(recipient, messages.key("backup.message." + key), args);
    }
}
