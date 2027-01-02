package com.ultikits.plugins.backup.commands;

import com.ultikits.plugins.backup.gui.ForceRestoreConfirmPage;
import com.ultikits.plugins.backup.gui.RestoreDialogs;
import com.ultikits.plugins.backup.gui.DialogSteps;
import com.ultikits.ultitools.testkit.ui.TestDialogs;
import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupContent;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.service.StorageFault;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.text.MessageAssertions;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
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
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config = {
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.enabled", value = "false"),
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false")
})
class BackupCommandTest {
    private final RestoreDialogs dialogs = new RestoreDialogs();
    @Autowired private ForceRestoreConfirmPage confirmation;
    @Autowired private UltiBackup module;
    @Autowired private BackupCommand command;
    @Autowired private BackupService backups;
    @Autowired private BackupConfig config;
    @Autowired private Messages messages;
    private final List<PlayerMock> online = new ArrayList<>();
    private ServerMock server;
    private Plugin framework;
    private PlayerMock player;

    @BeforeEach
    void setUp(ServerMock mockServer) throws ReflectiveOperationException {
        dialogs.install(confirmation);
        server = mockServer;
        framework = Bukkit.getPluginManager().getPlugin("UltiTools");
        player = addPlayer("BackupOwner");
    }

    @AfterEach
    void disconnectPlayers() {
        online.forEach(PlayerMock::disconnect);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 3, 9})
    void listOpensTheBackupBrowser(int count, TestDialogs pages) {
        for (int index = 0; index < count; index++) {
            save(index + 1);
        }
        var rows = backups.getBackups(player.getUniqueId());
        dispatch("backup list");
        var steps = new DialogSteps(pages, new TestTime(server), player);
        steps.settle();
        assertThat(player.nextComponentMessage()).isNull();
        assertThat(steps.keys()).filteredOn(key -> key.startsWith("row-"))
            .containsExactlyElementsOf(rows.stream().limit(8).map(row -> "row-" + row.getId()).toList());
        assertThat(steps.keys()).contains("create");
        if (count == 9) {
            steps.hit("pager.NEXT");
            var last = pages.layout(player).orElseThrow().targets().stream()
                .filter(t -> ("row-" + rows.getLast().getId()).equals(t.key())).findFirst().orElseThrow();
            assertThat(last.hint()).as("the number /backup restore takes").startsWith("#9 · ");
        }
    }

    @Test
    void consoleStillCannotOpenTheList() {
        assertThat(server.dispatchCommand(server.getConsoleSender(), "backup list")).isTrue();
        assertThat(server.getConsoleSender().nextComponentMessage()).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"backup create", "backup saveall", "backup admin Missing", "backup admin create Missing"})
    void deniesCreateSaveallAndAdminCommandsWithoutPermission(String input) {
        player.addAttachment(framework, "ultibackup.create", false);
        player.addAttachment(framework, "ultibackup.admin", false);
        dispatch(input);
        assertReply("no_permission");
        assertThat(backups.getBackups(player.getUniqueId())).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedInsertReportsFailureForSelfAndAdmin(boolean admin) throws Exception {
        var target = admin ? addPlayer("BackupTarget") : player;
        player.addAttachment(framework, "ultibackup.admin", true);
        player.addAttachment(framework, "ultibackup.create", true);
        try (var fault = new StorageFault(backups, (actual, method, args) -> {
            if (method.getName().equals("insert")) {
                throw new IllegalStateException("Simulated insert failure");
            }
            return StorageFault.run(actual, method, args);
        })) {
            dispatch(admin ? "backup admin create BackupTarget" : "backup create");
            Component reply = awaitReply();
            assertThat(reply).isNotNull();
            player.sendMessage(reply);
            assertReply("create_failed");
            assertThat(backups.getBackups(target.getUniqueId())).isEmpty();
        }
    }

    @ParameterizedTest
    @CsvSource({"3, 0, false", "3, 4, false", "0, 1, false", "3, 0, true", "3, 5, true", "3, -1, true", "0, 1, true"})
    void invalidRestoreIndexKeepsInventory(int count, int index, boolean force) {
        for (int current = 0; current < count; current++) {
            save(current + 1);
        }
        var currentItem = new ItemStack(Material.EMERALD, 9);
        player.getInventory().setItem(0, currentItem);
        dispatch("backup restore " + index + (force ? " force" : ""));
        assertReply("invalid_number");
        assertThat(player.getInventory().getItem(0)).isEqualTo(currentItem);
    }

    @ParameterizedTest
    @CsvSource({"true,true", "false,true", "true,false"})
    void restoreEmptyEnderChest(boolean capture, boolean restore) {
        boolean previous = config.isBackupEnderchest();
        try {
            config.setBackupEnderchest(capture);
            save(1);
            config.setBackupEnderchest(restore);
            var added = new ItemStack(Material.GOLD_INGOT, 4);
            player.getEnderChest().setItem(26, added);
            dispatch("backup restore 1");
            assertReply("restored");
            assertThat(player.getEnderChest().getItem(26)).isEqualTo(capture && restore ? null : added);
        } finally {
            config.setBackupEnderchest(previous);
        }
    }

    @Test
    void restoreUsesOneBasedIndexAndDoesNotSendAdminNoticeForSelfRestore() {
        save(1);
        save(2);
        save(3);
        dispatch("backup restore 2");
        assertReply("restored");
        assertThat(player.nextComponentMessage()).isNull();
        assertThat(player.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "unreadable", "checksum_failed", "load_failed", "restore_failed"})
    void restoreReportsReasonWithoutMutatingInventory(String failure) throws Exception {
        var saved = save(3);
        var currentItem = new ItemStack(Material.EMERALD, 9);
        player.getInventory().setItem(0, currentItem);
        var path = saved.getBackupFile().toPath();
        if (failure.equals("missing")) {
            Files.delete(path);
        } else if (failure.equals("unreadable")) {
            Files.delete(path);
            Files.createDirectory(path);
        } else if (failure.equals("checksum_failed")) {
            Files.writeString(path, "# changed\n", StandardOpenOption.APPEND);
        } else {
            String body = failure.equals("load_failed") ? "not_a_backup: true\n"
                : "inventory: 'items: broken'\nexpLevel: 4\nexpProgress: 0.25\n";
            Files.writeString(path, body);
            saved.setChecksum(BackupContent.calculateChecksum(body));
            module.getDataOperator(BackupMetadata.class).update(saved);
            assertThat(backups.verifyChecksum(backups.getBackup(saved.getId()))).isTrue();
        }
        dispatch("backup restore 1");
        assertReply(failure.equals("missing") || failure.equals("unreadable") ? "file_unavailable" : failure);
        if (failure.equals("checksum_failed")) {
            assertReply("checksum_hint");
        }
        assertThat(player.nextComponentMessage()).isNull();
        assertThat(player.getInventory().getItem(0)).isEqualTo(currentItem);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void forceRestoreWarnsOnlyForFailedChecksums(boolean tampered) throws Exception {
        save(1);
        var selected = save(2);
        save(3);
        if (tampered) {
            Files.writeString(selected.getBackupFile().toPath(), "# changed\n", StandardOpenOption.APPEND);
        }
        dispatch("backup restore 2 force");
        var time = new TestTime(server);
        for (int tick = 0; tick < 400 && !dialogs.openFor(player); tick++) {
            time.advanceTicks(1);
            Thread.sleep(10);
        }
        assertThat(dialogs.openFor(player)).isTrue();
        assertThat(dialogs.dialog().options().getLast().label()).isEqualTo(Text.of(messages.key("backup.confirm.button_confirm")));
        assertThat(dialogs.dialog().body().contains(Text.of(messages.key("backup.confirm.warning_title"))))
            .isEqualTo(tampered);
        assertThat(player.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
        assertThat(player.nextComponentMessage()).isNull();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void forceRestoreOfAnUnavailableFileOffersNoConfirmation(boolean unreadable) throws Exception {
        var path = save(3).getBackupFile().toPath();
        Files.delete(path);
        if (unreadable) {
            Files.createDirectory(path);
        }
        dispatch("backup restore 1 force");
        Component reply = awaitReply();
        assertThat(dialogs.openFor(player)).isFalse();
        assertThat(player.getOpenInventory().getTopInventory()).isNull();
        assertThat(reply).isNotNull();
        player.sendMessage(reply);
        assertReply("file_unavailable");
        assertThat(player.nextComponentMessage()).isNull();
    }

    @ParameterizedTest
    @CsvSource({"backup admin Unknown, player_not_found", "backup admin create Unknown, player_offline"})
    void adminCommandsReportMissingTarget(String input, String reply) throws Exception {
        player.addAttachment(framework, "ultibackup.admin", true);
        dispatch(input);
        Component received = awaitReply();
        assertThat(received).isNotNull();
        player.sendMessage(received);
        assertReply(reply, Arg.string("player", "Unknown"));
        assertThat(dialogs.openFor(player)).isFalse();
        assertThat(player.getOpenInventory().getTopInventory()).isNull();
    }

    @Test
    void suggestsOnlyPlayersCurrentlyOnline() {
        player.disconnect();
        assertThat(command.suggestOnlinePlayers()).isEmpty();
        addPlayer("Alice");
        addPlayer("Bob");
        assertThat(command.suggestOnlinePlayers()).containsExactlyInAnyOrder("Alice", "Bob");
    }

    @Test
    void registeredSubcommandsAreSuggested() {
        player.addAttachment(framework, "ultibackup.admin", true);
        assertThat(server.getCommandMap().tabComplete(player, "backup "))
            .contains("list", "create", "restore", "help", "admin", "saveall");
    }

    private PlayerMock addPlayer(String name) {
        PlayerMock added = server.addPlayer(name);
        online.add(added);
        added.setLocale(Locale.ENGLISH);
        added.addAttachment(framework, "ultibackup.use", true);
        added.addAttachment(framework, "ultibackup.restore", true);
        while (added.nextComponentMessage() != null) {
            continue;
        }
        return added;
    }

    private BackupMetadata save(int diamonds) {
        player.getInventory().setItem(0, new ItemStack(Material.DIAMOND, diamonds));
        return backups.createBackup(player, "MANUAL");
    }

    private void dispatch(String input) {
        assertThat(server.dispatchCommand(player, input)).isTrue();
    }

    private void assertReply(String reply, Arg... args) {
        new MessageAssertions(messages).assertMessage(player, messages.key("backup.message." + reply), args);
    }

    private Component awaitReply() throws InterruptedException {
        var time = new TestTime(server);
        for (int tick = 0; tick < 400; tick++) {
            time.advanceTicks(1);
            Component reply = player.nextComponentMessage();
            if (reply != null) {
                return reply;
            }
            Thread.sleep(25);
        }
        return null;
    }
}
