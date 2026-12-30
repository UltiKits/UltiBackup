package com.ultikits.plugins.backup.gui;

import com.ultikits.ultitools.ui.*;
import com.ultikits.ultitools.testkit.ui.TestDialogs;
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
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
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
        time.advanceTicks(2);
        assertThat(top().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
        assertThat(click(0, ClickType.LEFT, InventoryAction.PICKUP_ALL).isCancelled()).isTrue();
        assertThat(click(0, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY).isCancelled()).isTrue();
        assertThat(click(0, ClickType.NUMBER_KEY, InventoryAction.HOTBAR_SWAP).isCancelled()).isTrue();
        time.advanceTicks(2);
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIRT, 6));
        assertThat(owner.getItemOnCursor().getType().isAir()).isTrue();

        click(46, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        time.advanceTicks(2);
        assertThat(top().getItem(3)).isEqualTo(new ItemStack(Material.IRON_HELMET));
        assertThat(top().getItem(44)).isEqualTo(new ItemStack(Material.SHIELD));
        click(47, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        time.advanceTicks(2);
        assertThat(top().getItem(2)).isEqualTo(new ItemStack(Material.EMERALD, 7));
        click(53, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        time.advanceTicks(2);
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
        assertThat(prompt.body()).contains("Warning: Backup Corrupted");
        assertThat(prompt.buttons()).contains("Confirm Force Restore");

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

    // TestDialogs normally renders the panel. Feed the real fallback back through the same page handler.
    private <S, A> UiPage<S, A> plain(UiPage<S, A> page) {
        return UiPage.of(page.initial()).<A>view(state -> {
            UiIntent<? extends A> intent = page.view(state);
            return intent instanceof Layout<? extends A> layout ? layout.fallback() : intent;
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
            assertThat(pages.current(owner).orElseThrow().body()).contains("Reason: Manual Backup");
            pages.clickName(owner, "Delete");
            steps.settle();
            steps.answer(false);
            assertThat(saved.getBackupFile()).isFile();
            pages.clickName(owner, "Restore");
            steps.settle();
            assertThat(owner.getInventory().getItem(0).getType()).isEqualTo(Material.DIRT);
            steps.answer(true);
            assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
            browser.open(owner, owner.getUniqueId(), owner.getName());
            steps.settle();
            pages.clickName(owner, pages.current(owner).orElseThrow().buttons().getFirst());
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
            pages.click(owner, true);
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

    private Inventory top() {
        return owner.getOpenInventory().getTopInventory();
    }

    private InventoryClickEvent click(int slot, ClickType type, InventoryAction action) {
        var event = new InventoryClickEvent(owner.getOpenInventory(), InventoryType.SlotType.CONTAINER,
            slot, type, action, type == ClickType.NUMBER_KEY ? 0 : -1);
        Bukkit.getPluginManager().callEvent(event);
        return event;
    }
}
