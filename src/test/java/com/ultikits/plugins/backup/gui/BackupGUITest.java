package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.commands.BackupCommand;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.ultitools.annotations.Autowired;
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
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config =
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false"))
class BackupGUITest {
    @Autowired private BackupService storage;
    @Autowired private BackupGUI browser;
    @Autowired private BackupCommand command;
    @Autowired private Messages messages;
    private TestStorage fixture;
    private ServerMock server;
    private PlayerMock viewer;
    private TestTime time;
    private GridSession session;

    @ConfigureTestBeans
    static void replaceStorage(BeanOverrides beans) {
        beans.replace(UltiBackup.class, BackupService.class, new TestStorage());
    }

    @BeforeEach
    void setUp(ServerMock mockServer) {
        fixture = (TestStorage) storage;
        fixture.rows = List.of();
        fixture.afterCreate = List.of();
        fixture.afterDelete = List.of();
        fixture.requestedPlayer = null;
        fixture.createdFor = null;
        fixture.createdReason = null;
        fixture.creations = 0;
        fixture.restored = null;
        server = mockServer;
        viewer = server.addPlayer("Viewer");
        viewer.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.create", true);
        viewer.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.restore", true);
        command.getCooldownValidator().clearCooldowns(viewer.getUniqueId());
        time = new TestTime(server);
        while (viewer.nextComponentMessage() != null) {
            continue;
        }
    }

    @Test
    void startsAtPageZero() {
        open(rows(5));
        assertRow(0, fixture.rows.getFirst());
        assertPage(1, 1);
    }

    @Test
    void noPreviousOnFirst() {
        open(rows(50));
        click(45);
        assertRow(0, fixture.rows.getFirst());
        assertPage(1, 2);
    }

    @Test
    void noPastLastPage() {
        open(rows(10));
        click(53);
        assertRow(0, fixture.rows.getFirst());
        assertPage(1, 1);
    }

    @Test
    void navigateForward() {
        open(rows(50));
        click(53);
        assertRow(0, fixture.rows.get(45));
        assertPage(2, 2);
        assertEmpty(5);
    }

    @Test
    void navigateBack() {
        open(rows(50));
        click(53);
        click(45);
        assertRow(0, fixture.rows.getFirst());
        assertPage(1, 2);
    }

    @Test
    void negativeSlotDoesNotSelectABackup() {
        open(rows(5));
        click(-999);
        assertThat(fixture.restored).isNull();
        assertThat(session.isOpen()).isTrue();
    }

    @Test
    void controlsDoNotSelectABackup() {
        open(rows(50));
        click(45);
        assertThat(fixture.restored).isNull();
        assertThat(session.isOpen()).isTrue();
    }

    @Test
    void slotBeyondCount() {
        open(rows(3));
        assertEmpty(3);
        assertEmpty(10);
        click(3);
        assertThat(fixture.restored).isNull();
    }

    @Test
    void validSlot() {
        open(rows(5));
        click(2);
        assertThat(fixture.restored).isSameAs(fixture.rows.get(2));
    }

    @Test
    void createsFirstBackupFromEmptyBrowser() {
        open(List.of());
        assertEmpty(0);
        BackupMetadata created = rows(1).getFirst();
        fixture.afterCreate = List.of(created);

        assertThat(click(47).isCancelled()).isTrue();

        assertThat(fixture.createdFor).isSameAs(viewer);
        assertThat(fixture.createdReason).isEqualTo("MANUAL");
        new MessageAssertions(messages).assertMessage(viewer, messages.key("backup.message.created"));
        assertRow(0, created);
        assertThat(viewer.getOpenInventory().getTopInventory().getItem(0).getType()).isEqualTo(Material.CHEST);
    }

    @Test
    void repeatedLeftClickIsSuppressedButRightClickStillDispatches() {
        // An administrator's create button for another player has no cooldown of its own.
        viewer.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.admin", true);
        var target = server.addPlayer("ClickTarget");
        session = browser.open(viewer, target.getUniqueId(), target.getName());
        time.advanceTicks(1);
        fireClick(47, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        fireClick(47, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        time.advanceTicks(2);
        assertThat(fixture.creations).isEqualTo(1);

        click(47, ClickType.RIGHT, InventoryAction.PICKUP_HALF);
        assertThat(fixture.creations).isEqualTo(2);
    }

    @Test
    void discardsQueuedCreationIfTheViewerClosesBeforeDispatch() {
        open(List.of());
        assertThat(fireClick(47, ClickType.LEFT, InventoryAction.PICKUP_ALL).isCancelled()).isTrue();
        viewer.closeInventory();
        time.advanceTicks(2);
        assertThat(fixture.creations).isZero();
        assertThat(viewer.nextComponentMessage()).isNull();
    }

    @Test
    void doubleClickDoesNotInvokeTheBackupIcon() {
        open(rows(1));
        assertThat(click(0, ClickType.DOUBLE_CLICK, InventoryAction.COLLECT_TO_CURSOR).isCancelled()).isTrue();
        assertThat(fixture.restored).isNull();
        assertThat(session.isOpen()).isTrue();
        click(0);
        assertThat(fixture.restored).isSameAs(fixture.rows.getFirst());
    }

    @Test
    void refreshesImmutableResults() {
        List<BackupMetadata> original = rows(2);
        open(original);
        BackupMetadata replacement = rows(3).getLast();
        fixture.afterCreate = List.of(replacement);
        click(47);
        assertRow(0, replacement);
        assertEmpty(1);
        viewer.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.delete", true);
        click(0, ClickType.RIGHT, InventoryAction.PICKUP_HALF);
        assertEmpty(0);
        assertThat(original).hasSize(2);
    }

    @Test
    void preservesServiceOwnedList() {
        List<BackupMetadata> shared = new ArrayList<>(rows(2));
        BackupMetadata first = shared.getFirst();
        BackupMetadata second = shared.getLast();
        open(shared);
        fixture.afterCreate = shared;
        click(47);
        assertThat(shared).containsExactly(first, second);
        assertRow(0, first);
        assertRow(1, second);
    }

    @Test
    void reloadsBackups() {
        open(rows(3));
        assertEmpty(4);
        fixture.afterCreate = rows(5);
        click(47);
        assertRow(4, fixture.afterCreate.getLast());
    }

    @Test
    void browserKeepsViewerTargetAndTitle() {
        PlayerMock target = server.addPlayer("Target");
        session = browser.open(viewer, target.getUniqueId(), target.getName());
        time.advanceTicks(1);
        assertThat(session.viewer()).isSameAs(viewer);
        assertThat(fixture.requestedPlayer).isEqualTo(target.getUniqueId());
        assertThat(session.current().title()).isEqualTo(
            Text.of(messages.key("backup.gui.title"), Arg.string("player", "Target")));
    }

    @Test
    void inventoryHasSixRows() {
        open(List.of());
        assertThat(session.current().rows()).isEqualTo(6);
        assertThat(viewer.getOpenInventory().getTopInventory().getSize()).isEqualTo(54);
    }

    private void open(List<BackupMetadata> result) {
        fixture.rows = result;
        session = browser.open(viewer, viewer.getUniqueId(), viewer.getName());
        time.advanceTicks(1);
    }

    private List<BackupMetadata> rows(int count) {
        return IntStream.range(0, count).mapToObj(index -> BackupMetadata.builder()
            .playerUuid(viewer.getUniqueId().toString())
            .playerName(viewer.getName())
            .backupTime(1000L * (index + 1))
            .backupReason("MANUAL")
            .worldName(viewer.getWorld().getName())
            .locationY(64)
            .expLevel(10)
            .build()).toList();
    }

    private InventoryClickEvent click(int slot) {
        return click(slot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
    }

    private InventoryClickEvent click(int slot, ClickType type, InventoryAction action) {
        var event = fireClick(slot, type, action);
        time.advanceTicks(2);
        return event;
    }

    private InventoryClickEvent fireClick(int slot, ClickType type, InventoryAction action) {
        var event = new InventoryClickEvent(viewer.getOpenInventory(), InventoryType.SlotType.CONTAINER,
            slot, type, action);
        server.getPluginManager().callEvent(event);
        return event;
    }

    private void assertRow(int slot, BackupMetadata row) {
        var icon = session.current().item(GridSlot.ofIndex(slot)).orElseThrow().icon();
        assertThat(icon.itemType()).isEqualTo(Material.CHEST.key());
        assertThat(icon.name()).isEqualTo(Text.literal(Component.text(row.getFormattedTime(), NamedTextColor.GOLD)));
    }

    private void assertPage(int page, int total) {
        var icon = session.current().item(GridSlot.ofIndex(49)).orElseThrow().icon();
        assertThat(icon.name()).isEqualTo(Text.of(messages.key("backup.gui.page_indicator"),
            Arg.number("current", page), Arg.number("total", total)));
    }

    private void assertEmpty(int slot) {
        assertThat(session.current().item(GridSlot.ofIndex(slot))).isEmpty();
    }

    private static final class TestStorage extends BackupService {
        private List<BackupMetadata> rows = List.of();
        private List<BackupMetadata> afterCreate = List.of();
        private List<BackupMetadata> afterDelete = List.of();
        private UUID requestedPlayer;
        private Player createdFor;
        private String createdReason;
        private BackupMetadata restored;
        private int creations;

        @Override
        public List<BackupMetadata> getBackups(UUID playerUuid) {
            requestedPlayer = playerUuid;
            return rows;
        }

        @Override
        public void createBackupAsync(Player player, String reason, java.util.function.Consumer<BackupMetadata> callback) {
            createdFor = player;
            createdReason = reason;
            creations++;
            rows = afterCreate;
            callback.accept(BackupMetadata.builder().build());
        }

        @Override
        public RestoreResult restoreBackup(Player player, BackupMetadata metadata) {
            restored = metadata;
            return RestoreResult.NOT_FOUND;
        }

        @Override
        public void deleteBackupAsync(BackupMetadata metadata, java.util.function.Consumer<Boolean> callback) {
            rows = afterDelete;
            callback.accept(true);
        }
    }
}
