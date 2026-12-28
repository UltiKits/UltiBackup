package com.ultikits.plugins.backup.gui;

import com.ultikits.ultitools.text.Text;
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
    private final RestoreDialogs dialogs = new RestoreDialogs();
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
    void openBrowser(ServerMock server) throws ReflectiveOperationException {
        dialogs.install(confirmation);
        owner = server.addPlayer("Owner");
        owner.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.restore", true);
        time = new TestTime(server);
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
        time.advanceTicks(1);
        assertThat(top().getItem(0).getType()).isEqualTo(Material.CHEST);
    }

    @ParameterizedTest
    @CsvSource({"true,true", "false,true", "true,false"})
    void restoreEmptyEnderChest(boolean capture, boolean restore) {
        boolean previous = config.isBackupEnderchest();
        try {
            config.setBackupEnderchest(capture);
            owner.closeInventory();
            assertThat(backups.createBackup(owner, "MANUAL")).isNotNull();
            browser.open(owner, owner.getUniqueId(), owner.getName());
            time.advanceTicks(1);
            config.setBackupEnderchest(restore);
            var added = new ItemStack(Material.GOLD_INGOT, 4);
            owner.getEnderChest().setItem(26, added);
            click(0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
            time.advanceTicks(2);
            new MessageAssertions(messages).assertMessage(owner, messages.key("backup.message.restored"));
            assertThat(owner.getEnderChest().getItem(26)).isEqualTo(capture && restore ? null : added);
        } finally {
            config.setBackupEnderchest(previous);
        }
    }

    @Test
    void leftClickRestoresAndClosesTheBrowser() {
        assertThat(click(0, ClickType.LEFT, InventoryAction.PICKUP_ALL).isCancelled()).isTrue();
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIRT, 6));
        time.advanceTicks(2);
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
        assertThat(owner.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
        new MessageAssertions(messages).assertMessage(owner, messages.key("backup.message.restored"));
    }

    @Test
    void shiftLeftOpensReadOnlyPreviewAndTabsKeepOriginalSlots() {
        assertThat(click(0, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY).isCancelled()).isTrue();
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
    void rightClickChecksPermissionsBeforeDeleting() throws Exception {
        var framework = Bukkit.getPluginManager().getPlugin("UltiTools");
        owner.addAttachment(framework, "ultibackup.delete", false);
        owner.addAttachment(framework, "ultibackup.admin", false);
        click(0, ClickType.RIGHT, InventoryAction.PICKUP_HALF);
        time.advanceTicks(2);
        assertThat(backups.getBackup(saved.getId())).isNotNull();
        assertThat(saved.getBackupFile()).isFile();
        var assertions = new MessageAssertions(messages);
        assertions.assertMessage(owner, messages.key("backup.message.no_permission"));

        owner.addAttachment(framework, "ultibackup.delete", true);
        click(0, ClickType.RIGHT, InventoryAction.PICKUP_HALF);
        time.advanceTicks(2);
        StorageFault.awaitWrites(backups);
        time.advanceTicks(2);
        assertThat(backups.getBackup(saved.getId())).isNull();
        assertThat(saved.getBackupFile()).doesNotExist();
        assertions.assertMessage(owner, messages.key("backup.message.deleted"));
    }

    @Test
    void createButtonNeedsTheCreatePermission() throws Exception {
        allowCreate(false);
        assertThat(createByButton(ClickType.LEFT)).isEqualTo("You don't have permission to do this!");
        assertBackups(1);
    }

    @Test
    void createButtonHasACooldown() throws Exception {
        allowCreate(true);
        assertThat(createByButton(ClickType.LEFT)).isEqualTo("✔ Backup created successfully!");
        // Another click type, because the framework already drops a second left-click within 250 ms.
        assertThat(createByButton(ClickType.RIGHT)).startsWith("Frequent operations");
        assertBackups(2);
    }

    @Test
    void createCommandStartsTheCooldownOfTheButton() throws Exception {
        allowCreate(true);
        assertThat(createByCommand()).isEqualTo("✔ Backup created successfully!");
        assertThat(createByButton(ClickType.LEFT)).startsWith("Frequent operations");
        assertBackups(2);
    }

    @Test
    void createButtonStartsTheCooldownOfTheCommand() throws Exception {
        allowCreate(true);
        assertThat(createByButton(ClickType.LEFT)).isEqualTo("✔ Backup created successfully!");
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

    private String createByButton(ClickType type) throws Exception {
        click(47, type, type == ClickType.LEFT ? InventoryAction.PICKUP_ALL : InventoryAction.PICKUP_HALF);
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
        click(0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        time.advanceTicks(2);
        new MessageAssertions(messages).assertMessage(owner, messages.key("backup.message.file_unavailable"));
        assertThat(owner.nextComponentMessage()).isNull();
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIRT, 6));
        assertThat(dialogs.openFor(owner)).isFalse();
        assertThat(top().getSize()).as("still the backup browser, not the confirmation").isEqualTo(54);
    }

    @Test
    void fileRemovedWhileConfirmationIsOpenIsReportedAsUnavailable() throws Exception {
        confirmation.open(owner, saved);
        time.advanceTicks(2);
        Files.delete(saved.getBackupFile().toPath());
        dialogs.answer(true);
        time.advanceTicks(2);
        new MessageAssertions(messages).assertMessage(owner, messages.key("backup.message.file_unavailable"));
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIRT, 6));
    }

    @Test
    void checksumFailureRequiresConfirmationBeforeTouchingInventory() throws Exception {
        Files.writeString(saved.getBackupFile().toPath(), "# comment\n", StandardOpenOption.APPEND);
        assertThat(backups.verifyChecksum(saved)).isFalse();
        click(0, ClickType.LEFT, InventoryAction.PICKUP_ALL);
        time.advanceTicks(2);
        var assertions = new MessageAssertions(messages);
        assertions.assertMessage(owner, messages.key("backup.message.checksum_failed"));
        assertions.assertMessage(owner, messages.key("backup.message.checksum_hint"));
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIRT, 6));
        assertThat(dialogs.openFor(owner)).isTrue();
        assertThat(dialogs.dialog().body()).contains(Text.of(messages.key("backup.confirm.warning_title")));
        assertThat(dialogs.dialog().yes()).isEqualTo(Text.of(messages.key("backup.confirm.button_confirm")));

        dialogs.answer(true);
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
            time.advanceTicks(2);
            if (changed) {
                Files.writeString(saved.getBackupFile().toPath(), "# changed\n", StandardOpenOption.APPEND);
            }
            dialogs.answer(true);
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
        time.advanceTicks(2);
        Files.write(saved.getBackupFile().toPath(), new byte[] {'#', ' ', (byte) 0xff, '\n'},
            StandardOpenOption.APPEND);
        assertThat(backups.loadBackupContent(saved)).isNotNull();
        assertThat(backups.verifyChecksum(saved)).isFalse();

        dialogs.answer(true);
        time.advanceTicks(2);
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
        new MessageAssertions(messages).assertMessage(owner, messages.key("backup.message.force_restored"));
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
