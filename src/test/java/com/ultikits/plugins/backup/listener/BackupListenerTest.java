package com.ultikits.plugins.backup.listener;

import com.ultikits.plugins.backup.gui.DialogSteps;
import com.ultikits.ultitools.testkit.ui.TestDialogs;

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
    private DialogSteps steps;

    @BeforeEach
    void setUp(ServerMock server, TestDialogs pages) {
        viewer = server.addPlayer("Viewer");
        target = server.addPlayer("OtherOwner");
        framework = Bukkit.getPluginManager().getPlugin("UltiTools");
        time = new TestTime(server);
        steps = new DialogSteps(pages, time, viewer);
        viewer.addAttachment(framework, "ultibackup.use", true);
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
                    steps.settle();
                    steps.hit("create");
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

    @Test
    void emptyBrowserOffersOnlyCreation() {
        viewer.addAttachment(framework, "ultibackup.admin", true);
        open();
        assertThat(steps.keys()).containsExactly("create");
        assertThat(backups.getBackups(target.getUniqueId())).isEmpty();
        assertThat(viewer.nextComponentMessage()).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void openingAnotherOwnersMenuDoesNotGrantCreationPermission(boolean admin) throws Exception {
        viewer.addAttachment(framework, "ultibackup.admin", true);
        open();
        viewer.addAttachment(framework, "ultibackup.admin", admin);
        steps.hit("create");
        if (admin) {
            StorageFault.awaitWrites(backups);
            time.advanceTicks(2);
            assertReply(viewer, "created");
            assertThat(backups.getBackups(target.getUniqueId())).singleElement().satisfies(row -> {
                assertThat(row.getBackupReason()).isEqualTo("MANUAL");
                assertThat(backups.verifyChecksum(row)).isTrue();
            });
            assertThat(steps.keys()).anyMatch(k -> k.startsWith("row-"));
        } else {
            assertReply(viewer, "no_permission");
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
            steps.hit("create");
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
        open();
        target.disconnect();
        if (slot == 0) {
            steps.hit("row-");
            steps.hit("restore-");
        } else steps.hit("create");
        assertReply(viewer, "player_offline", Arg.string("player", target.getName()));
        assertThat(steps.pages().current(viewer).isPresent()).isEqualTo(slot == 47);
        assertThat(backups.getBackups(target.getUniqueId())).hasSize(1);
    }

    @Test
    void successfulAdminRestoreNotifiesBothPlayers() {
        viewer.addAttachment(framework, "ultibackup.admin", true);
        save();
        open();
        target.getInventory().clear();
        steps.hit("row-");
        steps.hit("restore-");
        steps.answer(true);
        assertReply(viewer, "restored");
        assertReply(target, "restored_by_admin", Arg.string("admin", viewer.getName()));
        assertThat(target.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
        assertThat(steps.pages().layout(viewer).orElseThrow().lines())
            .contains("Restore result", target.getName(), "Backup restored successfully!", "Back");
        steps.hit("back");
        assertThat(steps.keys()).anyMatch(k -> k.startsWith("row-"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"load_failed", "restore_failed"})
    void restoreErrorsCloseConfirmationAndDoNotMutateTarget(String reply) throws Exception {
        viewer.addAttachment(framework, "ultibackup.admin", true);
        var row = save();
        String body = reply.equals("load_failed") ? "not_a_backup: true\n"
            : "inventory: 'items: broken'\nexpLevel: 4\nexpProgress: 0.25\n";
        Files.writeString(row.getBackupFile().toPath(), body);
        row.setChecksum(BackupContent.calculateChecksum(body));
        module.getDataOperator(BackupMetadata.class).update(row);
        assertThat(backups.verifyChecksum(backups.getBackup(row.getId()))).isTrue();
        open();
        var sentinel = new ItemStack(Material.EMERALD, 7);
        target.getInventory().setItem(0, sentinel);
        steps.hit("row-");
        steps.hit("restore-");
        steps.answer(true);
        assertReply(viewer, reply);
        assertThat(steps.pages().current(viewer).orElseThrow().body()).isNotEmpty();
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
                steps.hit("row-"); steps.hit("delete-"); steps.answer(true);
                assertThat(deleting).isNotDone();
            } finally {
                release.countDown();
            }
            StorageFault.awaitWrites(backups);
            assertThat(deleting).isCompletedWithValue(writer.join());
            steps.settle();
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
        steps.hit("row-"); steps.hit("delete-"); steps.answer(true);
        StorageFault.awaitWrites(backups);
        time.advanceTicks(2);
        assertReply(viewer, stale ? "not_found" : "deleted");
        assertThat(backups.getBackup(row.getId())).isNull();
        assertThat(row.getBackupFile()).doesNotExist();
        assertEmptyFirstSlot();
    }

    private void assertEmptyFirstSlot() {
        assertThat(steps.keys()).noneMatch(k -> k.startsWith("row-"));
    }

    private BackupMetadata save() {
        target.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        return backups.createBackup(target, "MANUAL");
    }

    private void open() {
        browser.open(viewer, target.getUniqueId(), target.getName());
        steps.settle();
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
