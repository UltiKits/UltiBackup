package com.ultikits.plugins.backup.entity;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Objects;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Backup content POJO (cold data).
 * Contains serialized inventory data, stored in YAML files on disk.
 *
 * @author wisdomme
 * @version 2.0.0
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BackupContent {
    
    /**
     * File header warning message.
     */
    public static final String FILE_HEADER = 
        "# !!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!\n" +
        "# DO NOT MODIFY THIS FILE! 请勿修改此文件！\n" +
        "# Any modification will cause checksum verification failure\n" +
        "# 任何修改都会导致校验和验证失败，备份将无法恢复\n" +
        "# !!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!\n" +
        "# Checksum: %s\n" +
        "\n";
    
    /**
     * Serialized inventory contents (YAML format).
     */
    private String inventoryContents;
    
    /**
     * Serialized armor contents (YAML format).
     */
    private String armorContents;
    
    /**
     * Serialized offhand item (YAML format).
     */
    private String offhandItem;
    
    /**
     * Serialized ender chest contents (YAML format).
     */
    private String enderchestContents;
    
    /**
     * Experience level.
     */
    private int expLevel;
    
    /**
     * Experience progress (0.0 - 1.0).
     */
    private float expProgress;

    /**
     * Whether this backup holds the player's experience: false for a backup taken with
     * {@code backup_exp: false}, whose file carries no experience keys, so a restore leaves the
     * player's experience as it is whatever {@code backup_exp} says then (UltiKits/UltiBackup#27).
     * A file in the format before that change always carries experience, and loads as captured.
     */
    @Builder.Default
    private boolean experienceCaptured = true;

    /**
     * The key written last in every backup file since UltiKits/UltiBackup#27. A file cut off before it
     * is not a whole backup; a file without it is in the earlier format, which always ended with
     * {@code expProgress}.
     */
    private static final String END_MARKER = "complete";

    /**
     * The key written first in every backup file since UltiKits/UltiBackup#27, naming its format. A
     * file that has it must end with {@link #END_MARKER}; only a file without it is read by the
     * earlier format's rule. Inferring the earlier format from a missing end marker alone would
     * accept a current file cut off inside its last value.
     */
    private static final String FORMAT_KEY = "format";

    /** The value of {@link #FORMAT_KEY} this version writes. */
    private static final int FORMAT_VERSION = 2;

    /**
     * A backup holding experience: the constructor this class had before
     * {@link #experienceCaptured} existed, kept so code built against it still compiles.
     *
     * @param inventoryContents  serialized inventory
     * @param armorContents      serialized armor, or {@code null} when armor was not captured
     * @param offhandItem        serialized off-hand item
     * @param enderchestContents serialized ender chest, or {@code null} when it was not captured
     * @param expLevel           experience level
     * @param expProgress        experience progress (0.0 - 1.0)
     */
    public BackupContent(String inventoryContents, String armorContents, String offhandItem,
            String enderchestContents, int expLevel, float expProgress) {
        this(inventoryContents, armorContents, offhandItem, enderchestContents, expLevel, expProgress, true);
    }
    
    /**
     * Create backup content from player.
     *
     * @param player the player
     * @param backupArmor whether to backup armor
     * @param backupEnderchest whether to backup ender chest
     * @param backupExp whether to backup experience
     * @return the backup content
     */
    public static BackupContent fromPlayer(Player player, boolean backupArmor, 
            boolean backupEnderchest, boolean backupExp) {
        BackupContentBuilder builder = BackupContent.builder();
        
        // Serialize inventory
        builder.inventoryContents(serializeItems(player.getInventory().getStorageContents()));
        
        // Serialize armor
        if (backupArmor) {
            builder.armorContents(serializeItems(player.getInventory().getArmorContents()));
            builder.offhandItem(serializeItem(player.getInventory().getItemInOffHand()));
        }
        
        // Serialize ender chest
        if (backupEnderchest) {
            builder.enderchestContents(serializeItems(player.getEnderChest().getContents()));
        }
        
        // Experience
        builder.experienceCaptured(backupExp);
        if (backupExp) {
            builder.expLevel(player.getLevel());
            builder.expProgress(player.getExp());
        }
        
        return builder.build();
    }
    
    /**
     * Save content to a new file with SHA-256 checksum, without replacing an existing file.
     *
     * @param file the file to save to
     * @return the SHA-256 checksum of the content
     * @throws IOException if save fails
     */
    public String saveToFile(File file) throws IOException {
        return saveYaml(file, toYaml());
    }

    /** Finish Bukkit serialization on the snapshot thread. */
    public String toYaml() {
        // Create YAML content
        YamlConfiguration yaml = new YamlConfiguration();
        // Written first: a file that has it is of this format and must end with the end marker.
        yaml.set(FORMAT_KEY, FORMAT_VERSION);
        // Always written, even for an empty inventory: loadFromFile refuses a file without it.
        yaml.set("inventory", inventoryContents == null ? "" : inventoryContents);
        yaml.set("armor", armorContents);
        // Armor and off-hand are written together or not at all (loadFromFile refuses one without the
        // other): with an armor part, no off-hand text is an empty hand, written as blank text; without
        // one, the off-hand is never restored, so it is not written.
        yaml.set("offhand", armorContents == null ? null : (offhandItem == null ? "" : offhandItem));
        yaml.set("enderchest", enderchestContents);
        // Experience is written only when it was captured, so a restore can tell a backup without it
        // from one taken at level 0 (UltiKits/UltiBackup#27).
        if (experienceCaptured) {
            yaml.set("expLevel", expLevel);
            yaml.set("expProgress", expProgress);
        }
        // Written last: loadFromFile refuses a file of this format that does not end with it.
        yaml.set(END_MARKER, true);

        return yaml.saveToString();
    }

    /** Persist an already serialized snapshot without accessing Bukkit. */
    public static String saveYaml(File file, String yamlContent) throws IOException {
        // Ensure parent directory exists
        if (file.getParentFile() != null && !file.getParentFile().exists()) {
            file.getParentFile().mkdirs();
        }

        // Calculate SHA-256 checksum
        String checksum = calculateChecksum(yamlContent);
        
        // Write file with header
        try (BufferedWriter writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            writer.write(String.format(FILE_HEADER, checksum));
            writer.write(yamlContent);
        }
        
        return checksum;
    }
    
    /** Return the checked YAML text, or null if the checksum is absent or does not match. */
    public static String readVerified(File file, String expectedChecksum) throws IOException {
        String source = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        return expectedChecksum != null
            && verifyChecksum(new BufferedReader(new StringReader(source)), expectedChecksum) ? source : null;
    }

    /**
     * Load content from file.
     *
     * @param file the file to load from
     * @return the backup content
     * @throws IOException if load fails
     */
    public static BackupContent loadFromFile(File file) throws IOException {
        return loadFromFile(file, null).content();
    }

    public record LoadedBackup(BackupContent content, boolean checksumVerified) {}

    /** Check the same snapshot that is parsed, without rejecting a forced restore on mismatch. */
    public static LoadedBackup loadFromFile(File file, String expectedChecksum) throws IOException {
        // Match Paper's UTF-8 replacement decoding even when a comment contains malformed bytes.
        String source = expectedChecksum == null ? null
            : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        BackupContent content = parse(file, source);
        boolean verified = expectedChecksum != null
            && verifyChecksum(new BufferedReader(new StringReader(source)), expectedChecksum);
        return new LoadedBackup(content, verified);
    }

    /** Parse the exact text retained by the checksum check. */
    public static BackupContent parse(File file, String source) throws IOException {
        // Not YamlConfiguration#loadConfiguration: for a body it cannot parse, that logs and returns
        // an EMPTY configuration, every part then reads as blank, and a restore would clear the
        // player's inventory and apply nothing (UltiKits/UltiBackup#21). A file this module wrote
        // always carries the "inventory" key (saveToFile sets it even for an empty inventory) and
        // ends with the end marker (the last key it writes, always set) -- or, in the format before
        // UltiKits/UltiBackup#27, with "expProgress" -- so a file without either is not a whole
        // backup: saveToFile writes in one pass, and a crash or a full disk leaves a prefix.
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            if (source == null) {
                yaml.load(file);
            } else {
                yaml.loadFromString(source);
            }
        } catch (InvalidConfigurationException e) {
            throw new IOException("Backup file is not valid YAML: " + file.getName(), e);
        }
        if (!yaml.contains("inventory")) {
            throw new IOException("Backup file has no inventory section: " + file.getName());
        }
        boolean marked = yaml.contains(END_MARKER);
        if (marked && !(yaml.isBoolean(END_MARKER) && yaml.getBoolean(END_MARKER))) {
            throw new IOException("Backup file end marker is not true: " + file.getName());
        }
        if (yaml.contains(FORMAT_KEY)) {
            if (!yaml.isInt(FORMAT_KEY) || yaml.getInt(FORMAT_KEY) != FORMAT_VERSION) {
                throw new IOException("Backup file format is not one this version reads: " + file.getName());
            }
            if (!marked) {
                throw new IOException("Backup file is incomplete (no end marker): " + file.getName());
            }
        } else if (!marked && !yaml.contains("expProgress")) {
            throw new IOException("Backup file is incomplete (no end marker, and no expProgress, the last key of "
                    + "the earlier format): " + file.getName());
        }
        // Experience is both keys or neither: neither means it was not captured (UltiKits/UltiBackup#27).
        boolean hasExperience = yaml.contains("expLevel") || yaml.contains("expProgress");
        // The typed getters below turn a missing or mistyped key into a default ("" or 0) that a
        // restore would apply. saveToFile writes the four parts as text, armor and off-hand together
        // or not at all, and both experience values as numbers, always: refuse any other shape here.
        for (String part : new String[] {"inventory", "armor", "offhand", "enderchest"}) {
            if (yaml.contains(part) && !yaml.isString(part)) {
                throw new IOException("Backup file part is not text: " + part + " in " + file.getName());
            }
        }
        if (yaml.contains("armor") != yaml.contains("offhand")) {
            throw new IOException("Backup file has armor or off-hand without the other: " + file.getName());
        }
        if (hasExperience && (!yaml.isInt("expLevel") || !(yaml.get("expProgress") instanceof Number))) {
            throw new IOException("Backup file experience is incomplete or not a number: " + file.getName());
        }

        return BackupContent.builder()
            .inventoryContents(yaml.getString("inventory", ""))
            // No default: a missing armor or off-hand key means the backup was taken without armor
            // (backup_armor: false writes neither key), which a restore must tell apart from armor that
            // was empty when it was taken (written as '') (UltiKits/UltiBackup#25).
            .armorContents(yaml.getString("armor"))
            .offhandItem(yaml.getString("offhand"))
            // Older writers also omitted this key when disabled and wrote '' for an empty chest.
            .enderchestContents(yaml.getString("enderchest"))
            .expLevel(yaml.getInt("expLevel", 0))
            .expProgress((float) yaml.getDouble("expProgress", 0.0))
            .experienceCaptured(hasExperience)
            .build();
    }
    
    /**
     * Verify file checksum.
     *
     * @param file the file to verify
     * @param expectedChecksum the expected checksum
     * @return true if checksum matches
     * @throws IOException if read fails
     */
    public static boolean verifyChecksum(File file, String expectedChecksum) throws IOException {
        if (!file.exists() || expectedChecksum == null) {
            return false;
        }
        
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            return verifyChecksum(reader, expectedChecksum);
        }
    }

    private static boolean verifyChecksum(BufferedReader reader, String expectedChecksum) throws IOException {
        // Read file and extract YAML content (skip header comments)
        StringBuilder contentBuilder = new StringBuilder();
        boolean inContent = false;
        String line;
        while ((line = reader.readLine()) != null) {
            if (!inContent && !line.startsWith("#")) {
                inContent = true;
            }
            if (inContent) {
                contentBuilder.append(line).append("\n");
            }
        }
        
        String actualChecksum = calculateChecksum(contentBuilder.toString().trim() + "\n");
        return expectedChecksum.equals(actualChecksum);
    }
    
    /**
     * Calculate SHA-256 checksum of string.
     *
     * @param content the content to hash
     * @return the SHA-256 checksum (hex string)
     */
    public static String calculateChecksum(String content) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(content.getBytes(StandardCharsets.UTF_8));

            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm not available", e);
        }
    }
    
    /**
     * Restore content to player.
     * <p>
     * Every part the restore will apply is read back first. If any part whose stored text is not
     * blank cannot be read back, or, when experience is restored, the level is negative or the
     * progress is outside 0-1, this throws {@link UnreadablePartException} before anything is
     * cleared or applied, so the player's inventory is left exactly as it was
     * (UltiKits/UltiBackup#21). A blank part is a part that was genuinely empty when it was backed
     * up, and is restored as empty, as before.
     *
     * @param player the player
     * @param restoreArmor whether to restore armor
     * @param restoreEnderchest whether to restore ender chest
     * @param restoreExp whether to restore experience
     * @throws UnreadablePartException if a part that is not blank cannot be read back, or, when
     *                                 experience is restored, the level is negative or the
     *                                 progress is outside 0-1; nothing has been changed on the
     *                                 player
     */
    public void restoreToPlayer(Player player, boolean restoreArmor, 
            boolean restoreEnderchest, boolean restoreExp) {
        // Read everything first. Nothing below this block may run unless every part read back.
        ItemStack[] contents = readItems(inventoryContents, PART_INVENTORY);
        ItemStack[] armor = null;
        ItemStack offhand = null;
        if (restoreArmor && armorContents != null) {
            armor = readItems(armorContents, PART_ARMOR);
            offhand = readItem(offhandItem, PART_OFFHAND);
        }
        ItemStack[] enderChest = null;
        restoreEnderchest = restoreEnderchest && enderchestContents != null;
        if (restoreEnderchest) {
            enderChest = readItems(enderchestContents, PART_ENDERCHEST);
        }
        // Experience is restored only when this backup holds it: a backup taken without it leaves the
        // player's experience as it is (UltiKits/UltiBackup#27).
        restoreExp = restoreExp && experienceCaptured;
        // The server refuses a negative level and a progress outside 0-1 (NaN included), and those
        // calls come last, after the inventories are replaced: check them here, before anything.
        if (restoreExp) {
            if (expLevel < 0) {
                throw new UnreadablePartException(PART_EXP_LEVEL, null);
            }
            if (!(expProgress >= 0.0f && expProgress <= 1.0f)) {
                throw new UnreadablePartException(PART_EXP_PROGRESS, null);
            }
        }

        // Clear what the restore replaces. PlayerInventory#clear() empties armor and off-hand too, so
        // unless this restore applies an armor part -- armor restored AND the backup has one -- only the
        // storage slots are cleared: otherwise the armor and off-hand the player is wearing would be
        // destroyed and nothing put back (UltiKits/UltiBackup#25).
        if (restoreArmor && armorContents != null) {
            player.getInventory().clear();
        } else {
            player.getInventory().setStorageContents(new ItemStack[player.getInventory().getStorageContents().length]);
        }
        
        // Restore inventory contents
        if (contents != null) {
            for (int i = 0; i < Math.min(contents.length, 36); i++) {
                if (contents[i] != null) {
                    player.getInventory().setItem(i, contents[i]);
                }
            }
        }
        
        // Restore armor
        if (armor != null) {
            player.getInventory().setArmorContents(armor);
        }
        if (offhand != null) {
            player.getInventory().setItemInOffHand(offhand);
        }
        
        // Restore ender chest
        if (restoreEnderchest) {
            if (enderChest == null) {
                player.getEnderChest().clear();
            } else {
                player.getEnderChest().setContents(enderChest);
            }
        }
        
        // Restore exp
        if (restoreExp) {
            player.setLevel(expLevel);
            player.setExp(expProgress);
        }
    }
    
    /**
     * Whether this backup and {@code other} hold the same items and experience. Parts are compared as items when
     * their text differs: the order of an item's components in the text can change between server runs, and an
     * earlier format or game version writes the same item differently. A part that was not captured equals only
     * another part that was not captured, and a part that cannot be read back equals only identical text.
     */
    public boolean sameContent(BackupContent other) {
        if (experienceCaptured != other.experienceCaptured || experienceCaptured
                && (expLevel != other.expLevel || Float.compare(expProgress, other.expProgress) != 0)) {
            return false;
        }
        try {
            return sameItems(inventoryContents, other.inventoryContents, PART_INVENTORY)
                && sameItems(armorContents, other.armorContents, PART_ARMOR)
                && sameItems(enderchestContents, other.enderchestContents, PART_ENDERCHEST)
                && (Objects.equals(offhandItem, other.offhandItem) || offhandItem != null && other.offhandItem != null
                    && Objects.equals(readItem(offhandItem, PART_OFFHAND), readItem(other.offhandItem, PART_OFFHAND)));
        } catch (UnreadablePartException unreadable) {
            return false;
        }
    }

    private static boolean sameItems(String first, String second, String part) {
        return Objects.equals(first, second) || first != null && second != null
            && Arrays.equals(readItems(first, part), readItems(second, part));
    }

    /**
     * The first part, in the order inventory, armor, off-hand, ender chest, whose stored text is
     * not blank but cannot be read back, or {@code null} when every part reads back.
     *
     * @return the failure for the first unreadable part, or {@code null}
     */
    public UnreadablePartException findUnreadablePart() {
        try {
            readItems(inventoryContents, PART_INVENTORY);
            readItems(armorContents, PART_ARMOR);
            readItem(offhandItem, PART_OFFHAND);
            readItems(enderchestContents, PART_ENDERCHEST);
            return null;
        } catch (UnreadablePartException e) {
            return e;
        }
    }

    /**
     * Get deserialized inventory items.
     *
     * @return the inventory items
     */
    public ItemStack[] getInventoryItems() {
        return deserializeItems(inventoryContents, PART_INVENTORY);
    }
    
    /**
     * Get deserialized armor items.
     *
     * @return the armor items
     */
    public ItemStack[] getArmorItems() {
        return deserializeItems(armorContents, PART_ARMOR);
    }
    
    /**
     * Get deserialized offhand item.
     *
     * @return the offhand item
     */
    public ItemStack getOffhandItemStack() {
        return deserializeItem(offhandItem);
    }
    
    /**
     * Get deserialized ender chest items.
     *
     * @return the ender chest items
     */
    public ItemStack[] getEnderchestItems() {
        return deserializeItems(enderchestContents, PART_ENDERCHEST);
    }
    
    // ============ Serialization Utilities ============
    
    /**
     * Serialize items to YAML string.
     */
    private static String serializeItems(ItemStack[] items) {
        if (items == null) return "";
        
        YamlConfiguration yaml = new YamlConfiguration();
        for (int i = 0; i < items.length; i++) {
            if (items[i] != null) {
                yaml.set("items." + i, items[i]);
            }
        }
        return yaml.saveToString();
    }
    
    /**
     * Serialize single item to YAML string.
     */
    private static String serializeItem(ItemStack item) {
        if (item == null || item.getType().isAir()) return "";
        
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("item", item);
        return yaml.saveToString();
    }
    
    /**
     * Deserialize items from YAML string; {@code null} when blank or unreadable.
     */
    private static ItemStack[] deserializeItems(String data, String part) {
        try {
            return readItems(data, part);
        } catch (UnreadablePartException e) {
            return null;
        }
    }

    /**
     * Deserialize single item from YAML string; {@code null} when blank or unreadable.
     */
    private static ItemStack deserializeItem(String data) {
        try {
            return readItem(data, PART_OFFHAND);
        } catch (UnreadablePartException e) {
            return null;
        }
    }

    /**
     * Read items back from their stored text.
     *
     * @return {@code null} for blank text (a part that was empty when it was backed up)
     * @throws UnreadablePartException if the text is not blank and does not read back as the
     *                                 items section {@link #serializeItems} writes
     */
    private static ItemStack[] readItems(String data, String part) {
        int capacity = capacityOf(part);
        if (data == null || data.isEmpty()) {
            return null;
        }

        try {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(data);

            // serializeItems writes an empty part as blank text, so an items section with no entries is
            // damaged data, not an empty part.
            if (!yaml.isConfigurationSection("items")
                    || yaml.getConfigurationSection("items").getKeys(false).isEmpty()) {
                throw new UnreadablePartException(part, null);
            }

            int maxSlot = 0;
            for (String key : yaml.getConfigurationSection("items").getKeys(false)) {
                int slot = Integer.parseInt(key);
                // A slot outside the inventory the part is applied to cannot have been written by
                // fromPlayer, and applying it would throw after the inventory was already cleared.
                if (slot < 0 || slot >= capacity) {
                    throw new UnreadablePartException(part, null);
                }
                maxSlot = Math.max(maxSlot, slot);
            }

            ItemStack[] result = new ItemStack[maxSlot + 1];
            for (String key : yaml.getConfigurationSection("items").getKeys(false)) {
                int slot = Integer.parseInt(key);
                ItemStack item = yaml.getItemStack("items." + key);
                // serializeItems writes only non-empty slots, so an entry that reads back as
                // nothing, or as air, is an item this server could not rebuild.
                if (item == null || item.getType().isAir()) {
                    throw new UnreadablePartException(part, null);
                }
                result[slot] = item;
            }
            return result;
        } catch (UnreadablePartException e) {
            throw e;
        } catch (Exception e) {
            throw new UnreadablePartException(part, e);
        }
    }

    /**
     * Read one item back from its stored text.
     *
     * @return {@code null} for blank text (no item was held when it was backed up)
     * @throws UnreadablePartException if the text is not blank and does not read back as an item
     */
    private static ItemStack readItem(String data, String part) {
        if (data == null || data.isEmpty()) {
            return null;
        }

        try {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(data);
            ItemStack item = yaml.getItemStack("item");
            // serializeItem writes nothing for an empty hand, so air here is an unreadable item.
            if (item == null || item.getType().isAir()) {
                throw new UnreadablePartException(part, null);
            }
            return item;
        } catch (UnreadablePartException e) {
            throw e;
        } catch (Exception e) {
            throw new UnreadablePartException(part, e);
        }
    }

    /**
     * How many slots the inventory a part is applied to has: 36 storage slots, 4 armor slots, 27
     * ender chest slots (the sizes {@link #fromPlayer} reads them from).
     */
    private static int capacityOf(String part) {
        if (PART_ARMOR.equals(part)) {
            return 4;
        }
        if (PART_ENDERCHEST.equals(part)) {
            return 27;
        }
        return 36;
    }

    /** Stored key of the inventory part, as written in the backup file. */
    public static final String PART_INVENTORY = "inventory";
    /** Stored key of the armor part, as written in the backup file. */
    public static final String PART_ARMOR = "armor";
    /** Stored key of the off-hand part, as written in the backup file. */
    public static final String PART_OFFHAND = "offhand";
    /** Stored key of the ender chest part, as written in the backup file. */
    public static final String PART_ENDERCHEST = "enderchest";
    /** Stored key of the experience level, checked only when a restore applies experience. */
    public static final String PART_EXP_LEVEL = "expLevel";
    /** Stored key of the experience progress, checked only when a restore applies experience. */
    public static final String PART_EXP_PROGRESS = "expProgress";

    /**
     * A part of a backup whose stored text is not blank but cannot be read back into items, or,
     * when a restore applies experience, an experience value the server would refuse.
     */
    public static class UnreadablePartException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final String part;

        /**
         * @param part  the part's stored key ({@link #PART_INVENTORY}, {@link #PART_ARMOR},
         *              {@link #PART_OFFHAND}, {@link #PART_ENDERCHEST}, {@link #PART_EXP_LEVEL} or
         *              {@link #PART_EXP_PROGRESS})
         * @param cause what the reader threw, or {@code null} when the text parsed but held no item
         */
        public UnreadablePartException(String part, Throwable cause) {
            super("Backup part cannot be read: " + part, cause);
            this.part = part;
        }

        /**
         * @return the part's stored key, as written in the backup file
         */
        public String getPart() {
            return part;
        }
    }
}
