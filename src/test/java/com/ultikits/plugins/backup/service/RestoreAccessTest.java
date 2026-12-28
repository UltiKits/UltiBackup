package com.ultikits.plugins.backup.service;

import com.ultikits.plugins.backup.gui.RestoreDialogs;
import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.commands.BackupCommand;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.gui.BackupGUI;
import com.ultikits.plugins.backup.gui.BackupPreviewGUI;
import com.ultikits.plugins.backup.gui.ForceRestoreConfirmPage;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.GridSlot;
import com.ultikits.ultitools.ui.UiService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Who may restore a backup, and in which world, through each of the module's four ways to restore. */
@UltiToolsTest(value = UltiBackup.class, config = {
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.enabled", value = "false"),
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false")
})
class RestoreAccessTest {
    private static final String NEEDS_RESTORE = "You need the ultibackup.restore permission to restore this backup.";
    private static final String NEEDS_ADMIN = "You need the ultibackup.admin permission to restore this backup.";
    private static final String OTHER_WORLD = "This backup was made in world mine. "
        + "Go to that world to restore it, or ask an administrator.";
    private static final String UNKNOWN_WORLD = "This backup does not record which world it was made in. "
        + "Ask an administrator to restore it.";
    private static final String RESTORED = "✔ Backup restored successfully!";
    private static final String FORCED = "Backup force-restored! Checksum passed.";
    private static final String FORCED_DAMAGED = "⚠ Backup force-restored despite a failed checksum!";
    private static final String CONFIRM = "Confirm Force Restore";

    /** The four ways to restore. The confirmation page is reached from the menu, for a damaged backup. */
    enum Entry { COMMAND, FORCE_COMMAND, MENU, CONFIRM_PAGE }

    private final RestoreDialogs dialogs = new RestoreDialogs();
    @Autowired private UltiBackup module;
    @Autowired private BackupService backups;
    @Autowired private BackupGUI browser;
    @Autowired private BackupPreviewGUI preview;
    @Autowired private ForceRestoreConfirmPage confirmation;
    @Autowired private BackupCommand command;
    @Autowired private UiService ui;
    @Autowired private Messages messages;
    private final Map<UUID, GridSession> shown = new HashMap<>();
    private final List<PlayerMock> online = new ArrayList<>();
    private ServerMock server;
    private Plugin framework;
    private TestTime time;
    private World home;
    private World mine;
    private PlayerMock player;
    private BackupMetadata saved;

    @BeforeEach
    void setUp(ServerMock mockServer) throws ReflectiveOperationException {
        setUi((UiService) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {UiService.class},
            (proxy, method, args) -> {
                Object result = method.invoke(ui, args);
                if (result instanceof GridSession session) {
                    shown.put(session.viewer().getUniqueId(), session);
                }
                return result;
            }));
        dialogs.install(confirmation);
        server = mockServer;
        framework = Bukkit.getPluginManager().getPlugin("UltiTools");
        time = new TestTime(server);
        home = world("home");
        mine = world("mine");
        player = join("Owner");
        saved = save(player);
        holdSomethingElse(player);
    }

    @AfterEach
    void disconnect() throws ReflectiveOperationException {
        setUi(ui);
        online.forEach(PlayerMock::disconnect);
    }

    // ------------------------------------------------------------------ permission

    @ParameterizedTest
    @EnumSource(Entry.class)
    void restoringNeedsItsOwnPermission(Entry entry) throws Exception {
        if (entry == Entry.CONFIRM_PAGE) {
            damage();
        }
        start(entry);
        assertThat(replies(player)).containsExactly(NEEDS_RESTORE);
        assertNoConfirmation(player);
        assertUnchanged(player);
    }

    @ParameterizedTest
    @CsvSource({
        "COMMAND, ultibackup.restore", "FORCE_COMMAND, ultibackup.restore",
        "MENU, ultibackup.restore", "CONFIRM_PAGE, ultibackup.restore",
        "COMMAND, ultibackup.admin", "FORCE_COMMAND, ultibackup.admin",
        "MENU, ultibackup.admin", "CONFIRM_PAGE, ultibackup.admin"
    })
    void restorePermissionOrAdminRestoresInTheSameWorld(Entry entry, String permission) throws Exception {
        grant(player, permission);
        if (entry == Entry.CONFIRM_PAGE) {
            damage();
        }
        start(entry);
        if (entry == Entry.FORCE_COMMAND || entry == Entry.CONFIRM_PAGE) {
            assertThat(title(player)).isEqualTo("⚠ Confirm Force Restore");
            assertThat(plain(messages.render(dialogs.dialog().yes(), player))).isEqualTo(CONFIRM);
            assertThat(String.join("\n", body(player))).doesNotContain("World");
            assertUnchanged(player);
            drain(player);
            answer(true);
        }
        assertThat(replies(player)).containsExactly(switch (entry) {
            case COMMAND, MENU -> RESTORED;
            case FORCE_COMMAND -> FORCED;
            case CONFIRM_PAGE -> FORCED_DAMAGED;
        });
        assertRestored(player);
    }

    @Test
    void anotherPlayersBackupNeedsAdmin() {
        var admin = join("Admin");
        grant(admin, "ultibackup.restore");
        openMenu(admin, player);
        click(admin, 0);
        assertThat(replies(admin)).containsExactly(NEEDS_ADMIN);
        assertUnchanged(player);

        grant(admin, "ultibackup.admin");
        openMenu(admin, player);
        click(admin, 0);
        assertThat(replies(admin)).containsExactly(RESTORED);
        assertThat(replies(player)).containsExactly("Admin Admin has restored your inventory backup.");
        assertRestored(player);
    }

    // ------------------------------------------------------------------ world

    @ParameterizedTest
    @CsvSource({
        "COMMAND, mine", "FORCE_COMMAND, mine", "MENU, mine", "CONFIRM_PAGE, mine",
        "COMMAND,", "FORCE_COMMAND,", "MENU,", "CONFIRM_PAGE,", "COMMAND, ' '"
    })
    void withoutAdminABackupIsRestoredOnlyInItsOwnWorld(Entry entry, String world) throws Exception {
        grant(player, "ultibackup.restore");
        madeIn(world);
        if (entry == Entry.CONFIRM_PAGE) {
            damage();
        }
        start(entry);
        assertThat(replies(player)).containsExactly("mine".equals(world) ? OTHER_WORLD : UNKNOWN_WORLD);
        assertNoConfirmation(player);
        assertUnchanged(player);
    }

    @Test
    void goingToTheBackupsWorldAllowsTheRestore() {
        grant(player, "ultibackup.restore");
        madeIn("mine");
        player.teleport(mine.getSpawnLocation());
        dispatch("backup restore 1");
        assertThat(replies(player)).containsExactly(RESTORED);
        assertRestored(player);
    }

    @ParameterizedTest
    @CsvSource({
        "COMMAND, mine, mine", "FORCE_COMMAND, mine, mine", "MENU, mine, mine",
        "COMMAND,, not recorded", "FORCE_COMMAND,, not recorded", "MENU,, not recorded"
    })
    void anAdministratorConfirmsARestoreAcrossWorlds(Entry entry, String world, String shown) throws Exception {
        grant(player, "ultibackup.admin");
        madeIn(world);
        start(entry);
        assertThat(title(player)).isEqualTo("⚠ Cross-world restore → home");
        assertThat(replies(player)).isEmpty();
        assertUnchanged(player);
        assertThat(plain(messages.render(dialogs.dialog().yes(), player))).isEqualTo("Confirm Cross-World Restore into home");
        assertThat(body(player)).containsExactly("Backup Info:",
            "  Time: " + saved.getFormattedTime(), "  Player: Owner",
            "  Backup made in world: " + shown, "  Restoring into world: home",
            "This replaces the current inventory. Armor, off-hand, ender chest and experience are replaced if saved and enabled.");

        answer(true);
        assertThat(replies(player)).containsExactly(FORCED);
        assertRestored(player);
    }

    @ParameterizedTest
    @EnumSource(value = Entry.class, names = {"COMMAND", "FORCE_COMMAND", "MENU"})
    void oneConfirmationNamesBothAFailedChecksumAndAnotherWorld(Entry entry) throws Exception {
        grant(player, "ultibackup.admin");
        madeIn("mine");
        damage();
        start(entry);
        assertThat(title(player)).isEqualTo("⚠ Cross-world restore → home");
        assertThat(replies(player)).isEmpty();
        assertThat(plain(messages.render(dialogs.dialog().yes(), player))).isEqualTo("Confirm Cross-World Restore into home");
        assertThat(body(player).getFirst()).isEqualTo("Warning: Backup Corrupted");
        assertThat(body(player)).contains("Checksum verification failed for this backup",
            "  Backup made in world: mine", "  Restoring into world: home");
        assertUnchanged(player);

        answer(true);
        assertThat(replies(player)).containsExactly(FORCED_DAMAGED);
        assertRestored(player);
    }

    @Test
    void theWorldComparedIsThatOfThePlayerBeingRestored() throws Exception {
        var admin = join("Admin");
        grant(admin, "ultibackup.admin");
        admin.teleport(mine.getSpawnLocation());
        openMenu(admin, player);
        click(admin, 0);
        assertThat(replies(admin)).containsExactly(RESTORED);
        assertRestored(player);

        holdSomethingElse(player);
        drain(player);
        madeIn("mine");
        openMenu(admin, player);
        click(admin, 0);
        assertThat(title(admin)).isEqualTo("⚠ Cross-world restore → home");
        assertUnchanged(player);
        answer(true);
        assertThat(replies(admin)).containsExactly(FORCED);
        assertThat(replies(player)).containsExactly("Admin Admin has restored your inventory backup.");
        assertRestored(player);
    }

    @Test
    void cancellingACrossWorldRestoreChangesNothing() throws Exception {
        grant(player, "ultibackup.admin");
        madeIn("mine");
        start(Entry.COMMAND);
        awaitConfirmation(player);
        answer(false);
        assertThat(replies(player)).containsExactly("Restore operation cancelled.");
        assertUnchanged(player);
    }

    // ------------------------------------------------------------------ while the confirmation is open

    @ParameterizedTest
    @CsvSource({"home, mine", "mine, mine", "mine, third"})
    void aWorldChangeWhileTheConfirmationIsOpenRestoresNothing(String madeIn, String movedTo) throws Exception {
        grant(player, "ultibackup.admin");
        madeIn(madeIn);
        start(Entry.FORCE_COMMAND);
        awaitConfirmation(player);
        // Moving to another world closes a real client's window, so the target here is moved under the page.
        var moved = movedTo.equals("mine") ? mine : world(movedTo);
        player.setLocation(moved.getSpawnLocation());
        answer(true);
        assertThat(replies(player)).containsExactly("Owner is now in another world than the one shown. "
            + "Nothing was restored. Start the restore again.");
        assertThat(confirmationOpen(player)).isFalse();
        assertUnchanged(player);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aPermissionTakenAwayWhileTheConfirmationIsOpenRestoresNothing(boolean otherWorld) throws Exception {
        grant(player, otherWorld ? "ultibackup.admin" : "ultibackup.restore");
        madeIn(otherWorld ? "mine" : "home");
        start(Entry.FORCE_COMMAND);
        awaitConfirmation(player);
        player.addAttachment(framework, "ultibackup.admin", false);
        player.addAttachment(framework, "ultibackup.restore", otherWorld);
        answer(true);
        assertThat(replies(player)).containsExactly(otherWorld ? OTHER_WORLD : NEEDS_RESTORE);
        assertUnchanged(player);
    }

    @Test
    void adminTakenAwayWhileConfirmingForAnotherPlayerRestoresNothing() throws Exception {
        var admin = join("Admin");
        grant(admin, "ultibackup.admin");
        madeIn("mine");
        openMenu(admin, player);
        click(admin, 0);
        awaitConfirmation(admin);
        admin.addAttachment(framework, "ultibackup.admin", false);
        answer(true);
        assertThat(replies(admin)).containsExactly(NEEDS_ADMIN);
        assertThat(replies(player)).isEmpty();
        assertUnchanged(player);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aTargetWhoLeftWhileTheConfirmationIsOpenIsNotRestored(boolean rejoined) throws Exception {
        var admin = join("Admin");
        grant(admin, "ultibackup.admin");
        madeIn("mine");
        openMenu(admin, player);
        click(admin, 0);
        awaitConfirmation(admin);
        player.disconnect();
        if (rejoined) {
            var again = new PlayerMock(server, "Owner", player.getUniqueId());
            server.addPlayer(again);
            online.add(again);
            again.setLocation(home.getSpawnLocation());
            holdSomethingElse(again);
            answer(true);
            assertUnchanged(again);
        } else {
            answer(true);
        }
        assertThat(replies(admin)).containsExactly("Player Owner is offline!");
        assertUnchanged(player);
    }

    // ------------------------------------------------------------------ what is shown

    @ParameterizedTest
    @CsvSource({"ultibackup.use, false", "ultibackup.restore, true", "ultibackup.admin, true"})
    void theRestoreLinesAreShownOnlyToThoseWhoMayRestore(String permission, boolean shown) {
        grant(player, permission);
        dispatch("backup help");
        assertThat(replies(player).stream().filter(line -> line.startsWith("/backup restore"))).hasSize(shown ? 2 : 0);

        openMenu(player, player);
        assertThat(lore(player, 0).contains("Left-click: Restore this backup")).isEqualTo(shown);
        assertThat(lore(player, 0)).contains("Shift+Left-click: Preview backup", "Right-click: Delete this backup");
    }

    @Test
    void theRestoreLineOfAnotherPlayersBackupsNeedsAdmin() {
        var viewer = join("Viewer");
        grant(viewer, "ultibackup.restore");
        openMenu(viewer, player);
        assertThat(lore(viewer, 0)).doesNotContain("Left-click: Restore this backup");
        grant(viewer, "ultibackup.admin");
        openMenu(viewer, player);
        assertThat(lore(viewer, 0)).contains("Left-click: Restore this backup");
    }

    @Test
    void aBackupWithoutAWorldCanBeListedAndPreviewed() {
        madeIn(null);
        openMenu(player, player);
        assertThat(lore(player, 0)).contains("World: not recorded");
        fire(player, 0, ClickType.SHIFT_LEFT, InventoryAction.MOVE_TO_OTHER_INVENTORY);
        assertThat(lore(player, 49)).contains("World: not recorded");
    }

    @Test
    void refusalsAreTranslated() {
        player.setLocale(Locale.SIMPLIFIED_CHINESE);
        dispatch("backup restore 1");
        assertThat(replies(player)).containsExactly("你需要 ultibackup.restore 权限才能恢复此备份。");
        grant(player, "ultibackup.restore");
        madeIn("mine");
        command.getCooldownValidator().clearCooldowns(player.getUniqueId());
        dispatch("backup restore 1");
        assertThat(replies(player)).containsExactly("此备份来自世界 mine。请到那个世界恢复，或联系管理员。");
        assertUnchanged(player);
    }

    // ------------------------------------------------------------------ steps

    /** Ask for the restore; a confirmation page, if one opens, is left open. */
    private void start(Entry entry) throws Exception {
        switch (entry) {
            case COMMAND -> dispatch("backup restore 1");
            case FORCE_COMMAND -> dispatch("backup restore 1 force");
            case MENU, CONFIRM_PAGE -> {
                openMenu(player, player);
                click(player, 0);
            }
        }
        settle();
    }

    /** The checksum is read off the server thread before a confirmation opens, so give one time to appear. */
    private void settle() throws Exception {
        for (int tick = 0; tick < 15; tick++) {
            time.advanceTicks(1);
            Thread.sleep(5);
        }
    }

    private void awaitConfirmation(PlayerMock viewer) throws Exception {
        for (int tick = 0; tick < 400 && !confirmationOpen(viewer); tick++) {
            time.advanceTicks(1);
            Thread.sleep(10);
        }
        assertThat(confirmationOpen(viewer)).as("confirmation open").isTrue();
    }

    private void dispatch(String input) {
        assertThat(server.dispatchCommand(player, input)).isTrue();
    }

    private void openMenu(PlayerMock viewer, PlayerMock owner) {
        browser.open(viewer, owner.getUniqueId(), owner.getName());
        time.advanceTicks(1);
        assertThat(top(viewer).getItem(0).getType()).isEqualTo(Material.CHEST);
    }

    private void click(PlayerMock viewer, int slot) {
        fire(viewer, slot, ClickType.LEFT, InventoryAction.PICKUP_ALL);
    }

    private void fire(PlayerMock viewer, int slot, ClickType type, InventoryAction action) {
        Bukkit.getPluginManager().callEvent(new InventoryClickEvent(viewer.getOpenInventory(),
            InventoryType.SlotType.CONTAINER, slot, type, action));
        time.advanceTicks(2);
    }

    private World world(String name) {
        World existing = server.getWorld(name);
        return existing != null ? existing : server.addSimpleWorld(name);
    }

    private PlayerMock join(String name) {
        PlayerMock joined = server.addPlayer(name);
        online.add(joined);
        joined.setLocale(Locale.ENGLISH);
        joined.setLocation(home.getSpawnLocation());
        joined.addAttachment(framework, "ultibackup.use", true);
        command.getCooldownValidator().clearCooldowns(joined.getUniqueId());
        drain(joined);
        return joined;
    }

    private void grant(PlayerMock to, String permission) {
        to.addAttachment(framework, permission, true);
    }

    private BackupMetadata save(PlayerMock owner) {
        owner.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        owner.getInventory().setHelmet(new ItemStack(Material.IRON_HELMET));
        owner.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
        owner.getEnderChest().setItem(2, new ItemStack(Material.EMERALD, 7));
        owner.setLevel(30);
        owner.setExp(0.25f);
        var row = backups.createBackup(owner, "MANUAL");
        assertThat(row.getWorldName()).isEqualTo("home");
        return row;
    }

    private void madeIn(String world) {
        saved.setWorldName(world);
        try {
            module.getDataOperator(BackupMetadata.class).update(saved);
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
        assertThat(backups.getBackup(saved.getId()).getWorldName()).isEqualTo(world);
    }

    private void damage() throws Exception {
        Files.writeString(saved.getBackupFile().toPath(), "# changed\n", StandardOpenOption.APPEND);
        assertThat(backups.verifyChecksum(saved)).isFalse();
    }

    private void holdSomethingElse(PlayerMock owner) {
        owner.getInventory().clear();
        owner.getEnderChest().clear();
        owner.getInventory().setItem(5, new ItemStack(Material.DIRT, 6));
        owner.getInventory().setBoots(new ItemStack(Material.GOLDEN_BOOTS));
        owner.getInventory().setItemInOffHand(new ItemStack(Material.TORCH, 4));
        owner.getEnderChest().setItem(8, new ItemStack(Material.STICK, 2));
        owner.setLevel(4);
        owner.setExp(0.5f);
    }

    private void assertUnchanged(PlayerMock owner) {
        assertState(owner, 5, new ItemStack(Material.DIRT, 6), 0, new ItemStack(Material.GOLDEN_BOOTS),
            new ItemStack(Material.TORCH, 4), 8, new ItemStack(Material.STICK, 2), 4, 0.5f);
    }

    private void assertRestored(PlayerMock owner) {
        assertState(owner, 0, new ItemStack(Material.DIAMOND, 3), 3, new ItemStack(Material.IRON_HELMET),
            new ItemStack(Material.SHIELD), 2, new ItemStack(Material.EMERALD, 7), 30, 0.25f);
    }

    /** Every slot: the one named holds its item, and all others are empty. */
    private void assertState(PlayerMock owner, int slot, ItemStack item, int armorSlot, ItemStack armor,
            ItemStack offHand, int chestSlot, ItemStack chest, int level, float progress) {
        assertOnly(owner.getInventory().getStorageContents(), slot, item);
        assertOnly(owner.getInventory().getArmorContents(), armorSlot, armor);
        assertThat(owner.getInventory().getItemInOffHand()).isEqualTo(offHand);
        assertOnly(owner.getEnderChest().getContents(), chestSlot, chest);
        assertThat(owner.getLevel()).isEqualTo(level);
        assertThat(owner.getExp()).isEqualTo(progress);
    }

    private void assertOnly(ItemStack[] contents, int slot, ItemStack item) {
        for (int i = 0; i < contents.length; i++) {
            if (i == slot) {
                assertThat(contents[i]).as("slot " + i).isEqualTo(item);
            } else {
                assertThat(contents[i] == null || contents[i].isEmpty()).as("slot " + i + " is empty").isTrue();
            }
        }
    }

    private boolean confirmationOpen(PlayerMock viewer) {
        return dialogs.openFor(viewer);
    }

    private void assertNoConfirmation(PlayerMock viewer) {
        assertThat(confirmationOpen(viewer)).as("confirmation open").isFalse();
    }

    private Inventory top(PlayerMock viewer) {
        return viewer.getOpenInventory().getTopInventory();
    }

    private String title(PlayerMock viewer) throws Exception {
        awaitConfirmation(viewer);
        return plain(messages.render(dialogs.dialog().title(), viewer));
    }

    private void answer(boolean yes) {
        dialogs.answer(yes);
        time.advanceTicks(2);
    }

    private List<String> body(PlayerMock viewer) {
        return dialogs.dialog().body().stream().map(line -> plain(messages.render(line, viewer))).toList();
    }

    private List<String> lore(PlayerMock viewer, int slot) {
        return icon(viewer, slot).lore().stream().map(line -> plain(messages.render(line, viewer))).toList();
    }

    /** From the page last shown: MockBukkit drops names and lore when an item is put into an inventory. */
    private ItemSpec icon(PlayerMock viewer, int slot) {
        GridSession session = shown.get(viewer.getUniqueId());
        assertThat(session.isOpen()).isTrue();
        return session.current().item(GridSlot.ofIndex(slot)).orElseThrow().icon();
    }

    private void setUi(UiService replacement) throws ReflectiveOperationException {
        for (Object page : new Object[] {browser, preview, confirmation}) {
            var field = page.getClass().getDeclaredField("ui");
            field.setAccessible(true);
            field.set(page, replacement);
        }
    }

    private String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    private List<String> replies(PlayerMock to) {
        List<String> lines = new ArrayList<>();
        for (Component line = to.nextComponentMessage(); line != null; line = to.nextComponentMessage()) {
            lines.add(plain(line));
        }
        return lines;
    }

    private void drain(PlayerMock to) {
        replies(to);
    }
}
