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
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.beans.BeanOverrides;
import com.ultikits.ultitools.testkit.beans.ConfigureTestBeans;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.text.MessageAssertions;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.testkit.ui.TestLayout;
import com.ultikits.ultitools.ui.Layout;
import com.ultikits.ultitools.ui.layout.Node;
import com.ultikits.ultitools.ui.layout.UiComponent;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.CloseReason;
import com.ultikits.ultitools.ui.UiSession;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config =
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false"))
class ForceRestoreConfirmPageTest {
    private final RestoreDialogs dialogs = new RestoreDialogs();
    @Autowired private ForceRestoreConfirmPage confirmation;
    @Autowired private BackupService service;
    @Autowired private BackupConfig config;
    @Autowired private Messages messages;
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
    void setUp(ServerMock mockServer) throws ReflectiveOperationException {
        dialogs.install(confirmation);
        fixture = (TestStorage) service;
        fixture.result = RestoreResult.SUCCESS;
        fixture.config = config;
        fixture.restoredTo = null;
        fixture.restored = null;
        server = mockServer;
        time = new TestTime(server);
        viewer = player("Admin");
        viewer.addAttachment(server.getPluginManager().getPlugin("UltiTools"), "ultibackup.use", true);
        viewer.addAttachment(server.getPluginManager().getPlugin("UltiTools"), "ultibackup.admin", true);
        target = player("Target");
        row = rowFor(target);
        drain(viewer);
        drain(target);
    }

    @ParameterizedTest
    @CsvSource({"world_nether,world", "world,world_nether"})
    void bothDirectionsShareOneWorldRow(String from, String to) {
        assertThat(worldLines(from, to)).containsSubsequence("Cross-world", from, to);
    }

    @Test
    void longWorldNamesRetainBothEndpoints() {
        String from = "W".repeat(20) + "_1";
        String to = "W".repeat(20) + "_2";
        assertThat(worldLines(from, to)).containsSubsequence("Backup made in world: " + from,
            "Restoring into world: " + to, "This replaces the current inventory.");
    }

    @ParameterizedTest
    @CsvSource({"en,53", "zh,80", "en,80"})
    void wrappedWorldNamesStayCompleteOnSeparateRows(String language, int length) {
        String from = "a".repeat(length), to = "b".repeat(length);
        row.setWorldName(from);
        var page = (Layout<Boolean>) confirmation.prompt(row, to, false, true);
        var locale = Locale.forLanguageTag(language);
        var scope = TestLayout.scope(page, locale, text -> messages.render(text, locale));
        var root = (Node.Stack<?>) ((UiComponent<?>) page.root()).build(scope);
        int last = -9;
        for (var at : root.layers()) {
            if (at.child() instanceof Node.Label<?> label && at.y() > 36) {
                assertThat(at.y()).isGreaterThanOrEqualTo(last + 9);
                assertThat(scope.width(label.text(), label.size(), false)).isLessThanOrEqualTo(288 - at.x());
                last = at.y();
            }
        }
        assertThat(last).isLessThanOrEqualTo(126);
        var drawing = TestLayout.record(page, scope);
        assertThat(String.join("", drawing.lines())).contains(from, to);
        assertThat(drawing.targets()).filteredOn(t -> t.clickable()).hasSize(2);
    }

    private List<String> worldLines(String from, String to) {
        row.setWorldName(from);
        var page = (Layout<Boolean>) confirmation.prompt(row, to, false, true);
        var scope = TestLayout.scope(page, Locale.ENGLISH, text -> messages.render(text, viewer));
        return TestLayout.record(page, scope).lines();
    }

    @Test
    void successResult() {
        UiSession<Boolean> session = open(row);
        answer(true);
        assertThat(fixture.restoredTo).isSameAs(target);
        assertThat(fixture.restored).isSameAs(row);
        assertThat(session.isOpen()).isFalse();
        assertMessage(viewer, "backup.message.force_restored");
    }

    @Test
    void successNotifiesTarget() {
        open(row);
        answer(true);
        assertMessage(target, "backup.message.restored_by_admin", Arg.string("admin", "Admin"));
    }

    @Test
    void successSamePersonDoesNotNotifyTwice() {
        open(rowFor(viewer));
        answer(true);
        assertThat(fixture.restoredTo).isSameAs(viewer);
        assertMessage(viewer, "backup.message.force_restored");
        assertThat(viewer.nextComponentMessage()).isNull();
    }

    @Test
    void logsWarning() {
        try (var log = new BackupTestLog()) {
            open(row);
            dialogs.answer(true);
            answer(true);
            assertThat(log.messages(Level.WARNING)).containsExactly(ConsoleText.render(messages,
                "backup.log.force_restored", Arg.string("admin", "Admin"), Arg.string("id", row.getId()),
                Arg.string("player", "Target")));
        }
    }

    @Test
    void logsWarningWithPlaceholdersFilled() {
        try (var log = new BackupTestLog()) {
            open(row);
            answer(true);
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
            UiSession<Boolean> session = open(row);
            answer(true);
            assertMessage(viewer, "backup.message." + suffix);
            assertThat(viewer.nextComponentMessage()).isNull();
            assertThat(target.nextComponentMessage()).isNull();
            assertThat(log.messages(Level.WARNING)).isEmpty();
            assertThat(session.isOpen()).isFalse();
        }
    }

    @Test
    void sendsCancelledMessageWithoutRestoring() {
        UiSession<Boolean> session = open(row);
        answer(false);
        assertThat(fixture.restored).isNull();
        assertThat(session.isOpen()).isFalse();
        assertMessage(viewer, "backup.message.restore_cancelled");
    }

    @ParameterizedTest
    @CsvSource({"true,button_confirm,Confirm Force Restore", "false,button_cancel,Cancel"})
    void buttonNames(boolean yes, String suffix, String label) {
        open(row);
        var labelText = yes ? dialogs.dialog().options().getLast().label() : dialogs.dialog().options().getFirst().label();
        assertThat(labelText).isEqualTo(Text.of(messages.key("backup.confirm." + suffix)));
        assertThat(plain(messages.render(labelText, viewer))).isEqualTo(label);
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
            UiSession<Boolean> session = open(row);
            target.setHealth(0);
            target.disconnect();
            answer(true);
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
        assertThat(dialogs.openFor(rejoined)).isFalse();
        assertThat(dialogs.openFor(viewer)).isFalse();
        assertThat(rejoined.getOpenInventory().getTopInventory()).isNull();
        assertThat(viewer.getOpenInventory().getTopInventory()).isNull();
    }

    @Test
    void targetRejoinsBeforeConfirmDoesNotRestoreToTheNewConnection() {
        try (var log = new BackupTestLog()) {
            UiSession<Boolean> session = open(row);
            target.disconnect();
            var rejoined = new PlayerMock(server, "Target", target.getUniqueId());
            server.addPlayer(rejoined);
            drain(rejoined);
            answer(true);
            assertThat(fixture.restored).isNull();
            assertMessage(viewer, "backup.message.player_offline", Arg.string("player", "Target"));
            assertThat(rejoined.nextComponentMessage()).isNull();
            assertThat(log.messages(Level.WARNING)).isEmpty();
            assertThat(session.isOpen()).isFalse();
        }
    }

    @Test
    void displaysOnlyBackupDetailsForVerifiedBackup() {
        confirmation.open(viewer, row, true);
        assertThat(body()).containsExactly("Backup Info:", "  Time: " + row.getFormattedTime(), "  Player: Target",
            "This replaces the current inventory.\nArmor, off-hand, ender chest and experience\nare replaced if saved and enabled.");
    }

    @Test
    void displaysWarningAndBackupDetails() {
        open(row);
        assertThat(body()).contains("Warning: Backup Corrupted", "Checksum verification failed for this backup",
            "  Time: " + row.getFormattedTime(), "  Player: Target", "Force restore may result in item loss or corruption!");
    }

    private List<String> body() {
        return dialogs.dialog().body().stream().map(line -> plain(messages.render(line, viewer))).toList();
    }

    @ParameterizedTest
    @EnumSource(CloseReason.class)
    void closedDialogCannotRestore(CloseReason reason) {
        open(row);
        dialogs.dismiss(reason);
        answer(true);
        assertThat(fixture.restored).isNull();
        assertThat(viewer.nextComponentMessage()).isNull();
    }

    @Test
    void disconnectAfterAnswerDiscardsRestore() {
        open(row);
        dialogs.answer(true);
        viewer.disconnect();
        time.advanceTicks(2);
        assertThat(fixture.restored).isNull();
    }

    @Test
    void opensConfirmationForTheViewer() {
        var session = open(row);
        assertThat(session.viewer()).isSameAs(viewer);
        assertThat(session.isOpen()).isTrue();
        assertThat(viewer.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
        assertThat(dialogs.dialog().explicitTheme()).isSameAs(com.ultikits.ultitools.ui.layout.Theme.DARK);
        assertThat(dialogs.dialog().title()).isEqualTo(Text.of(messages.key("backup.confirm.title")));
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
        fixture.stored = metadata;
        return metadata;
    }

    private UiSession<Boolean> open(BackupMetadata metadata) {
        var session = confirmation.open(viewer, metadata);
        assertThat(session).isNotNull();
        time.advanceTicks(1);
        return session;
    }

    private void answer(boolean yes) {
        dialogs.answer(yes);
        new DialogSteps(null, time, viewer).settle();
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
        private BackupMetadata stored;
        @Override public BackupMetadata getBackup(String id) { return stored; }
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
