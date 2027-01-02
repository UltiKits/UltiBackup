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
import com.ultikits.ultitools.ui.layout.Node;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.format.NamedTextColor;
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

import com.ultikits.ultitools.testkit.ui.TestLayout;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config =
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false"))
class BackupPreviewGUITest {
    @Autowired private BackupService backups;
    @Autowired private BackupPreviewGUI preview;
    @Autowired private Messages messages;
    @Autowired private UiService ui;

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
        assertThat(steps.hints()).contains("01 · 1 × block.minecraft.stone", "04 · 4 × block.minecraft.stone", "06 · 6 × block.minecraft.stone");
        permission.setPermission("ultibackup.admin", false);
        steps.hit("tab-ENDER_CHEST");
        assertThat(session.isOpen()).isFalse();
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
        assertThat(steps.hints().getLast()).contains("crossbow", "Disguised", "Lore");
        assertThat(String.join(" ", lines())).doesNotContain("Disguised", "item.minecraft.");
        assertThat(PreviewIcons.draw(Material.CROSSBOW).toString()).contains("BOW").doesNotContain("CROSSBOW");
        for (var type : List.of(Material.SHIELD, Material.CHEST, Material.RED_BED, Material.PLAYER_HEAD, Material.WHITE_BANNER))
            assertThat(PreviewIcons.draw(type)).isInstanceOf(com.ultikits.ultitools.ui.layout.Node.Stack.class);
    }

    @Test
    void bundleShowsTenColoredContentsAndRemainingCount() throws Exception {
        var bag = new ItemStack(Material.BUNDLE);
        var meta = (org.bukkit.inventory.meta.BundleMeta) bag.getItemMeta();
        for (int i = 0; i < 27; i++) {
            var diamond = new ItemStack(Material.DIAMOND);
            var inner = diamond.getItemMeta();
            inner.displayName(Component.text("Treasure-" + i, NamedTextColor.AQUA));
            diamond.setItemMeta(inner);
            meta.addItem(diamond);
        }
        bag.setItemMeta(meta);
        var hint = GsonComponentSerializer.gson().serialize(preview.describe(viewer, bag, Text.plain("01")));
        assertThat(hint).contains("\"translate\":\"item.minecraft.diamond\"", "Treasure-0", "aqua", "item.container.more_items");
        assertThat(hint).contains("Treasure-9", "17").doesNotContain("Treasure-10");
        assertThat(hint.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSizeLessThan(4000);
        for (int i = 0; i < 36; i++) viewer.getInventory().setItem(i, bag);
        open(backups.createBackup(viewer, "MANUAL"));
        assertThat(steps.hints()).hasSize(36);
    }

    @Test
    void coloredComponentsStayInGrid() {
        var item = new ItemStack(Material.DIAMOND);
        var meta = item.getItemMeta();
        var lore = Component.text();
        for (int i = 0; i < 30; i++)
            lore.append(Component.text("x", i % 2 == 0 ? NamedTextColor.AQUA : NamedTextColor.RED));
        meta.lore(List.of(lore.build()));
        item.setItemMeta(meta);
        var hint = preview.describe(viewer, item, Text.plain("01"));
        assertThat(PlainTextComponentSerializer.plainText().serialize(hint)).hasSizeLessThan(100);
        assertThat(GsonComponentSerializer.gson().serialize(hint).length() * 36).isGreaterThan(24000);
        for (int i = 0; i < 36; i++) viewer.getInventory().setItem(i, item);
        open(backups.createBackup(viewer, "MANUAL"));
        assertThat(steps.hints()).hasSize(36);
    }

    @Test
    void largeHintsKeepNamesAndPagedFallback() throws Exception {
        var item = new ItemStack(Material.DIAMOND);
        var meta = item.getItemMeta();
        meta.displayName(Component.text("X".repeat(80) + "last"));
        meta.lore(List.of(Component.text("Y".repeat(7200))));
        item.setItemMeta(meta);
        for (int i = 0; i < 36; i++) viewer.getInventory().setItem(i, item);
        var layout = capture(backups.createBackup(viewer, "MANUAL"));
        assertThat(steps.hints()).hasSize(36).allMatch(h -> h.contains("last"));
        var plain = (Choice<?>) layout.fallback();
        assertThat(plain.body().stream().map(t -> messages.render(t, viewer))
            .map(PlainTextComponentSerializer.plainText()::serialize).toList().toString())
            .contains("1 / 4", "...").doesNotContain("last");
        ui.show(viewer, layout.fallback());
        steps.settle();
        assertThat(steps.pages().current(viewer).orElseThrow().body()).contains("1 / 4");
    }

    @ParameterizedTest
    @CsvSource({"1,10", "36,10", "1,21"})
    void equipmentBuildsGridAndProvidesPagedFallback(int count, int lines) throws Exception {
        var item = new ItemStack(Material.DIAMOND_CHESTPLATE);
        var meta = item.getItemMeta();
        meta.addEnchant(org.bukkit.enchantments.Enchantment.PROTECTION, 4, true);
        meta.lore(java.util.stream.IntStream.rangeClosed(1, lines)
            .mapToObj(i -> Component.text("Ancient armor description line " + i, NamedTextColor.GREEN)).toList());
        item.setItemMeta(meta);
        for (int i = 0; i < count; i++) viewer.getInventory().setItem(i, item);
        var layout = capture(backups.createBackup(viewer, "MANUAL"));
        assertThat(steps.hints()).hasSize(count);
        for (var hint : List.of(steps.hints().getFirst(), plainHint(layout))) {
            assertThat(hint).containsIgnoringCase("protection").contains("description line 10");
            if (lines > 20) assertThat(hint).contains("description line 20", "…", (lines - 20) + " more").doesNotContain("description line 21");
        }
        if (count == 36) {
            ui.show(viewer, layout.fallback());
            steps.settle();
            assertThat(steps.pages().layout(viewer)).isEmpty();
            assertThat(steps.pages().current(viewer).orElseThrow().body()).contains("1 / 4");
        }
    }

    private String plainHint(Layout<?> layout) {
        var label = ((Choice<?>) layout.fallback()).body().stream().map(t -> messages.render(t, viewer))
            .filter(c -> c.hoverEvent() != null).findFirst().orElseThrow();
        return PlainTextComponentSerializer.plainText().serialize((Component) label.hoverEvent().value());
    }

    @Test
    void fullShulkerStaysInGrid() throws Exception {
        var box = new ItemStack(Material.SHULKER_BOX);
        var meta = (org.bukkit.inventory.meta.BlockStateMeta) box.getItemMeta();
        var state = (org.bukkit.block.ShulkerBox) meta.getBlockState();
        var contents = java.util.Arrays.stream(Material.values()).filter(m -> !m.isLegacy() && m.isItem() && m.isBlock() && !m.isAir())
            .limit(27).map(ItemStack::new).toArray(ItemStack[]::new);
        state.getSnapshotInventory().setContents(contents);
        meta.setBlockState(state);
        box.setItemMeta(meta);
        viewer.getInventory().setItem(0, box);
        var layout = capture(backups.createBackup(viewer, "MANUAL"));
        assertThat(steps.hints()).hasSize(1);
        // MockBukkit's plain flattener still knows only the old shulker key.
        var scope = TestLayout.scope(layout, viewer.locale(), text -> messages.render(text, viewer));
        var root = (Node.Stack<?>) ((com.ultikits.ultitools.ui.layout.UiComponent<?>) layout.root()).build(scope);
        var cell = root.layers().stream().map(at -> at.child()).filter(Node.Target.class::isInstance)
            .map(Node.Target.class::cast).findFirst().orElseThrow();
        var label = ((Choice<?>) layout.fallback()).body().stream().map(t -> messages.render(t, viewer))
            .filter(c -> c.hoverEvent() != null).findFirst().orElseThrow();
        for (var hint : List.of(messages.render(cell.hint(), viewer), (Component) label.hoverEvent().value())) {
            assertThat(GsonComponentSerializer.gson().serialize(hint))
                .contains("\"translate\":\"item.container.more_items\"", "17").doesNotContain("container.shulkerBox.more");
        }
    }

    @Test
    void nativeHintsRetainClientTranslationsAndRemoveActions() {
        var item = spy(new ItemStack(Material.LINGERING_POTION));
        var author = Component.text("Writer").hoverEvent(Component.text("hidden"))
            .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/hidden"));
        doReturn(List.of(Component.translatable("item.minecraft.lingering_potion.effect.swiftness"),
            Component.text("0:45"), Component.translatable("book.byAuthor", author)))
            .when(item).computeTooltipLines(any(), eq(viewer));
        var json = GsonComponentSerializer.gson().serialize(preview.describe(viewer, item, Text.plain("01")));
        assertThat(json).contains("item.minecraft.lingering_potion.effect.swiftness", "0:45", "book.byAuthor", "Writer")
            .doesNotContain("hidden", "click_event", "hover_event");
    }

    @Test
    void iconsCoverAllItemsAndUseGoldenApple() {
        assertThat(PreviewIcons.supportsFallback("7.15.1")).isFalse();
        assertThat(PreviewIcons.supportsFallback("7.15.2")).isTrue();
        assertThat(PreviewIcons.supportsFallback("7.16.0")).isTrue();
        for (var type : Material.values())
            if (!type.isLegacy() && type.isItem() && !type.isAir()) assertThat(PreviewIcons.draw(type)).isNotNull();
        assertThat(PreviewIcons.draw(Material.ENCHANTED_GOLDEN_APPLE).toString()).contains("GOLDEN_APPLE").doesNotContain("ENCHANTED");
    }

    @ParameterizedTest
    @CsvSource({"POTION,f82423", "SPLASH_POTION,2552a5", "LINGERING_POTION,cd5cab", "TIPPED_ARROW,4e9331"})
    void potionsAndTippedArrowsUseTheirOwnColor(Material type, String hex) throws Exception {
        int rgb = Integer.parseInt(hex, 16);
        // MockBukkit does not compute a potion's color and drops a custom one when it reads an item back.
        var item = spy(new ItemStack(type));
        var meta = spy((org.bukkit.inventory.meta.PotionMeta) item.getItemMeta());
        doReturn(org.bukkit.Color.fromRGB(rgb)).when(meta).computeEffectiveColor();
        doReturn(meta).when(item).getItemMeta();
        var row = backups.createBackup(viewer, "MANUAL");
        var content = spy(backups.loadBackupContent(row));
        var items = new ItemStack[36];
        java.util.Arrays.fill(items, item);
        doReturn(items).when(content).getInventoryItems();
        var service = mock(BackupService.class);
        when(service.loadBackupContent(row)).thenReturn(content);
        var field = BackupPreviewGUI.class.getDeclaredField("backupService");
        field.setAccessible(true);
        field.set(preview, service);
        Layout<?> layout;
        try { layout = capture(row); } finally { field.set(preview, backups); }
        var scope = TestLayout.scope(layout, viewer.locale(), text -> messages.render(text, viewer));
        var root = ((com.ultikits.ultitools.ui.layout.UiComponent<?>) layout.root()).build(scope);
        String json = new com.google.gson.Gson().toJson(BackupGUITest.tree(root, scope, 288, 162));
        System.out.println("Preview layout JSON " + type + " " + json.length());
        assertThat(json.length()).isLessThan(160 * 1024);
        assertThat(json).contains("\"fill\":" + rgb, type == Material.TIPPED_ARROW ? "ARROW" : type.name()).doesNotContain("TIPPED_ARROW");
        assertThat(steps.hints()).hasSize(36);
    }

    @Test
    void longPanelLabelsKeepTabs() throws Exception {
        var layout = capture(backups.createBackup(viewer, "MANUAL"));
        var scope = TestLayout.scope(layout, viewer.locale(), t -> t instanceof Text.Translated
            ? Component.text("&n&o&mLong label ".repeat(20) + "\nmore").decorate(TextDecoration.UNDERLINED)
            : messages.render(t, viewer));
        var custom = TestLayout.record(layout, scope);
        assertThat(custom.targets().stream().filter(t -> t.clickable())).hasSize(3);
        assertThat(custom.lines()).allSatisfy(line -> assertThat(line).doesNotContain("&n", "\n"));
    }

    @Test
    void tabsRecheckTheRecordWithoutReloadingTheFile() throws Exception {
        var row = backups.createBackup(viewer, "MANUAL");
        var field = BackupPreviewGUI.class.getDeclaredField("backupService");
        field.setAccessible(true);
        var service = spy(backups);
        field.set(preview, service);
        try {
            open(row);
            steps.hit("tab-ARMOR");
            steps.hit("tab-INVENTORY");
            verify(service).loadBackupContent(row);
            verify(service, times(2)).getBackup(row.getId());
        } finally {
            field.set(preview, backups);
        }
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
    void uncapturedArmorIsNotAnEmptyInventory() {
        backups.getConfig().setBackupArmor(false);
        try { open(backups.createBackup(viewer, "MANUAL")); }
        finally { backups.getConfig().setBackupArmor(true); }
        steps.hit("tab-ARMOR");
        assertThat(lines()).contains("Not backed up").doesNotContain("No items");
    }

    @Test
    void nullContentDoesNotOpenAndSendsError() {
        assertThat(preview.open(viewer, BackupMetadata.builder().playerUuid(viewer.getUniqueId().toString()).build())).isNull();
        time.advanceTicks(1);
        new MessageAssertions(messages).assertMessage(viewer, messages.key("backup.message.load_failed"));
    }

    @Test
    void logsUnreadablePartAndDistinguishesMissing() throws Exception {
        BackupMetadata row = fixture(BackupContent.builder().inventoryContents("inv-data").build());
        try (var log = new BackupTestLog()) {
            open(row);
            var expected = ConsoleText.render(messages, "backup.log.preview_unreadable",
                Arg.string("id", row.getId()), Arg.string("part", "inventory"));
            assertThat(log.messages(Level.WARNING)).containsExactly(expected);
            assertThat(log.records(Level.WARNING).getFirst().getThrown())
                .isInstanceOf(BackupContent.UnreadablePartException.class);
            assertThat(session.isOpen()).isTrue();
            assertThat(lines()).contains("Could not read this section").doesNotContain("No items");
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
            .containsIgnoringCase("mending").containsIgnoringCase("unbreaking");
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void fullEnchantedShulkerPage(String language) throws Exception {
        viewer.setLocale(Locale.forLanguageTag(language));
        var box = new ItemStack(Material.SHULKER_BOX);
        box.addUnsafeEnchantment(org.bukkit.enchantments.Enchantment.UNBREAKING, 3);
        for (int i = 0; i < 36; i++) viewer.getInventory().setItem(i, box.clone());
        var row = backups.createBackup(viewer, "MANUAL");
        var layout = capture(row);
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
        assertThat(String.join(" ", lines())).doesNotContain("item.minecraft.", "block.minecraft.", "enchantment.minecraft.");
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

    private Layout<?> capture(BackupMetadata row) throws Exception {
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
        return captured.get();
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void translationsAndStylesReachBothPreviews(String language) throws Exception {
        viewer.setLocale(Locale.forLanguageTag(language));
        var pick = new ItemStack(Material.DIAMOND_PICKAXE);
        var meta = pick.getItemMeta();
        meta.addEnchant(org.bukkit.enchantments.Enchantment.EFFICIENCY, 3, true);
        var nested = Component.text("precious", NamedTextColor.GOLD).decorate(TextDecoration.UNDERLINED);
        meta.lore(List.of(Component.text("lore", NamedTextColor.GREEN).decorate(TextDecoration.ITALIC)
            .append(Component.translatable("chat.type.text", nested, Component.text("note")))));
        pick.setItemMeta(meta);
        viewer.getInventory().setItem(0, pick);
        var layout = capture(backups.createBackup(viewer, "MANUAL"));
        var scope = com.ultikits.ultitools.testkit.ui.TestLayout.scope(layout, viewer.locale(), text -> messages.render(text, viewer));
        assertThat(steps.hints()).hasSize(1);
        assertThat(String.join(" ", lines())).doesNotContain("item.minecraft.", "enchantment.minecraft.");
        var root = (Node.Stack<?>) ((com.ultikits.ultitools.ui.layout.UiComponent<?>) layout.root()).build(scope);
        var cell = root.layers().stream().map(at -> at.child()).filter(Node.Target.class::isInstance)
            .map(Node.Target.class::cast).findFirst().orElseThrow();
        var icon = (Node.Stack<?>) cell.child();
        assertThat(icon.width()).isEqualTo(17);
        assertThat(icon.height()).isEqualTo(16);
        var packed = GsonComponentSerializer.gson().serialize(messages.render(cell.hint(), viewer));
        var body = ((Choice<?>) layout.fallback()).body().stream().map(t -> messages.render(t, viewer))
            .filter(c -> c.hoverEvent() != null).findFirst().orElseThrow();
        var plain = GsonComponentSerializer.gson().serialize((Component) body.hoverEvent().value());
        for (var hint : List.of(packed, plain)) {
            assertThat(hint).contains("\"translate\":\"item.minecraft.diamond_pickaxe\"", "green", "gold",
                "\"translate\":\"enchantment.minecraft.efficiency\"", "precious").doesNotContain("\"text\":\"item.minecraft.");
        }
        assertThat(packed).doesNotContain("\"italic\":true", "\"underlined\":true");
        assertThat(plain).contains("\"italic\":true", "\"underlined\":true");
        assertThat(GsonComponentSerializer.gson().serialize(body.hoverEvent(null)))
            .contains("\"translate\":\"item.minecraft.diamond_pickaxe\"");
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
