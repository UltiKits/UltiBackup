package com.ultikits.plugins.backup.paper;

import com.ultikits.ultitools.UltiTools;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

final class LegacyBackupProbe {
    private static final NamespacedKey MARKER = new NamespacedKey("backup_probe", "marker");
    private static final String CHECKSUM = "d7320a73a2c080721c021ed0fc3f2ed20f024f30de125886317c379017130a5d";

    static void restore() throws IOException, ReflectiveOperationException {
        var framework = (UltiTools) Bukkit.getPluginManager().getPlugin("UltiTools");
        var module = framework.getPluginManager().getPluginList().stream()
                .filter(candidate -> "UltiBackup".equals(candidate.getPluginName())).findFirst().orElseThrow();
        Class<?> contentType = module.getClass().getClassLoader()
                .loadClass("com.ultikits.plugins.backup.entity.BackupContent");
        Path fixture = Files.createTempFile("ultibackup-legacy-", ".yml");
        try {
            try (var resource = Objects.requireNonNull(
                    LegacyBackupProbe.class.getResourceAsStream("/legacy/paper-1.21.11-backup.yml"))) {
                Files.copy(resource, fixture, StandardCopyOption.REPLACE_EXISTING);
            }
            byte[] original = Files.readAllBytes(fixture);
            expect("legacy checksum", true, contentType.getMethod("verifyChecksum", File.class, String.class)
                    .invoke(null, fixture.toFile(), CHECKSUM));
            Object content = contentType.getMethod("loadFromFile", File.class).invoke(null, fixture.toFile());
            expect("unreadable part", null, contentType.getMethod("findUnreadablePart").invoke(content));

            var restored = new PlayerState();
            restored.storage[0] = new ItemStack(Material.DIRT, 8);
            restored.armor[1] = new ItemStack(Material.LEATHER_LEGGINGS);
            restored.offhand = new ItemStack(Material.CARROT, 2);
            restored.enderChest.setItem(0, new ItemStack(Material.DIRT, 7));
            restored.level = 1;
            restored.exp = 0.75f;
            contentType.getMethod("restoreToPlayer", Player.class, boolean.class, boolean.class, boolean.class)
                    .invoke(content, restored.player(), true, true, true);

            assertRestoredState(restored);
            Object current = contentType.getMethod("fromPlayer", Player.class, boolean.class, boolean.class, boolean.class)
                    .invoke(null, restored.player(), true, true, true);
            var same = contentType.getMethod("sameContent", contentType);
            expect("content unchanged by the format and game version, compared off the server thread", true,
                    CompletableFuture.supplyAsync(() -> invoke(same, content, current)).join());
            restored.enderChest.setItem(26, new ItemStack(Material.DIAMOND, 12));
            Object changed = contentType.getMethod("fromPlayer", Player.class, boolean.class, boolean.class, boolean.class)
                    .invoke(null, restored.player(), true, true, true);
            expect("changed ender chest", false, same.invoke(content, changed));
            expect("original YAML bytes unchanged", true, Arrays.equals(original, Files.readAllBytes(fixture)));
        } finally {
            Files.deleteIfExists(fixture);
        }
    }

    private static Object invoke(Method method, Object target, Object argument) {
        try {
            return method.invoke(target, argument);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private static void assertRestoredState(PlayerState restored) {
        ItemStack sword = Objects.requireNonNull(restored.storage[7], "inventory slot 7");
        expect("sword type", Material.DIAMOND_SWORD, sword.getType());
        expect("sword count", 1, sword.getAmount());
        expect("sword name", Component.text("6.x Backup", NamedTextColor.AQUA), sword.getItemMeta().displayName());
        expect("sword lore", List.of(Component.text("第一行"), Component.text("second line", NamedTextColor.GRAY)),
                sword.getItemMeta().lore());
        expect("sword enchantments", Map.of(Enchantment.SHARPNESS, 3), sword.getEnchantments());
        expect("sword glint component", false, sword.getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE));
        expect("sword PDC", "legacy-value", sword.getPersistentDataContainer().get(MARKER, PersistentDataType.STRING));

        ItemStack apples = Objects.requireNonNull(restored.storage[35], "inventory slot 35");
        expect("apple type", Material.GOLDEN_APPLE, apples.getType());
        expect("apple count", 7, apples.getAmount());
        expect("apple max stack component", 16, apples.getData(DataComponentTypes.MAX_STACK_SIZE));
        for (int slot = 0; slot < restored.storage.length; slot++) {
            if (slot != 7 && slot != 35) {
                expect("empty inventory slot " + slot, null, restored.storage[slot]);
            }
        }
        for (int slot = 0; slot < restored.armor.length; slot++) {
            expect("armor slot " + slot, slot == 3 ? new ItemStack(Material.DIAMOND_HELMET) : null, restored.armor[slot]);
        }
        expect("off-hand", new ItemStack(Material.TORCH, 5), restored.offhand);
        for (int slot = 0; slot < restored.enderChest.getSize(); slot++) {
            expect("ender chest slot " + slot, slot == 26 ? new ItemStack(Material.DIAMOND, 11) : null,
                    restored.enderChest.getItem(slot));
        }
        expect("experience level", 17, restored.level);
        expect("experience progress", 0.25f, restored.exp);
    }

    private static void expect(String label, Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) {
            throw new AssertionError(label + ": expected " + expected + ", got " + actual);
        }
    }

    private static final class PlayerState {
        private final ItemStack[] storage = new ItemStack[36];
        private final ItemStack[] armor = new ItemStack[4];
        private final Inventory enderChest = Bukkit.createInventory(null, 27);
        private ItemStack offhand;
        private int level;
        private float exp;

        private Player player() {
            ClassLoader loader = Player.class.getClassLoader();
            PlayerInventory inventory = (PlayerInventory) Proxy.newProxyInstance(loader,
                    new Class<?>[]{PlayerInventory.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "clear" -> {
                                Arrays.fill(storage, null);
                                Arrays.fill(armor, null);
                                offhand = null;
                            }
                            case "getStorageContents" -> { return storage.clone(); }
                            case "getArmorContents" -> { return armor.clone(); }
                            case "getItemInOffHand" -> { return offhand; }
                            case "setItem" -> storage[(int) args[0]] = (ItemStack) args[1];
                            case "setArmorContents" -> System.arraycopy(args[0], 0, armor, 0, armor.length);
                            case "setItemInOffHand" -> offhand = (ItemStack) args[0];
                            default -> throw new AssertionError(method);
                        }
                        return null;
                    });
            return (Player) Proxy.newProxyInstance(loader,
                    new Class<?>[]{Player.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "getInventory" -> { return inventory; }
                            case "getEnderChest" -> { return enderChest; }
                            case "getLevel" -> { return level; }
                            case "getExp" -> { return exp; }
                            case "setLevel" -> level = (int) args[0];
                            case "setExp" -> exp = (float) args[0];
                            default -> throw new AssertionError(method);
                        }
                        return null;
                    });
        }
    }
}
