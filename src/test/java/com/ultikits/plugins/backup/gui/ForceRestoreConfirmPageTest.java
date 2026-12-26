package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.BackupTestLog;
import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.service.BackupService.FileCheck;
import com.ultikits.plugins.backup.service.BackupService.RestoreResult;
import com.ultikits.plugins.backup.text.ConsoleText;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.item.ItemRenderer;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.beans.BeanOverrides;
import com.ultikits.ultitools.testkit.beans.ConfigureTestBeans;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.text.MessageAssertions;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.GridSlot;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config =
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false"))
class ForceRestoreConfirmPageTest {
    @Autowired private ForceRestoreConfirmPage confirmation;
    @Autowired private BackupService service;
    @Autowired private BackupConfig config;
    @Autowired private Messages messages;
    @Autowired private ItemRenderer renderer;
    private TestStorage fixture;
    private ServerMock server;
    private TestTime time;
    private PlayerMock viewer;
    private PlayerMock target;
    private BackupMetadata row;

    @ConfigureTestBeans
    static void replaceStorage(BeanOverrides beans) {
        beans.replace(UltiBackup.class, BackupService.class, new TestStorage());
    }

    @BeforeEach
    void setUp(ServerMock mockServer) {
        fixture = (TestStorage) service;
        fixture.result = RestoreResult.SUCCESS;
        fixture.config = config;
        fixture.restoredTo = null;
        fixture.restored = null;
        server = mockServer;
        time = new TestTime(server);
        viewer = player("Admin");
        viewer.addAttachment(server.getPluginManager().getPlugin("UltiTools"), "ultibackup.admin", true);
        target = player("Target");
        row = rowFor(target);
        drain(viewer);
        drain(target);
    }

    @Test
    void successResult() {
        GridSession session = open(row);
        click(23);
        assertThat(fixture.restoredTo).isSameAs(target);
        assertThat(fixture.restored).isSameAs(row);
        assertThat(session.isOpen()).isFalse();
        assertMessage(viewer, "backup.message.force_restored");
    }

    @Test
    void successNotifiesTarget() {
        open(row);
        click(23);
        assertMessage(target, "backup.message.restored_by_admin", Arg.string("admin", "Admin"));
    }

    @Test
    void successSamePersonDoesNotNotifyTwice() {
        open(rowFor(viewer));
        click(23);
        assertThat(fixture.restoredTo).isSameAs(viewer);
        assertMessage(viewer, "backup.message.force_restored");
        assertThat(viewer.nextComponentMessage()).isNull();
    }

    @Test
    void logsWarning() {
        try (var log = new BackupTestLog()) {
            open(row);
            click(23);
            assertThat(log.messages(Level.WARNING)).containsExactly(ConsoleText.render(messages,
                "backup.log.force_restored", Arg.string("admin", "Admin"), Arg.string("id", row.getId()),
                Arg.string("player", "Target")));
        }
    }

    @Test
    void logsWarningWithPlaceholdersFilled() {
        try (var log = new BackupTestLog()) {
            open(row);
            click(23);
            assertThat(log.messages(Level.WARNING))
                .containsExactly("Player Admin force-restored backup force-restore-id to Target (checksum failed)");
        }
    }

    @ParameterizedTest
    @CsvSource({"LOAD_FAILED,load_failed", "RESTORE_FAILED,restore_failed", "NOT_FOUND,restore_failed",
        "CHECKSUM_FAILED,restore_failed", "FILE_UNAVAILABLE,file_unavailable"})
    void failureSendsItsMessageAndDoesNotReportSuccess(RestoreResult result, String suffix) {
        fixture.result = result;
        try (var log = new BackupTestLog()) {
            GridSession session = open(row);
            click(23);
            assertMessage(viewer, "backup.message." + suffix);
            assertThat(viewer.nextComponentMessage()).isNull();
            assertThat(target.nextComponentMessage()).isNull();
            assertThat(log.messages(Level.WARNING)).isEmpty();
            assertThat(session.isOpen()).isFalse();
        }
    }

    @Test
    void sendsCancelledMessageWithoutRestoring() {
        GridSession session = open(row);
        click(21);
        assertThat(fixture.restored).isNull();
        assertThat(session.isOpen()).isFalse();
        assertMessage(viewer, "backup.message.restore_cancelled");
    }

    @ParameterizedTest
    @CsvSource({"23,button_confirm,Confirm Force Restore", "21,button_cancel,Cancel"})
    void buttonNames(int slot, String suffix, String label) {
        var icon = open(row).current().item(GridSlot.ofIndex(slot)).orElseThrow().icon();
        assertThat(icon.name()).isEqualTo(Text.of(messages.key("backup.confirm." + suffix)));
        assertThat(plain(messages.render(icon.name(), viewer))).isEqualTo(label);
    }

    @Test
    void targetOffline() {
        row.setPlayerUuid(UUID.randomUUID().toString());
        assertThat(confirmation.open(viewer, row)).isNull();
        time.advanceTicks(1);
        assertThat(viewer.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
        assertMessage(viewer, "backup.message.player_offline", Arg.string("player", "Target"));
    }

    @Test
    void targetLeavesBeforeConfirmDoesNotRestoreOrReportSuccess() {
        try (var log = new BackupTestLog()) {
            GridSession session = open(row);
            target.disconnect();
            click(23);
            assertThat(fixture.restored).isNull();
            assertMessage(viewer, "backup.message.player_offline", Arg.string("player", "Target"));
            assertThat(viewer.nextComponentMessage()).isNull();
            assertThat(log.messages(Level.WARNING)).isEmpty();
            assertThat(session.isOpen()).isFalse();
        }
    }

    @Test
    void reconnectDuringChecksumDiscardsThePrompt() throws Exception {
        var pending = rowFor(viewer);
        var rejoined = new PlayerMock(server, viewer.getName(), viewer.getUniqueId());
        confirmation.checkAndOpen(viewer, pending);
        try {
            time.advanceTicks(1);
            assertThat(fixture.checkStarted.get(5, TimeUnit.SECONDS)).isSameAs(pending);
            viewer.disconnect();
            server.addPlayer(rejoined);
        } finally {
            fixture.checkResult.complete(FileCheck.VERIFIED);
        }
        for (int i = 0; i < 500 && !server.getScheduler().getActiveWorkers().isEmpty(); i++) {
            Thread.sleep(10);
        }
        assertThat(server.getScheduler().getActiveWorkers()).isEmpty();
        time.advanceTicks(2);
        assertThat(rejoined.getOpenInventory().getTopInventory()).isNull();
        assertThat(viewer.getOpenInventory().getTopInventory()).isNull();
    }

    @Test
    void targetRejoinsBeforeConfirmDoesNotRestoreToTheNewConnection() {
        try (var log = new BackupTestLog()) {
            GridSession session = open(row);
            target.disconnect();
            var rejoined = new PlayerMock(server, "Target", target.getUniqueId());
            server.addPlayer(rejoined);
            drain(rejoined);
            click(23);
            assertThat(fixture.restored).isNull();
            assertMessage(viewer, "backup.message.player_offline", Arg.string("player", "Target"));
            assertThat(rejoined.nextComponentMessage()).isNull();
            assertThat(log.messages(Level.WARNING)).isEmpty();
            assertThat(session.isOpen()).isFalse();
        }
    }

    @Test
    void displaysOnlyBackupDetailsForVerifiedBackup() {
        var session = confirmation.open(viewer, row, true);
        var icon = session.current().item(GridSlot.ofIndex(4)).orElseThrow().icon();
        assertThat(plain(messages.render(icon.name(), viewer))).isEqualTo("Backup Info:");
        assertThat(renderer.render(icon, viewer).getData(DataComponentTypes.LORE).lines()).map(this::plain)
            .containsExactly("  Time: " + row.getFormattedTime(), "  Player: Target");
    }

    @Test
    void displaysWarningAndBackupDetails() {
        var icon = open(row).current().item(GridSlot.ofIndex(4)).orElseThrow().icon();
        var displayed = renderer.render(icon, viewer);
        assertThat(displayed.getType()).isEqualTo(Material.BARRIER);
        assertThat(plain(messages.render(icon.name(), viewer))).isEqualTo("Warning: Backup Corrupted");
        assertThat(displayed.getData(DataComponentTypes.LORE).lines()).map(this::plain)
            .contains("Checksum verification failed for this backup", "  Time: " + row.getFormattedTime(),
                "  Player: Target", "Force restore may result in item loss or corruption!");
    }

    @Test
    void opensConfirmationForTheViewer() {
        var session = open(row);
        assertThat(session.viewer()).isSameAs(viewer);
        assertThat(session.isOpen()).isTrue();
        assertThat(viewer.getOpenInventory().getTopInventory().getSize()).isEqualTo(27);
        assertThat(session.current().title()).isEqualTo(Text.of(messages.key("backup.confirm.title")));
        assertThat(fixture.restored).isNull();
    }

    private PlayerMock player(String name) {
        var player = server.addPlayer(name);
        player.setLocale(Locale.ENGLISH);
        return player;
    }

    private void drain(PlayerMock player) {
        while (player.nextComponentMessage() != null) {
            continue;
        }
    }

    private BackupMetadata rowFor(Player player) {
        var metadata = BackupMetadata.builder().playerName(player.getName())
            .playerUuid(player.getUniqueId().toString()).backupTime(1700000000000L)
            .worldName(player.getWorld().getName()).build();
        metadata.setId("force-restore-id");
        return metadata;
    }

    private GridSession open(BackupMetadata metadata) {
        var session = confirmation.open(viewer, metadata);
        assertThat(session).isNotNull();
        time.advanceTicks(1);
        return session;
    }

    private void click(int slot) {
        var event = new InventoryClickEvent(viewer.getOpenInventory(), InventoryType.SlotType.CONTAINER,
            slot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(event);
        assertThat(event.isCancelled()).isTrue();
        time.advanceTicks(2);
    }

    private void assertMessage(PlayerMock player, String path, Arg... arguments) {
        new MessageAssertions(messages).assertMessage(player, messages.key(path), arguments);
    }

    private String plain(net.kyori.adventure.text.Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    private static final class TestStorage extends BackupService {
        private final CompletableFuture<BackupMetadata> checkStarted = new CompletableFuture<>();
        private final CompletableFuture<FileCheck> checkResult = new CompletableFuture<>();
        private RestoreResult result;
        private Player restoredTo;
        private BackupMetadata restored;
        private BackupConfig config;

        @Override
        public FileCheck checkFile(BackupMetadata metadata) {
            checkStarted.complete(metadata);
            return checkResult.join();
        }

        @Override
        public BackupConfig getConfig() {
            return config;
        }

        @Override
        public ForcedRestore forceRestoreWithChecksum(Player player, BackupMetadata metadata) {
            restoredTo = player;
            restored = metadata;
            return new ForcedRestore(result, false);
        }
    }
}
