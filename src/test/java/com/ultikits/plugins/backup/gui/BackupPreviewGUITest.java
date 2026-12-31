package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.BackupTestLog;
import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupContent;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.text.ConsoleText;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.text.MessageAssertions;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.*;
import com.ultikits.ultitools.testkit.ui.TestDialogs;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import static org.mockito.Mockito.*;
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
    @Autowired private BackupGUI browser;
    @Autowired private Messages messages;

    private ServerMock server;
    private PlayerMock viewer;
    private TestTime time;
    private UiSession<Ack> session;
    private DialogSteps steps;

    @BeforeEach
    void setUp(ServerMock mockServer, TestDialogs pages) {
        server = mockServer;
        viewer = server.addPlayer("Viewer");
        viewer.setLocale(Locale.ENGLISH);
        time = new TestTime(server);
        viewer.addAttachment(server.getPluginManager().getPlugin("UltiTools"), "ultibackup.use", true);
        steps = new DialogSteps(pages, time, viewer);
        while (viewer.nextComponentMessage() != null) {
            continue;
        }
    }

    private java.util.List<String> lines() {
        return steps.pages().layout(viewer).orElseThrow().lines();
    }

    @Test
    void pagesKeepSeparateStacksAndRecheckAdmin() {
        var owner = server.addPlayer("Owner");
        for (int i = 0; i < 6; i++) owner.getInventory().setItem(i, new ItemStack(Material.STONE, i + 1));
        var permission = viewer.addAttachment(server.getPluginManager().getPlugin("UltiTools"), "ultibackup.admin", true);
        open(backups.createBackup(owner, "MANUAL"));
        assertThat(steps.hints()).contains("01 · 1 × stone", "04 · 4 × stone", "06 · 6 × stone");
        permission.setPermission("ultibackup.admin", false);
        steps.hit("tab-ENDER_CHEST");
        assertThat(session.isOpen()).isFalse();
    }

    @Test
    void unsupportedPreviewUsesReadOnlyChest() throws Exception {
        viewer.getInventory().setItem(3, new ItemStack(Material.DIAMOND, 2));
        backups.createBackup(viewer, "MANUAL");
        var field = BackupPreviewGUI.class.getDeclaredField("ui");
        field.setAccessible(true);
        var original = (UiService) field.get(preview);
        var unsupported = mock(UiSession.class);
        when(unsupported.result()).thenReturn(CompletableFuture.completedFuture(new UiResult.Closed<>(CloseReason.UNSUPPORTED)));
        var chest = new java.util.concurrent.atomic.AtomicReference<GridSession>();
        field.set(preview, java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{UiService.class},
            (proxy, method, args) -> {
                if (method.getName().equals("page")) return unsupported;
                var result = method.invoke(original, args);
                if (result instanceof GridSession grid) chest.set(grid);
                return result;
            }));
        var browserUi = BackupGUI.class.getDeclaredField("ui");
        browserUi.setAccessible(true);
        var oldBrowser = browserUi.get(browser);
        browserUi.set(browser, field.get(preview));
        try {
            browser.open(viewer, viewer.getUniqueId(), viewer.getName());
            steps.settle();
            assertThat(chest.get()).isNotNull();
            assertThat(viewer.getOpenInventory().getTopInventory().getItem(0).getType()).isEqualTo(Material.PAPER);
            click(0);
            assertThat(chest.get().isOpen()).isTrue();
            assertThat(chest.get().current().bindings().values()).hasSize(45).allMatch(b -> b.mode() == BindingMode.VIEW);
            assertThat(viewer.getOpenInventory().getTopInventory().getItem(3)).isEqualTo(new ItemStack(Material.DIAMOND, 2));
            assertThat(click(3).isCancelled()).isTrue();
            click(46);
            assertThat(viewer.getOpenInventory().getTopInventory().getItem(3).isEmpty()).isTrue();
            chest.get().close();
        } finally {
            browserUi.set(browser, oldBrowser);
            field.set(preview, original);
        }
    }

    private org.bukkit.event.inventory.InventoryClickEvent click(int slot) {
        var event = new org.bukkit.event.inventory.InventoryClickEvent(viewer.getOpenInventory(),
            org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, slot,
            org.bukkit.event.inventory.ClickType.LEFT, org.bukkit.event.inventory.InventoryAction.PICKUP_ALL);
        server.getPluginManager().callEvent(event);
        steps.settle();
        return event;
    }

    @Test
    void decoratedNestedLoreAndSpecialModelsStayInPanel() {
        var item = new ItemStack(Material.CROSSBOW);
        var meta = item.getItemMeta();
        meta.displayName(Component.text("Disguised"));
        meta.lore(List.of(Component.text("Lore ").decorate(TextDecoration.ITALIC).append(
            Component.translatable("item.minecraft.diamond", Component.text("nested").decorate(TextDecoration.UNDERLINED))
                .decorate(TextDecoration.STRIKETHROUGH))));
        item.setItemMeta(meta);
        viewer.getInventory().setItem(0, item);
        viewer.getInventory().setItem(9, new ItemStack(Material.SHIELD));
        open(backups.createBackup(viewer, "MANUAL"));
        assertThat(steps.hints()).hasSize(2);
        assertThat(steps.hints().getLast()).contains("crossbow", "Disguised", "Lore", "nested").doesNotContain("item.minecraft.");
        assertThat(String.join(" ", lines())).doesNotContain("Disguised", "item.minecraft.");
        assertThat(PreviewIcons.draw(Material.CROSSBOW).toString()).contains("BOW").doesNotContain("CROSSBOW");
        for (var type : List.of(Material.SHIELD, Material.CHEST, Material.RED_BED, Material.PLAYER_HEAD, Material.WHITE_BANNER))
            assertThat(PreviewIcons.draw(type)).isInstanceOf(com.ultikits.ultitools.ui.layout.Node.Stack.class);
    }

    @Test
    void largeHintsUsePagedDialogAndKeepNames() {
        var item = new ItemStack(Material.DIAMOND);
        var meta = item.getItemMeta();
        meta.displayName(Component.text("X".repeat(80) + "last"));
        meta.lore(List.of(Component.text("Y".repeat(720))));
        item.setItemMeta(meta);
        for (int i = 0; i < 36; i++) viewer.getInventory().setItem(i, item);
        open(backups.createBackup(viewer, "MANUAL"));
        assertThat(steps.pages().layout(viewer)).isEmpty();
        var shown = steps.pages().current(viewer).orElseThrow();
        assertThat(shown.body().toString()).contains("1 / 4", "...").doesNotContain("last");
    }

    @Test
    void emptyTabsAndRepeatedSelection() {
        open(backups.createBackup(viewer, "MANUAL"));
        for (String tab : java.util.List.of("ARMOR", "ARMOR", "ENDER_CHEST", "INVENTORY")) {
            steps.hit("tab-" + tab);
            assertThat(lines()).contains("No items");
        }
    }

    @Test
    void nullContentDoesNotOpenAndSendsError() {
        assertThat(preview.open(viewer, BackupMetadata.builder().playerUuid(viewer.getUniqueId().toString()).build())).isNull();
        time.advanceTicks(1);
        new MessageAssertions(messages).assertMessage(viewer, messages.key("backup.message.load_failed"));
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
            assertThat(lines()).contains("No items");
        }
    }

    @Test
    void readableContentLogsNothing() throws Exception {
        BackupMetadata row = fixture(BackupContent.builder().inventoryContents("").armorContents("")
            .offhandItem("").enderchestContents("").build());
        try (var log = new BackupTestLog()) {
            open(row);
            assertThat(lines()).contains("No items");
            assertThat(log.messages(Level.WARNING)).isEmpty();
        }
    }

    @ParameterizedTest
    @CsvSource({"false, Level: not backed up", "true, Level: 17"})
    void experienceLineDistinguishesMissingFromCaptured(boolean captured, String label) throws Exception {
        open(fixture(BackupContent.builder().experienceCaptured(captured).expLevel(17).build()));
        assertThat(lines()).contains(label);
    }

    @Test
    void namedToolAndStoredBookEnchantments() {
        var sword = new ItemStack(Material.DIAMOND_SWORD);
        var meta = (org.bukkit.inventory.meta.Damageable) sword.getItemMeta();
        meta.displayName(net.kyori.adventure.text.Component.text("My <red> sword").clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/backup")));
        meta.setDamage(10);
        meta.addEnchant(org.bukkit.enchantments.Enchantment.SHARPNESS, 3, true);
        meta.lore(java.util.List.of(net.kyori.adventure.text.Component.text("Line two")));
        sword.setItemMeta(meta);
        var text = preview.describe(viewer, sword, Text.plain("01"));
        assertThat(PlainTextComponentSerializer.plainText().serialize(text)).contains("My <red> sword", "1551/1561", "Line two");
        assertThat(text.children()).allMatch(child -> child.clickEvent() == null);
        assertThat(PlainTextComponentSerializer.plainText().serialize(text)).containsIgnoringCase("sharpness");
        var book = new ItemStack(Material.ENCHANTED_BOOK);
        var stored = (org.bukkit.inventory.meta.EnchantmentStorageMeta) book.getItemMeta();
        stored.addStoredEnchant(org.bukkit.enchantments.Enchantment.MENDING, 1, true);
        stored.addStoredEnchant(org.bukkit.enchantments.Enchantment.UNBREAKING, 3, true);
        book.setItemMeta(stored);
        assertThat(PlainTextComponentSerializer.plainText().serialize(preview.describe(viewer, book, Text.plain("02"))))
            .containsIgnoringCase("mending").containsIgnoringCase("unbreaking").doesNotContain("enchantment.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void fullEnchantedShulkerPage(String language) throws Exception {
        viewer.setLocale(Locale.forLanguageTag(language));
        var box = new ItemStack(Material.SHULKER_BOX);
        box.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.UNBREAKING, 3);
        for (int i = 0; i < 36; i++) viewer.getInventory().setItem(i, box.clone());
        var row = backups.createBackup(viewer, "MANUAL");
        var field = BackupPreviewGUI.class.getDeclaredField("ui");
        field.setAccessible(true);
        var original = (UiService) field.get(preview);
        var captured = new java.util.concurrent.atomic.AtomicReference<Layout<?>>();
        field.set(preview, java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{UiService.class},
            (proxy, method, args) -> {
                if (args[1] instanceof UiPage<?, ?> page) captured.set(first(page));
                return method.invoke(original, args);
            }));
        try { open(row); } finally { field.set(preview, original); }
        var layout = captured.get();
        var scope = com.ultikits.ultitools.testkit.ui.TestLayout.scope(layout, viewer.locale(), text -> messages.render(text, viewer));
        var root = ((com.ultikits.ultitools.ui.layout.UiComponent<?>) layout.root()).build(scope);
        String json = new com.google.gson.Gson().toJson(BackupGUITest.tree(root, scope, 288, 162));
        int bytes = json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        System.out.println("Preview layout JSON " + language + " " + bytes);
        assertThat(bytes).isLessThan(120 * 1024);
        assertThat(steps.hints()).hasSize(36);
        assertThat(steps.hints().getFirst()).startsWith("10 ·");
        assertThat(steps.hints().get(27)).startsWith("01 ·");
        assertThat(steps.keys()).containsExactly("tab-INVENTORY", "tab-ARMOR", "tab-ENDER_CHEST");
        assertThat(json).doesNotContain("item.minecraft.", "block.minecraft.", "enchantment.minecraft.");
        assertThat(json).contains("SHULKER_BOX", "36 · 1", "09 · 1");
        var plain = (Choice<?>) layout.fallback();
        assertThat(plain.title()).isEqualTo(Text.of(messages.key("backup.preview.title"), Arg.string("time", row.getFormattedTime())));
        assertThat(plain.body().stream().map(scope::plain)).anyMatch(line -> line.contains("04 · 1"));
        assertThat(plain.options()).hasSize(4);
        var custom = net.kyori.adventure.text.Component.text("Archive",
            net.kyori.adventure.text.format.NamedTextColor.GREEN);
        var override = com.ultikits.ultitools.testkit.ui.TestLayout.scope(layout, viewer.locale(),
            text -> text.equals(plain.title()) ? custom : messages.render(text, viewer));
        assertThat(override.plain(layout.title())).isEqualTo(custom.content());
        assertThat(com.ultikits.ultitools.testkit.ui.TestLayout.record(layout, override).lines()).contains("Archive", row.getFormattedTime());
        assertThat(layout.title()).isEqualTo(plain.title());
    }

    private <S> Layout<?> first(UiPage<S, ?> page) {
        return (Layout<?>) page.view(page.initial());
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
        steps.settle();
    }

}
