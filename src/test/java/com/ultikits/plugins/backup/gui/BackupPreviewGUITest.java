package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.BackupTestLog;
import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupContent;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.text.ConsoleText;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.item.ItemRenderer;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.text.MessageAssertions;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.GridSlot;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Files;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config =
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false"))
class BackupPreviewGUITest {
    @Autowired private BackupService backups;
    @Autowired private BackupPreviewGUI preview;
    @Autowired private Messages messages;
    @Autowired private ItemRenderer renderer;
    private ServerMock server;
    private PlayerMock viewer;
    private TestTime time;
    private GridSession session;

    @BeforeEach
    void setUp(ServerMock mockServer) {
        server = mockServer;
        viewer = server.addPlayer("Viewer");
        viewer.setLocale(Locale.ENGLISH);
        time = new TestTime(server);
        while (viewer.nextComponentMessage() != null) {
            continue;
        }
    }

    @Test
    void createsSixRowInventory() {
        open(populatedBackup());
        assertThat(top().getSize()).isEqualTo(54);
    }

    @Test
    void exposesViewer() {
        open(populatedBackup());
        assertThat(session.viewer()).isSameAs(viewer);
    }

    @Test
    void showsMetadataForThisBackup() {
        BackupMetadata backup = populatedBackup();
        open(backup);
        assertThat(session.current().title()).isEqualTo(Text.of(
            messages.key("backup.preview.title"), Arg.string("time", backup.getFormattedTime())));
    }

    @ParameterizedTest
    @ValueSource(ints = {45, 46, 47})
    void tabSlotsSelectTheCorrespondingSection(int slot) {
        open(populatedBackup());
        click(slot);
        assertSection(slot);
    }

    @Test
    void closeButton() {
        open(populatedBackup());
        click(53);
        assertThat(session.isOpen()).isFalse();
        assertThat(viewer.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 10, 44, 48, 52})
    void otherSlotsDoNotSwitchTabsOrTransferItems(int slot) {
        open(populatedBackup());
        var previous = session.current();
        assertThat(click(slot).isCancelled()).isTrue();
        assertThat(session.current()).isSameAs(previous);
        assertSection(45);
        assertThat(viewer.getItemOnCursor().getType().isAir()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"45,46", "45,47", "46,45", "46,47", "47,45", "47,46"})
    void switchBetweenEachPairOfTabs(int source, int destination) {
        open(populatedBackup());
        click(source);
        assertSection(source);
        click(destination);
        assertSection(destination);
    }

    @ParameterizedTest
    @ValueSource(ints = {45, 46, 47})
    void selectingActiveTabKeepsItsContents(int slot) {
        open(populatedBackup());
        click(slot);
        click(48);
        click(slot);
        assertSection(slot);
        assertThat(session.isOpen()).isTrue();
    }

    @Test
    void nullContentDoesNotOpenAndSendsError() {
        assertThat(preview.open(viewer, BackupMetadata.builder().build())).isNull();
        time.advanceTicks(1);
        assertThat(viewer.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
        new MessageAssertions(messages).assertMessage(viewer, messages.key("backup.message.load_failed"));
    }

    @Test
    void successfulOpenShowsDecodedItems() {
        open(populatedBackup());
        assertThat(session.isOpen()).isTrue();
        assertSection(45);
    }

    @Test
    void logsUnreadablePartAndShowsItEmpty() throws Exception {
        BackupMetadata row = fixture(BackupContent.builder().inventoryContents("inv-data").build());
        try (var log = new BackupTestLog()) {
            open(row);
            var expected = ConsoleText.render(messages, "backup.log.preview_unreadable",
                Arg.string("id", row.getId()), Arg.string("part", "inventory"));
            assertThat(log.messages(Level.WARNING)).containsExactly(expected);
            assertThat(log.records(Level.WARNING).getFirst().getThrown())
                .isInstanceOf(BackupContent.UnreadablePartException.class);
            assertThat(session.isOpen()).isTrue();
            assertDisplayEmpty();
        }
    }

    @Test
    void readableContentLogsNothing() throws Exception {
        BackupMetadata row = fixture(BackupContent.builder().inventoryContents("").armorContents("")
            .offhandItem("").enderchestContents("").build());
        try (var log = new BackupTestLog()) {
            open(row);
            assertDisplayEmpty();
            assertThat(log.messages(Level.WARNING)).isEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {45, 46, 47})
    void absentContentsShowEmptyWithoutFailing(int slot) throws Exception {
        open(fixture(BackupContent.builder().build()));
        click(slot);
        assertThat(session.isOpen()).isTrue();
        assertDisplayEmpty();
    }

    @ParameterizedTest
    @CsvSource({"false, Level: not backed up", "true, Level: 17"})
    void experienceLineDistinguishesMissingFromCaptured(boolean captured, String label) throws Exception {
        open(fixture(BackupContent.builder().experienceCaptured(captured).expLevel(17).build()));
        var info = session.current().item(GridSlot.ofIndex(49)).orElseThrow().icon();
        var shown = renderer.render(info, viewer).getData(DataComponentTypes.LORE).lines().get(2);
        Text expected = captured ? Text.of(messages.key("backup.preview.info_level"), Arg.number("level", 17))
            : Text.of(messages.key("backup.preview.info_level_not_saved"));
        assertThat(shown).isEqualTo(messages.render(expected, viewer).decoration(TextDecoration.ITALIC, false));
        assertThat(PlainTextComponentSerializer.plainText().serialize(shown)).isEqualTo(label);
    }

    private BackupMetadata populatedBackup() {
        viewer.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        viewer.getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));
        viewer.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
        viewer.getEnderChest().setItem(2, new ItemStack(Material.EMERALD, 7));
        BackupMetadata metadata = backups.createBackup(viewer, "MANUAL");
        viewer.getInventory().clear();
        return metadata;
    }

    private BackupMetadata fixture(BackupContent content) throws Exception {
        BackupMetadata metadata = BackupMetadata.builder()
            .playerUuid(viewer.getUniqueId().toString()).playerName(viewer.getName()).worldName("world")
            .serverId(Files.readString(backups.getBackupsDirectory().toPath().resolveSibling("backup-server-id")))
            .filePath("backups/test-" + UUID.randomUUID() + ".yml").build();
        metadata.setId("preview-test");
        Files.createDirectories(metadata.getBackupFile().toPath().getParent());
        metadata.setChecksum(content.saveToFile(metadata.getBackupFile()));
        return metadata;
    }

    private void open(BackupMetadata row) {
        session = preview.open(viewer, row);
        assertThat(session).isNotNull();
        time.advanceTicks(1);
    }

    private void assertSection(int active) {
        for (int slot : new int[]{45, 46, 47}) {
            assertThat(top().getItem(slot).getType()).isEqualTo(slot == active
                ? Material.LIME_STAINED_GLASS_PANE : Material.WHITE_STAINED_GLASS_PANE);
        }
        switch (active) {
            case 45 -> assertThat(top().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
            case 46 -> {
                assertThat(top().getItem(3)).isEqualTo(new ItemStack(Material.IRON_HELMET));
                assertThat(top().getItem(44)).isEqualTo(new ItemStack(Material.SHIELD));
            }
            case 47 -> assertThat(top().getItem(2)).isEqualTo(new ItemStack(Material.EMERALD, 7));
            default -> throw new AssertionError(active);
        }
    }

    private void assertDisplayEmpty() {
        for (int slot = 0; slot < 45; slot++) {
            assertThat(top().getItem(slot)).satisfiesAnyOf(item -> assertThat(item).isNull(),
                item -> assertThat(item.getType().isAir()).isTrue());
        }
    }

    private InventoryClickEvent click(int slot) {
        var event = new InventoryClickEvent(viewer.getOpenInventory(), InventoryType.SlotType.CONTAINER,
            slot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(event);
        time.advanceTicks(2);
        return event;
    }

    private Inventory top() {
        return viewer.getOpenInventory().getTopInventory();
    }
}
