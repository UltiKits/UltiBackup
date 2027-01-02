package com.ultikits.plugins.backup.gui;

import com.ultikits.ultitools.ui.*;
import com.ultikits.ultitools.testkit.ui.TestDialogs;
import com.ultikits.ultitools.testkit.ui.TestLayout;
import com.ultikits.ultitools.ui.layout.UiComponent;
import java.lang.reflect.Proxy;
import com.ultikits.plugins.backup.BackupTestLog;
import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.commands.BackupCommand;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.service.StorageFault;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.text.MessageAssertions;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Messages;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import com.ultikits.ultitools.ui.layout.Theme;
import com.ultikits.ultitools.ui.layout.Node;
import java.util.Locale;
import java.util.logging.Level;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config =
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false"))
class BackupMenusTest {
    @Test void opensComponentPage(TestDialogs pages) { assertThat(pages.layout(owner)).isPresent(); }
    private DialogSteps steps;
    @Autowired private ForceRestoreConfirmPage confirmation;
    @Autowired private BackupGUI browser;
    @Autowired private BackupCommand command;
    @Autowired private BackupService backups;
    @Autowired private BackupConfig config;
    @Autowired private Messages messages;
    private PlayerMock owner;
    private TestTime time;
    private BackupMetadata saved;

    @BeforeEach
    void openBrowser(ServerMock server, TestDialogs pages) {
        owner = server.addPlayer("Owner");
        owner.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.restore", true);
        time = new TestTime(server);
        steps = new DialogSteps(pages, time, owner);
        owner.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.use", true);
        owner.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        owner.getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));
        owner.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
        owner.getEnderChest().setItem(2, new ItemStack(Material.EMERALD, 7));
        saved = backups.createBackup(owner, "MANUAL");
        assertThat(saved).isNotNull();
        owner.getInventory().clear();
        owner.getEnderChest().clear();
        owner.getInventory().setItem(0, new ItemStack(Material.DIRT, 6));
        while (owner.nextComponentMessage() != null) {
            continue;
        }
        browser.open(owner, owner.getUniqueId(), owner.getName());
        steps.settle();
        assertThat(steps.keys()).contains("row-" + saved.getId());
    }

    @ParameterizedTest
    @CsvSource({"true,true", "false,true", "true,false"})
    void restoreEmptyEnderChest(boolean capture, boolean restore) {
        boolean previous = config.isBackupEnderchest();
        try {
            config.setBackupEnderchest(capture);
            steps.pages().close(owner);
            assertThat(backups.createBackup(owner, "MANUAL")).isNotNull();
            browser.open(owner, owner.getUniqueId(), owner.getName());
            steps.settle();
            config.setBackupEnderchest(restore);
            var added = new ItemStack(Material.GOLD_INGOT, 4);
            owner.getEnderChest().setItem(26, added);
            restore();
            steps.answer(true);
            time.advanceTicks(2);
            new MessageAssertions(messages).assertMessage(owner, messages.key("backup.message.restored"));
            assertThat(owner.getEnderChest().getItem(26)).isEqualTo(capture && restore ? null : added);
        } finally {
            config.setBackupEnderchest(previous);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void restoreReceiptMatchesTheOtherPagesAndCloses(boolean damaged, TestDialogs pages) throws Exception {
        owner.setLocale(Locale.ENGLISH);
        if (damaged) Files.writeString(saved.getBackupFile().toPath(), "# changed\n", StandardOpenOption.APPEND);
        restore();
        steps.answer(true);
        var receipt = pages.layout(owner).orElseThrow();
        assertThat(receipt.lines()).contains("Restore result", "Owner", saved.getFormattedTime(), "Manual",
            damaged ? "Backup force-restored despite a failed checksum!" : "Backup restored successfully!", "Back");
        assertThat(steps.keys()).containsExactly("back");
        pages.close(owner);
        steps.settle();
        assertThat(pages.current(owner)).isEmpty();
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
    }

    private void restore() {
        steps.hit("row-");
        steps.hit("restore-");
    }

    @Test
    void onlyConfirmationRestoresAndClosesTheBrowser() {
        restore();
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIRT, 6));
        steps.answer(true);
        time.advanceTicks(2);
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
        assertThat(owner.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
        new MessageAssertions(messages).assertMessage(owner, messages.key("backup.message.restored"));
    }

    @Test
    void opensReadOnlyPreviewAndTabsKeepOriginalSlots() {
        steps.hit("row-");
        steps.hit("preview-");
        assertThat(steps.keys()).contains("tab-ARMOR");
        time.advanceTicks(2);
        assertThat(steps.hints()).contains("01 · 3 × item.minecraft.diamond");
        assertThat(steps.keys()).containsExactly("tab-INVENTORY", "tab-ARMOR", "tab-ENDER_CHEST");
        steps.hit("tab-ARMOR");
        assertThat(steps.hints()).contains("04 · 1 × item.minecraft.iron_helmet · 165/165", "Off-hand · 1 × item.minecraft.shield · 336/336");
        steps.hit("tab-ENDER_CHEST");
        assertThat(steps.hints()).contains("03 · 7 × item.minecraft.emerald");
        steps.pages().close(owner);
        steps.settle();
        assertThat(steps.pages().current(owner)).isEmpty();
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIRT, 6));
        assertThat(owner.getItemOnCursor().getType().isAir()).isTrue();
        assertThat(owner.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
    }

    @Test
    void confirmationChecksPermissionsBeforeDeleting() throws Exception {
        var framework = Bukkit.getPluginManager().getPlugin("UltiTools");
        owner.addAttachment(framework, "ultibackup.delete", false);
        owner.addAttachment(framework, "ultibackup.admin", false);
        steps.hit("row-");
        steps.hit("delete-");
        time.advanceTicks(2);
        assertThat(backups.getBackup(saved.getId())).isNotNull();
        assertThat(saved.getBackupFile()).isFile();
        var assertions = new MessageAssertions(messages);
        assertions.assertMessage(owner, messages.key("backup.message.no_permission"));

        owner.addAttachment(framework, "ultibackup.delete", true);
        steps.hit("row-");
        steps.hit("delete-");
        assertThat(saved.getBackupFile()).isFile();
        steps.answer(true);
        StorageFault.awaitWrites(backups);
        time.advanceTicks(2);
        assertThat(backups.getBackup(saved.getId())).isNull();
        assertThat(saved.getBackupFile()).doesNotExist();
        assertions.assertMessage(owner, messages.key("backup.message.deleted"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void adminGetsWriteResultAfterClosing(boolean fail, ServerMock server, TestDialogs pages) throws Exception {
        var admin = server.addPlayer("BackupAdmin");
        admin.setOp(true);
        admin.setLocale(Locale.ENGLISH);
        browser.open(admin, owner.getUniqueId(), owner.getName());
        steps.settle();
        assertThat(pages.layout(admin).orElseThrow().targets()).noneMatch(t -> t.key() != null && t.key().startsWith("pager"));
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var fault = new StorageFault(backups, (actual, method, args) -> {
            if (method.getName().equals("insert")) {
                entered.countDown();
                if (!release.await(10, TimeUnit.SECONDS) || fail) throw new IllegalStateException("Insert failed");
            }
            return StorageFault.run(actual, method, args);
        })) {
            try {
                pages.clickKey(admin, "create");
                steps.settle();
                assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
                pages.close(admin);
                steps.settle();
            } finally {
                release.countDown();
                StorageFault.awaitWrites(backups);
            }
            steps.settle();
            assertBackups(fail ? 1 : 2);
            assertThat(backups.getBackups(admin.getUniqueId())).isEmpty();
            assertThat(pages.current(admin)).isEmpty();
            new MessageAssertions(messages).assertMessage(admin,
                messages.key(fail ? "backup.message.create_failed" : "backup.message.created"));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"create", "restore-", "confirm"})
    void adminIsToldWhenOwnerDied(String action, ServerMock server, TestDialogs pages) {
        var admin = server.addPlayer("BackupAdmin");
        admin.setOp(true);
        var other = new DialogSteps(pages, time, admin);
        browser.open(admin, owner.getUniqueId(), owner.getName());
        other.settle();
        if (!action.equals("create")) other.hit("row-");
        if (action.equals("confirm")) other.hit("restore-");
        owner.setHealth(0);
        if (action.equals("confirm")) other.answer(true);
        else other.hit(action);
        new MessageAssertions(messages).assertMessage(admin, messages.key("backup.message.player_dead"),
            com.ultikits.ultitools.text.Arg.string("player", owner.getName()));
        assertThat(owner.getInventory().contains(Material.DIAMOND)).isFalse();
    }

    @Test
    void createButtonNeedsTheCreatePermission() throws Exception {
        allowCreate(false);
        assertThat(createByButton()).isEqualTo("You don't have permission to do this!");
        assertBackups(1);
    }

    @Test
    void createButtonHasACooldown() throws Exception {
        allowCreate(true);
        assertThat(createByButton()).isEqualTo("✔ Backup created successfully!");
        assertThat(createByButton()).startsWith("Frequent operations");
        assertBackups(2);
    }

    @Test
    void createCommandStartsTheCooldownOfTheButton() throws Exception {
        allowCreate(true);
        assertThat(createByCommand()).isEqualTo("✔ Backup created successfully!");
        assertThat(createByButton()).startsWith("Frequent operations");
        assertBackups(2);
    }

    @Test
    void createButtonStartsTheCooldownOfTheCommand() throws Exception {
        allowCreate(true);
        assertThat(createByButton()).isEqualTo("✔ Backup created successfully!");
        assertThat(createByCommand()).startsWith("Frequent operations");
        assertBackups(2);
    }

    private void allowCreate(boolean allowed) {
        var framework = Bukkit.getPluginManager().getPlugin("UltiTools");
        owner.setLocale(Locale.ENGLISH);
        owner.addAttachment(framework, "ultibackup.use", true);
        owner.addAttachment(framework, "ultibackup.create", allowed);
        command.getCooldownValidator().clearCooldowns(owner.getUniqueId());
    }

    private String createByButton() throws Exception {
        steps.hit("create");
        time.advanceTicks(2);
        return onlyReply();
    }

    private String createByCommand() throws Exception {
        assertThat(owner.performCommand("backup create")).isTrue();
        return onlyReply();
    }

    private String onlyReply() throws Exception {
        StorageFault.awaitWrites(backups);
        time.advanceTicks(2);
        var reply = owner.nextComponentMessage();
        assertThat(reply).isNotNull();
        assertThat(owner.nextComponentMessage()).isNull();
        return PlainTextComponentSerializer.plainText().serialize(reply);
    }

    private void assertBackups(int count) {
        assertThat(backups.getBackups(owner.getUniqueId()).stream()
            .filter(row -> row.getBackupTime() >= saved.getBackupTime())).hasSize(count);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unavailableFileIsReportedWithoutConfirmation(boolean unreadable) throws Exception {
        var path = saved.getBackupFile().toPath();
        Files.delete(path);
        if (unreadable) {
            Files.createDirectory(path);
        }
        restore();
        time.advanceTicks(2);
        new MessageAssertions(messages).assertMessage(owner, messages.key("backup.message.file_unavailable"));
        assertThat(owner.nextComponentMessage()).isNull();
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIRT, 6));
        assertThat(steps.pages().current(owner)).isEmpty();
    }

    @Test
    void fileRemovedWhileConfirmationIsOpenIsReportedAsUnavailable() throws Exception {
        confirmation.open(owner, saved);
        steps.settle();
        time.advanceTicks(2);
        Files.delete(saved.getBackupFile().toPath());
        steps.answer(true);
        time.advanceTicks(2);
        new MessageAssertions(messages).assertMessage(owner, messages.key("backup.message.file_unavailable"));
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIRT, 6));
    }

    @Test
    void checksumFailureRequiresConfirmationBeforeTouchingInventory() throws Exception {
        Files.writeString(saved.getBackupFile().toPath(), "# comment\n", StandardOpenOption.APPEND);
        assertThat(backups.verifyChecksum(saved)).isFalse();
        restore();
        time.advanceTicks(2);
        var assertions = new MessageAssertions(messages);
        assertions.assertMessage(owner, messages.key("backup.message.checksum_failed"));
        assertions.assertMessage(owner, messages.key("backup.message.checksum_hint"));
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIRT, 6));
        var prompt = steps.pages().current(owner).orElseThrow();
        assertThat(prompt.body()).contains("Corrupt backup. Checksum failed. You may lose items.");
        assertThat(prompt.body()).endsWith("Cancel", "Force restore");

        steps.answer(true);
        time.advanceTicks(2);
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
        assertions.assertMessage(owner, messages.key("backup.message.force_restored"));
    }

    @ParameterizedTest
    @CsvSource({
        "en, false, Backup force-restored! Checksum passed., Player Owner force-restored backup %s to Owner (checksum passed)",
        "en, true, ⚠ Backup force-restored despite a failed checksum!, Player Owner force-restored backup %s to Owner (checksum failed)",
        "zh, false, 已强制恢复备份！校验和验证通过。, 玩家 Owner 将备份 %s 强制恢复给 Owner（校验和验证通过）",
        "zh, true, ⚠ 校验和验证失败，仍已强制恢复备份！, 玩家 Owner 将备份 %s 强制恢复给 Owner（校验和验证失败）"
    })
    void reportsForcedRestoreChecksum(String language, boolean changed, String chat, String audit) throws Exception {
        var config = ((JavaPlugin) Bukkit.getPluginManager().getPlugin("UltiTools")).getConfig();
        var previous = config.get("fallback-language");
        config.set("fallback-language", language);
        owner.setLocale(Locale.forLanguageTag(language));
        try (var log = new BackupTestLog()) {
            confirmation.open(owner, saved);
        steps.settle();
            time.advanceTicks(2);
            if (changed) {
                Files.writeString(saved.getBackupFile().toPath(), "# changed\n", StandardOpenOption.APPEND);
            }
            steps.answer(true);
            time.advanceTicks(2);
            assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
            var message = PlainTextComponentSerializer.plainText().serialize(owner.nextComponentMessage());
            assertThat(List.of(message, log.messages(Level.WARNING).getFirst()))
                .containsExactly(chat, audit.formatted(saved.getId()));
        } finally {
            config.set("fallback-language", previous);
        }
    }

    @Test
    void forceRestoreAcceptsMalformedUtf8InComment() throws Exception {
        confirmation.open(owner, saved);
        steps.settle();
        time.advanceTicks(2);
        Files.write(saved.getBackupFile().toPath(), new byte[] {'#', ' ', (byte) 0xff, '\n'},
            StandardOpenOption.APPEND);
        assertThat(backups.loadBackupContent(saved)).isNotNull();
        assertThat(backups.verifyChecksum(saved)).isFalse();

        steps.answer(true);
        time.advanceTicks(2);
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
        new MessageAssertions(messages).assertMessage(owner, messages.key("backup.message.force_restored"));
    }

    @Autowired private UiService ui;

    private void assertUnstyled(com.ultikits.ultitools.text.Text label) {
        var rendered = messages.render(label, owner);
        for (var part : rendered.iterable(net.kyori.adventure.text.ComponentIteratorType.DEPTH_FIRST)) {
            assertThat(part.color()).isNull();
        }
    }

    // TestDialogs normally renders the panel. Feed the real fallback back through the same page handler.
    private <S, A> UiPage<S, A> plain(UiPage<S, A> page) {
        return UiPage.of(page.initial()).<A>view(state -> {
            UiIntent<? extends A> intent = page.view(state);
            assertThat(intent.explicitTheme()).isSameAs(Theme.DARK);
            assertUnstyled(intent.title());
            if (intent instanceof Confirm prompt) {
                assertUnstyled(prompt.yes());
                assertUnstyled(prompt.no());
            }
            if (!(intent instanceof Layout<? extends A> layout)) return intent;
            var fallback = (Choice<? extends A>) layout.fallback();
            assertThat(fallback.explicitTheme()).isSameAs(Theme.DARK);
            assertUnstyled(fallback.title());
            assertThat(fallback.columns()).isEqualTo(layout.title().equals(com.ultikits.ultitools.text.Text.of(
                messages.key("backup.panel.result"))) ? 1 : 2);
            fallback.options().forEach(option -> assertUnstyled(option.label()));
            if (layout.root() instanceof UiComponent<?> component) {
                var scope = TestLayout.scope(layout, Locale.ENGLISH, text -> messages.render(text, owner));
                var root = (Node.Stack<?>) component.build(scope);
                assertThat(layout.noTitle()).isTrue();
                assertThat(root.width()).isEqualTo(288);
                assertThat(root.height()).isBetween(108, 162);
                assertThat(root.layers()).anyMatch(layer -> layer.child() instanceof Node.Icon<?> icon
                    && icon.icon().equals(UiIcon.item(Material.EXPERIENCE_BOTTLE)));
                assertThat(root.layers()).anyMatch(layer -> layer.child() instanceof Node.Target<?> target
                    && target.child() instanceof Node.Stack<?>);
            }
            return fallback;
        }).onAsync(page::on);
    }

    @Test
    void plainDialogUsesSameRestoreAndDeleteChecks(TestDialogs pages) throws Exception {
        var field = BackupGUI.class.getDeclaredField("ui");
        field.setAccessible(true);
        var service = Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{UiService.class},
            (proxy, method, args) -> {
                if (args[1] instanceof UiPage<?, ?> page) args[1] = plain(page);
                return method.invoke(ui, args);
            });
        owner.setLocale(Locale.ENGLISH);
        owner.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.delete", true);
        field.set(browser, service);
        try {
            browser.open(owner, owner.getUniqueId(), owner.getName());
            steps.settle();
            assertThat(pages.layout(owner)).isEmpty();
            pages.clickName(owner, pages.current(owner).orElseThrow().buttons().getFirst());
            steps.settle();
            var detail = pages.current(owner).orElseThrow();
            assertThat(detail.buttons()).startsWith("Back", "Preview", "Delete", "Restore");
            // 240 scaled pixels minus the 33 pixel header and footer: one text and two button rows fit, four texts do not.
            assertThat(detail.body()).singleElement().satisfies(text -> assertThat(text.lines())
                .hasSize(4).startsWith("Reason: Manual", "World: world").endsWith("Level: 0"));
            pages.clickName(owner, "Delete");
            steps.settle();
            assertThat(pages.current(owner).orElseThrow().buttons()).startsWith("Cancel", "Delete");
            steps.answer(false);
            assertThat(saved.getBackupFile()).isFile();
            pages.clickName(owner, "Restore");
            steps.settle();
            assertThat(pages.current(owner).orElseThrow().buttons()).startsWith("Cancel", "Restore");
            assertThat(owner.getInventory().getItem(0).getType()).isEqualTo(Material.DIRT);
            steps.answer(true);
            assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
            assertThat(pages.current(owner).orElseThrow().body()).containsExactly("✔ Backup restored successfully!");
            assertThat(pages.current(owner).orElseThrow().buttons()).containsExactly("Back", "Leave");
            browser.open(owner, owner.getUniqueId(), owner.getName());
            steps.settle();
            pages.clickName(owner, pages.current(owner).orElseThrow().buttons().getFirst());
            steps.settle();
            Files.writeString(saved.getBackupFile().toPath(), "# changed\n", StandardOpenOption.APPEND);
            pages.clickName(owner, "Restore");
            steps.settle();
            var warning = pages.current(owner).orElseThrow();
            assertThat(warning.buttons()).startsWith("Cancel", "Confirm Force Restore");
            assertThat(warning.body()).contains("Warning: Backup Corrupted",
                "Checksum verification failed for this backup", "Force restore may result in item loss or corruption!");
            pages.clickName(owner, "Cancel");
            steps.settle();
            pages.clickName(owner, "Delete");
            steps.settle();
            steps.answer(true);
            StorageFault.awaitWrites(backups);
            assertThat(saved.getBackupFile()).doesNotExist();
        } finally {
            field.set(browser, ui);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"restore-", "delete-"})
    void closeDoesNotAuthorize(String key, TestDialogs pages) {
        owner.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.delete", true);
        steps.hit("row-");
        steps.hit(key);
        pages.close(owner);
        steps.settle();
        assertThat(owner.getInventory().getItem(0).getType()).isEqualTo(Material.DIRT);
        assertThat(saved.getBackupFile()).isFile();
    }

    @ParameterizedTest
    @ValueSource(strings = {"restore-", "delete-", "create"})
    void deathBeforeDispatchCannotChangeState(String action, TestDialogs pages) throws Exception {
        allowCreate(true);
        owner.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.delete", true);
        if (!action.equals("create")) {
            steps.hit("row-");
            steps.hit(action);
            pages.clickKey(owner, "confirm-" + saved.getId());
        } else pages.clickKey(owner, "create");
        owner.setHealth(0);
        steps.settle();
        StorageFault.awaitWrites(backups);
        assertThat(saved.getBackupFile()).isFile();
        assertThat(backups.getBackups(owner.getUniqueId())).filteredOn(b -> b.getBackupReason().equals("MANUAL")).hasSize(1);
        assertThat(owner.getInventory().contains(Material.DIAMOND)).isFalse();
    }

    @Test
    void simultaneousPromptsCannotRestoreTwice(ServerMock server, TestDialogs pages) {
        var admin = server.addPlayer("SecondViewer");
        admin.setOp(true);
        var other = new DialogSteps(pages, time, admin);
        restore();
        browser.open(admin, owner.getUniqueId(), owner.getName());
        other.settle();
        other.hit("row-");
        other.hit("restore-");
        steps.answer(true);
        assertThat(owner.getInventory().getItem(0).getType()).isEqualTo(Material.DIAMOND);
        owner.getInventory().setItem(0, new ItemStack(Material.GOLD_INGOT));
        other.answer(true);
        new MessageAssertions(messages).assertMessage(admin, messages.key("backup.message.not_found"));
        assertThat(owner.getInventory().getItem(0).getType()).isEqualTo(Material.GOLD_INGOT);
    }

    @Test
    void revokingDeleteWhilePromptIsOpenKeepsFileAndRow() throws Exception {
        var permission = owner.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.delete", true);
        steps.hit("row-");
        steps.hit("delete-");
        permission.setPermission("ultibackup.delete", false);
        steps.answer(true);
        StorageFault.awaitWrites(backups);
        assertThat(saved.getBackupFile()).isFile();
        assertThat(backups.getBackup(saved.getId())).isEqualTo(saved);
    }

}
