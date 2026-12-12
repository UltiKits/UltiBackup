package com.ultikits.plugins.backup.entity;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.UltiBackupTestHelper;
import com.ultikits.ultitools.testkit.UltiToolsTest;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@DisplayName("BackupContent Tests")
@UltiToolsTest(UltiBackup.class)
class BackupContentTest {

    @TempDir
    Path tempDir;

    @Test
    void verifiesUnmodifiedPaper12111Fixture() throws Exception {
        Path isolated = tempDir.resolve("legacy.yml");
        try (InputStream sample = getClass().getResourceAsStream("/legacy/paper-1.21.11-backup.yml")) {
            assertThat(sample).isNotNull();
            Files.copy(sample, isolated);
        }
        assertThat(BackupContent.verifyChecksum(isolated.toFile(),
            "d7320a73a2c080721c021ed0fc3f2ed20f024f30de125886317c379017130a5d")).isTrue();
        BackupContent content = BackupContent.loadFromFile(isolated.toFile());
        assertThat(content.getExpLevel()).isEqualTo(17);
        assertThat(content.getExpProgress()).isEqualTo(0.25f);
        assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(isolated))))
            .isEqualTo("5f4669de42e3f3e420c1c0fbc02477b75e2a2b96e380046b66fed393eaa76714");
    }

    @Test
    void legacyEnderChest() throws IOException {
        Path file = tempDir.resolve("legacy.yml");
        String body = "inventory: ''\nexpLevel: 0\nexpProgress: 0.0\n";
        Files.writeString(file, body);
        assertThat(BackupContent.loadFromFile(file.toFile()).getEnderchestContents()).isNull();
        Files.writeString(file, "enderchest: ''\n" + body);
        assertThat(BackupContent.loadFromFile(file.toFile()).getEnderchestContents()).isEmpty();
    }

    // ==================== Checksum Calculation ====================

    @Nested
    @DisplayName("Checksum Calculation")
    class ChecksumCalculation {

        @Test
        @DisplayName("Should produce consistent SHA-256 for same input")
        void consistentChecksum() {
            String input = "test content";
            String first = BackupContent.calculateChecksum(input);
            String second = BackupContent.calculateChecksum(input);

            assertThat(first).isEqualTo(second);
        }

        @Test
        @DisplayName("Should produce different checksums for different input")
        void differentInput() {
            String a = BackupContent.calculateChecksum("input A");
            String b = BackupContent.calculateChecksum("input B");

            assertThat(a).isNotEqualTo(b);
        }

        @Test
        @DisplayName("Should produce 64-char hex string (SHA-256)")
        void hexLength() {
            String checksum = BackupContent.calculateChecksum("anything");

            assertThat(checksum).hasSize(64);
            assertThat(checksum).matches("[0-9a-f]+");
        }

        @Test
        @DisplayName("Should handle empty string")
        void emptyString() {
            String checksum = BackupContent.calculateChecksum("");
            assertThat(checksum).hasSize(64);
        }
    }

    // ==================== File Save and Load ====================

    @Nested
    @DisplayName("File Save and Load")
    class FileSaveLoad {

        @Test
        @DisplayName("Should save content to file and return checksum")
        void saveReturnsChecksum() throws IOException {
            BackupContent content = BackupContent.builder()
                    .inventoryContents("inv-data")
                    .armorContents("armor-data")
                    .offhandItem("offhand-data")
                    .enderchestContents("ender-data")
                    .expLevel(30)
                    .expProgress(0.5f)
                    .build();

            File file = tempDir.resolve("test_backup.yml").toFile();
            String checksum = content.saveToFile(file);

            assertThat(file).exists();
            assertThat(checksum).isNotNull().hasSize(64);
        }

        @Test
        @DisplayName("Should create parent directories when saving")
        void createParentDirs() throws IOException {
            BackupContent content = BackupContent.builder()
                    .inventoryContents("data")
                    .build();

            File file = tempDir.resolve("nested/deep/backup.yml").toFile();
            content.saveToFile(file);

            assertThat(file).exists();
        }

        @Test
        @DisplayName("Should write header with checksum and warning")
        void headerContainsChecksum() throws IOException {
            BackupContent content = BackupContent.builder()
                    .inventoryContents("test")
                    .build();

            File file = tempDir.resolve("header_test.yml").toFile();
            String checksum = content.saveToFile(file);

            String fileContent = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            assertThat(fileContent).contains("DO NOT MODIFY THIS FILE");
            assertThat(fileContent).contains("Checksum: " + checksum);
        }

        @Test
        @DisplayName("Should round-trip all fields through save/load")
        void roundTrip() throws IOException {
            BackupContent original = BackupContent.builder()
                    .inventoryContents("inv-yaml")
                    .armorContents("armor-yaml")
                    .offhandItem("offhand-yaml")
                    .enderchestContents("ender-yaml")
                    .expLevel(42)
                    .expProgress(0.75f)
                    .build();

            File file = tempDir.resolve("roundtrip.yml").toFile();
            original.saveToFile(file);

            BackupContent loaded = BackupContent.loadFromFile(file);

            assertThat(loaded.getInventoryContents()).isEqualTo("inv-yaml");
            assertThat(loaded.getArmorContents()).isEqualTo("armor-yaml");
            assertThat(loaded.getOffhandItem()).isEqualTo("offhand-yaml");
            assertThat(loaded.getEnderchestContents()).isEqualTo("ender-yaml");
            assertThat(loaded.getExpLevel()).isEqualTo(42);
            assertThat(loaded.getExpProgress()).isEqualTo(0.75f);
        }

        @Test
        @DisplayName("Should refuse a file with no inventory key (not a backup this module wrote)")
        void refusesFileWithoutInventory() throws IOException {
            // Every file saveToFile writes carries the inventory key. A file without it -- one
            // truncated to nothing, or not a backup at all -- used to load as all-blank, and a
            // restore then cleared the player's inventory and reported success (UltiBackup#21).
            File file = tempDir.resolve("minimal.yml").toFile();
            try (BufferedWriter w = new BufferedWriter(
                    new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8))) {
                w.write("someOtherKey: value\n");
            }

            assertThatThrownBy(() -> BackupContent.loadFromFile(file)).isInstanceOf(IOException.class);
        }

        @Test
        @DisplayName("Should refuse a file that ends like a backup but has no inventory key")
        void refusesFileWithoutInventoryEvenWithItsLastKey() throws IOException {
            // The inventory key is checked on its own, not only through the last key: a file with its
            // inventory line removed by hand still ends with expProgress, and would load as all-blank.
            File file = tempDir.resolve("no-inventory.yml").toFile();
            try (BufferedWriter w = new BufferedWriter(
                    new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8))) {
                w.write("armor: ''\nexpLevel: 3\nexpProgress: 0.5\n");
            }

            assertThatThrownBy(() -> BackupContent.loadFromFile(file)).isInstanceOf(IOException.class);
        }

        @Test
        @DisplayName("Should load defaults for missing fields")
        void loadDefaults() throws IOException {
            File file = tempDir.resolve("minimal-with-inventory.yml").toFile();
            try (BufferedWriter w = new BufferedWriter(
                    new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8))) {
                // inventory, expLevel and expProgress are in every saved file; armor/off-hand and
                // ender chest may be missing, and an unknown key is ignored.
                w.write("inventory: ''\nsomeOtherKey: value\nexpLevel: 0\nexpProgress: 0.0\n");
            }

            BackupContent loaded = BackupContent.loadFromFile(file);

            assertThat(loaded.getInventoryContents()).isEmpty();
            // A missing armor part is kept apart from an empty one: it means the backup was taken
            // without armor, and a restore must not clear worn armor it cannot put back (UltiBackup#25).
            assertThat(loaded.getArmorContents()).isNull();
            assertThat(loaded.getOffhandItem()).isNull();
            assertThat(loaded.getExpLevel()).isZero();
            assertThat(loaded.getExpProgress()).isZero();
        }
    }

    // ==================== Checksum Verification ====================

    @Nested
    @DisplayName("Checksum Verification")
    class ChecksumVerification {

        @Test
        @DisplayName("Should verify valid checksum after save")
        void validChecksum() throws IOException {
            BackupContent content = BackupContent.builder()
                    .inventoryContents("verify-data")
                    .expLevel(10)
                    .build();

            File file = tempDir.resolve("verify_valid.yml").toFile();
            String checksum = content.saveToFile(file);

            assertThat(BackupContent.verifyChecksum(file, checksum)).isTrue();
        }

        @Test
        @DisplayName("Should fail verification when content is tampered")
        void tamperedContent() throws IOException {
            BackupContent content = BackupContent.builder()
                    .inventoryContents("original")
                    .build();

            File file = tempDir.resolve("verify_tampered.yml").toFile();
            String checksum = content.saveToFile(file);

            try (BufferedWriter w = new BufferedWriter(
                    new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8))) {
                w.write("extra: tampered\n");
            }

            assertThat(BackupContent.verifyChecksum(file, checksum)).isFalse();
        }

        @Test
        @DisplayName("Should fail verification with wrong checksum")
        void wrongChecksum() throws IOException {
            BackupContent content = BackupContent.builder()
                    .inventoryContents("data")
                    .build();

            File file = tempDir.resolve("verify_wrong.yml").toFile();
            content.saveToFile(file);

            assertThat(BackupContent.verifyChecksum(file, "0000000000000000000000000000000000000000000000000000000000000000"))
                    .isFalse();
        }

        @Test
        @DisplayName("Should fail verification for non-existent file")
        void nonExistentFile() throws IOException {
            File file = tempDir.resolve("nonexistent.yml").toFile();
            assertThat(BackupContent.verifyChecksum(file, "abc")).isFalse();
        }

        @Test
        @DisplayName("Should fail verification with null checksum")
        void nullChecksum() throws IOException {
            File file = tempDir.resolve("null_check.yml").toFile();
            Files.write(file.toPath(), "content".getBytes(StandardCharsets.UTF_8));

            assertThat(BackupContent.verifyChecksum(file, null)).isFalse();
        }

        @Test
        @DisplayName("Should skip header comment lines during verification")
        void skipsHeaderComments() throws IOException {
            BackupContent content = BackupContent.builder()
                    .inventoryContents("skip-header-test")
                    .expLevel(5)
                    .build();

            File file = tempDir.resolve("verify_header.yml").toFile();
            String checksum = content.saveToFile(file);

            String raw = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            assertThat(raw).contains("# DO NOT MODIFY");

            assertThat(BackupContent.verifyChecksum(file, checksum)).isTrue();
        }
    }

    // ==================== Deserialization Edge Cases ====================

    @Nested
    @DisplayName("Deserialization Edge Cases")
    class DeserializationEdgeCases {

        @Test
        @DisplayName("Should return null items for null inventory data")
        void nullInventoryData() {
            BackupContent content = BackupContent.builder()
                    .inventoryContents(null)
                    .build();

            assertThat(content.getInventoryItems()).isNull();
        }

        @Test
        @DisplayName("Should return null items for empty inventory data")
        void emptyInventoryData() {
            BackupContent content = BackupContent.builder()
                    .inventoryContents("")
                    .build();

            assertThat(content.getInventoryItems()).isNull();
        }

        @Test
        @DisplayName("Should return null armor for null armor data")
        void nullArmorData() {
            BackupContent content = BackupContent.builder()
                    .armorContents(null)
                    .build();

            assertThat(content.getArmorItems()).isNull();
        }

        @Test
        @DisplayName("Should return null offhand for null offhand data")
        void nullOffhandData() {
            BackupContent content = BackupContent.builder()
                    .offhandItem(null)
                    .build();

            assertThat(content.getOffhandItemStack()).isNull();
        }

        @Test
        @DisplayName("Should return null offhand for empty offhand data")
        void emptyOffhandData() {
            BackupContent content = BackupContent.builder()
                    .offhandItem("")
                    .build();

            assertThat(content.getOffhandItemStack()).isNull();
        }

        @Test
        @DisplayName("Should return null enderchest for null data")
        void nullEnderchestData() {
            BackupContent content = BackupContent.builder()
                    .enderchestContents(null)
                    .build();

            assertThat(content.getEnderchestItems()).isNull();
        }
    }

    // ==================== fromPlayer Factory ====================

    @Nested
    @DisplayName("fromPlayer Factory")
    class FromPlayerFactory {

        @Test
        @DisplayName("Should capture inventory contents")
        void capturesInventory() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());

            BackupContent content = BackupContent.fromPlayer(player, true, true, true);

            // Empty items serialize to empty YAML string
            assertThat(content.getInventoryContents()).isNotNull();
        }

        @Test
        @DisplayName("Should capture armor when enabled")
        void capturesArmor() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());

            BackupContent content = BackupContent.fromPlayer(player, true, false, false);

            assertThat(content.getArmorContents()).isNotNull();
        }

        @Test
        @DisplayName("Should skip armor when disabled")
        void skipsArmor() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());

            BackupContent content = BackupContent.fromPlayer(player, false, false, false);

            assertThat(content.getArmorContents()).isNull();
            assertThat(content.getOffhandItem()).isNull();
        }

        @Test
        @DisplayName("Should capture enderchest when enabled")
        void capturesEnderchest() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());

            BackupContent content = BackupContent.fromPlayer(player, false, true, false);

            assertThat(content.getEnderchestContents()).isNotNull();
        }

        @Test
        @DisplayName("Should skip enderchest when disabled")
        void skipsEnderchest() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());

            BackupContent content = BackupContent.fromPlayer(player, false, false, false);

            assertThat(content.getEnderchestContents()).isNull();
        }

        @Test
        @DisplayName("Should capture exp when enabled")
        void capturesExp() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());

            BackupContent content = BackupContent.fromPlayer(player, false, false, true);

            assertThat(content.getExpLevel()).isEqualTo(30);
            assertThat(content.getExpProgress()).isEqualTo(0.5f);
        }

        @Test
        @DisplayName("Should skip exp when disabled")
        void skipsExp() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());

            BackupContent content = BackupContent.fromPlayer(player, false, false, false);

            assertThat(content.getExpLevel()).isZero();
            assertThat(content.getExpProgress()).isZero();
        }
    }

    // ==================== restoreToPlayer ====================

    @Nested
    @DisplayName("restoreToPlayer")
    class RestoreToPlayer {

        @Test
        @DisplayName("Should clear the whole inventory before a restore that restores an armor part")
        void clearsInventory() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder().armorContents("").build();

            content.restoreToPlayer(player, true, false, false);

            verify(player.getInventory()).clear();
        }

        @Test
        @DisplayName("Should clear only the storage slots when armor is not restored (UltiBackup#25)")
        void clearsOnlyStorageWithoutArmor() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder().build();

            content.restoreToPlayer(player, false, false, false);

            verify(player.getInventory(), never()).clear();
            verify(player.getInventory()).setStorageContents(any(ItemStack[].class));
        }

        @Test
        @DisplayName("Should restore exp level and progress when enabled")
        void restoresExp() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .expLevel(42)
                    .expProgress(0.8f)
                    .build();

            content.restoreToPlayer(player, false, false, true);

            verify(player).setLevel(42);
            verify(player).setExp(0.8f);
        }

        @Test
        @DisplayName("Should not restore exp when disabled")
        void skipsExp() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .expLevel(42)
                    .expProgress(0.8f)
                    .build();

            content.restoreToPlayer(player, false, false, false);

            verify(player, never()).setLevel(anyInt());
            verify(player, never()).setExp(anyFloat());
        }

        @Test
        @DisplayName("Should skip armor restore when disabled")
        void skipsArmor() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .armorContents("some-data")
                    .build();

            content.restoreToPlayer(player, false, false, false);

            verify(player.getInventory(), never()).setArmorContents(any());
        }

        @Test
        @DisplayName("Should skip enderchest restore when disabled")
        void skipsEnderchest() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .enderchestContents("some-data")
                    .build();

            content.restoreToPlayer(player, false, false, false);

            verify(player.getEnderChest(), never()).setContents(any());
        }

        @Test
        @DisplayName("Should handle null inventory contents gracefully")
        void nullInventoryContents() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .inventoryContents(null)
                    .armorContents("")
                    .build();

            content.restoreToPlayer(player, true, true, true);

            // Should not throw
            verify(player.getInventory()).clear();
        }

        @Test
        @DisplayName("Should handle null armor contents gracefully")
        void nullArmorContents() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .armorContents(null)
                    .build();

            content.restoreToPlayer(player, true, false, false);

            verify(player.getInventory(), never()).setArmorContents(any());
        }

        @Test
        @DisplayName("Should handle null enderchest contents gracefully")
        void nullEnderchestContents() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .enderchestContents(null)
                    .build();

            content.restoreToPlayer(player, false, true, false);

            verify(player.getEnderChest(), never()).setContents(any());
        }
    }

    // ==================== restoreToPlayer armor/enderchest branches ====================

    @Nested
    @DisplayName("restoreToPlayer armor/enderchest with non-null data but flag off")
    class RestoreArmorEnderchestBranches {

        @Test
        @DisplayName("Should skip armor when flag is true but armorContents is null")
        void armorFlagTrueContentNull() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .armorContents(null)
                    .offhandItem(null)
                    .build();

            content.restoreToPlayer(player, true, false, false);
            // armorContents null => skip setArmorContents
            verify(player.getInventory(), never()).setArmorContents(any());
        }

        @Test
        @DisplayName("Should skip enderchest when flag is true but enderchestContents is null")
        void enderchestFlagTrueContentNull() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .enderchestContents(null)
                    .build();

            content.restoreToPlayer(player, false, true, false);
            verify(player.getEnderChest(), never()).setContents(any());
        }

        @Test
        @DisplayName("Should restore with all flags enabled but empty content")
        void allFlagsEmptyContent() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .inventoryContents("")
                    .armorContents("")
                    .offhandItem("")
                    .enderchestContents("")
                    .expLevel(0)
                    .expProgress(0f)
                    .build();

            content.restoreToPlayer(player, true, true, true);

            // Empty strings should not cause NPEs
            verify(player).setLevel(0);
            verify(player).setExp(0f);
        }
    }

    // ==================== fromPlayer all flags off ====================

    @Nested
    @DisplayName("fromPlayer all disabled")
    class FromPlayerAllDisabled {

        @Test
        @DisplayName("Should only capture inventory when all optional flags disabled")
        void onlyInventory() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());

            BackupContent content = BackupContent.fromPlayer(player, false, false, false);

            assertThat(content.getInventoryContents()).isNotNull();
            assertThat(content.getArmorContents()).isNull();
            assertThat(content.getOffhandItem()).isNull();
            assertThat(content.getEnderchestContents()).isNull();
            assertThat(content.getExpLevel()).isZero();
        }

        @Test
        @DisplayName("Should capture all when all flags enabled")
        void allEnabled() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());

            BackupContent content = BackupContent.fromPlayer(player, true, true, true);

            assertThat(content.getInventoryContents()).isNotNull();
            assertThat(content.getArmorContents()).isNotNull();
            assertThat(content.getEnderchestContents()).isNotNull();
            assertThat(content.getExpLevel()).isEqualTo(30);
            assertThat(content.getExpProgress()).isEqualTo(0.5f);
        }
    }

    // ==================== FILE_HEADER constant ====================

    @Nested
    @DisplayName("FILE_HEADER")
    class FileHeaderConstant {

        @Test
        @DisplayName("Should contain warning text")
        void containsWarning() {
            assertThat(BackupContent.FILE_HEADER).contains("DO NOT MODIFY");
            assertThat(BackupContent.FILE_HEADER).contains("请勿修改此文件");
        }

        @Test
        @DisplayName("Should contain checksum placeholder")
        void containsPlaceholder() {
            assertThat(BackupContent.FILE_HEADER).contains("Checksum: %s");
        }
    }

    // ==================== All-args constructor ====================

    @Nested
    @DisplayName("All-args Constructor")
    class AllArgsConstructor {

        @Test
        @DisplayName("Should set all fields")
        void allFields() {
            BackupContent content = new BackupContent("inv", "armor", "offhand", "ender", 50, 0.9f);

            assertThat(content.getInventoryContents()).isEqualTo("inv");
            assertThat(content.getArmorContents()).isEqualTo("armor");
            assertThat(content.getOffhandItem()).isEqualTo("offhand");
            assertThat(content.getEnderchestContents()).isEqualTo("ender");
            assertThat(content.getExpLevel()).isEqualTo(50);
            assertThat(content.getExpProgress()).isEqualTo(0.9f);
        }
    }

    // ==================== Setters (@Data) ====================

    @Nested
    @DisplayName("Setters")
    class SetterTests {

        @Test
        @DisplayName("Should set and get fields via setters")
        void settersWork() {
            BackupContent content = new BackupContent();
            content.setInventoryContents("new-inv");
            content.setArmorContents("new-armor");
            content.setOffhandItem("new-offhand");
            content.setEnderchestContents("new-ender");
            content.setExpLevel(77);
            content.setExpProgress(0.33f);

            assertThat(content.getInventoryContents()).isEqualTo("new-inv");
            assertThat(content.getArmorContents()).isEqualTo("new-armor");
            assertThat(content.getOffhandItem()).isEqualTo("new-offhand");
            assertThat(content.getEnderchestContents()).isEqualTo("new-ender");
            assertThat(content.getExpLevel()).isEqualTo(77);
            assertThat(content.getExpProgress()).isEqualTo(0.33f);
        }
    }

    // ==================== Builder ====================

    @Nested
    @DisplayName("Builder")
    class BuilderTests {

        @Test
        @DisplayName("Should create with all defaults via no-arg constructor")
        void noArgDefaults() {
            BackupContent content = new BackupContent();

            assertThat(content.getExpLevel()).isZero();
            assertThat(content.getExpProgress()).isZero();
            assertThat(content.getInventoryContents()).isNull();
        }

        @Test
        @DisplayName("Should create with builder values")
        void builderValues() {
            BackupContent content = BackupContent.builder()
                    .expLevel(99)
                    .expProgress(0.99f)
                    .inventoryContents("inv")
                    .build();

            assertThat(content.getExpLevel()).isEqualTo(99);
            assertThat(content.getExpProgress()).isEqualTo(0.99f);
            assertThat(content.getInventoryContents()).isEqualTo("inv");
        }
    }

    // ==================== restoreToPlayer with non-null invalid data ====================

    @Nested
    @DisplayName("restoreToPlayer deserialization failures")
    class RestoreDeserializationFailures {

        @Test
        @DisplayName("Should refuse invalid inventory data before clearing anything")
        void invalidInventoryData() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .inventoryContents("not valid yaml: {{{")
                    .build();

            // Used to be swallowed: the inventory was cleared, nothing was restored, and the restore
            // reported success (UltiBackup#21). Now it is refused before the inventory is touched.
            assertThatThrownBy(() -> content.restoreToPlayer(player, false, false, false))
                    .isInstanceOf(BackupContent.UnreadablePartException.class);
            verify(player.getInventory(), never()).clear();
        }

        @Test
        @DisplayName("Should handle empty armor contents string with flag true")
        void emptyArmorWithFlag() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .armorContents("")
                    .offhandItem("")
                    .build();

            content.restoreToPlayer(player, true, false, false);

            // Empty string -> deserializeItems returns null -> skip setArmorContents
            verify(player.getInventory(), never()).setArmorContents(any());
        }

        @Test
        @DisplayName("Should handle empty enderchest contents with flag true")
        void emptyEnderchestWithFlag() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .enderchestContents("")
                    .build();

            content.restoreToPlayer(player, false, true, false);

            verify(player.getEnderChest()).clear();
        }

        @Test
        @DisplayName("Should refuse invalid armor and off-hand data before clearing anything")
        void invalidOffhandData() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            BackupContent content = BackupContent.builder()
                    .armorContents("not: valid items section")
                    .offhandItem("not: valid item section")
                    .build();

            // restoreArmor=true: armor text with no items section cannot be read back, so the
            // restore is refused before anything is cleared (UltiBackup#21).
            assertThatThrownBy(() -> content.restoreToPlayer(player, true, false, false))
                    .isInstanceOf(BackupContent.UnreadablePartException.class);
            verify(player.getInventory(), never()).clear();
        }
    }

    // ==================== getInventoryItems/getArmorItems/getEnderchestItems with invalid YAML ====================

    @Nested
    @DisplayName("Deserialization with invalid YAML")
    class DeserializationInvalidYaml {

        @Test
        @DisplayName("Should return null for YAML without items section")
        void noItemsSection() {
            BackupContent content = BackupContent.builder()
                    .inventoryContents("someKey: someValue")
                    .build();

            assertThat(content.getInventoryItems()).isNull();
        }

        @Test
        @DisplayName("Should return null for malformed YAML")
        void malformedYaml() {
            BackupContent content = BackupContent.builder()
                    .inventoryContents("totally not valid yaml: {{{}}")
                    .build();

            assertThat(content.getInventoryItems()).isNull();
        }

        @Test
        @DisplayName("Should return null armor items for empty string")
        void emptyArmorString() {
            BackupContent content = BackupContent.builder()
                    .armorContents("")
                    .build();

            assertThat(content.getArmorItems()).isNull();
        }

        @Test
        @DisplayName("Should return null enderchest items for empty string")
        void emptyEnderchestString() {
            BackupContent content = BackupContent.builder()
                    .enderchestContents("")
                    .build();

            assertThat(content.getEnderchestItems()).isNull();
        }

        @Test
        @DisplayName("Should return null offhand for invalid YAML")
        void invalidOffhandYaml() {
            BackupContent content = BackupContent.builder()
                    .offhandItem("not valid yaml {{{}}")
                    .build();

            assertThat(content.getOffhandItemStack()).isNull();
        }

        @Test
        @DisplayName("Should return null offhand for YAML without item key")
        void offhandNoItemKey() {
            BackupContent content = BackupContent.builder()
                    .offhandItem("someOtherKey: value")
                    .build();

            // yaml.getItemStack("item") returns null when "item" key doesn't exist
            assertThat(content.getOffhandItemStack()).isNull();
        }
    }

    // ==================== @Data equals/hashCode/toString ====================

    @Nested
    @DisplayName("Data contract (equals, hashCode, toString)")
    class DataContract {

        @Test
        @DisplayName("Should implement equals correctly")
        void equalsTest() {
            BackupContent a = BackupContent.builder()
                    .inventoryContents("inv")
                    .armorContents("armor")
                    .expLevel(10)
                    .expProgress(0.5f)
                    .build();
            BackupContent b = BackupContent.builder()
                    .inventoryContents("inv")
                    .armorContents("armor")
                    .expLevel(10)
                    .expProgress(0.5f)
                    .build();

            assertThat(a).isEqualTo(b);
            assertThat(a.hashCode()).isEqualTo(b.hashCode());
        }

        @Test
        @DisplayName("Should not equal when different")
        void notEqual() {
            BackupContent a = BackupContent.builder()
                    .inventoryContents("inv1")
                    .build();
            BackupContent b = BackupContent.builder()
                    .inventoryContents("inv2")
                    .build();

            assertThat(a).isNotEqualTo(b);
        }

        @Test
        @DisplayName("Should implement toString")
        void toStringTest() {
            BackupContent content = BackupContent.builder()
                    .inventoryContents("inv-data")
                    .expLevel(42)
                    .build();

            String str = content.toString();
            assertThat(str).contains("inv-data");
            assertThat(str).contains("42");
        }
    }

    // ==================== Lombok-generated equals()/hashCode() branch coverage ====================
    //
    // BackupContent's @Data equals() carries a null-safe branch pair per reference field
    // (`this$x == null ? other$x != null : !this$x.equals(other$x)`) for each of its four String
    // fields, plus a direct comparison branch for expLevel (int) and expProgress (float). Only
    // pinning the "both populated and different" direction (as DataContract.notEqual above does)
    // leaves the null-vs-value direction of every field's branch, and the whole int/float
    // comparisons, unexercised. These tests pin the equals()/hashCode() contract per field.
    @Nested
    @DisplayName("equals()/hashCode() contract, field by field")
    class EqualsHashCodeContract {

        private BackupContent full() {
            return BackupContent.builder()
                    .inventoryContents("inv")
                    .armorContents("armor")
                    .offhandItem("offhand")
                    .enderchestContents("enderchest")
                    .expLevel(10)
                    .expProgress(0.5f)
                    .build();
        }

        @Test
        @DisplayName("Reflexive: an instance equals itself")
        void reflexive() {
            BackupContent a = full();
            assertThat(a).isEqualTo(a);
            assertThat(a.equals(a)).isTrue();
        }

        @Test
        @DisplayName("Not equal to null")
        void notEqualToNull() {
            assertThat(full()).isNotEqualTo(null);
        }

        @Test
        @DisplayName("Not equal to an unrelated type")
        void notEqualToUnrelatedType() {
            assertThat(full()).isNotEqualTo("not a BackupContent");
            assertThat(full().equals(Integer.valueOf(1))).isFalse();
        }

        @Test
        @DisplayName("Two default (all-null/zero) instances are equal")
        void bothDefaultInstancesEqual() {
            BackupContent a = BackupContent.builder().build();
            BackupContent b = BackupContent.builder().build();
            assertThat(a).isEqualTo(b);
            assertThat(a.hashCode()).isEqualTo(b.hashCode());
        }

        @Test
        @DisplayName("Differs by inventoryContents: null vs value, and value vs different value")
        void differsByInventoryContents() {
            BackupContent withValue = full();
            BackupContent withoutValue = full();
            withoutValue.setInventoryContents(null);
            assertThat(withValue).isNotEqualTo(withoutValue);
            assertThat(withoutValue).isNotEqualTo(withValue);

            BackupContent other = full();
            other.setInventoryContents("different-inv");
            assertThat(withValue).isNotEqualTo(other);
        }

        @Test
        @DisplayName("Differs by armorContents: null vs value, and value vs different value")
        void differsByArmorContents() {
            BackupContent withValue = full();
            BackupContent withoutValue = full();
            withoutValue.setArmorContents(null);
            assertThat(withValue).isNotEqualTo(withoutValue);
            assertThat(withoutValue).isNotEqualTo(withValue);

            BackupContent other = full();
            other.setArmorContents("different-armor");
            assertThat(withValue).isNotEqualTo(other);
        }

        @Test
        @DisplayName("Differs by offhandItem: null vs value, and value vs different value")
        void differsByOffhandItem() {
            BackupContent withValue = full();
            BackupContent withoutValue = full();
            withoutValue.setOffhandItem(null);
            assertThat(withValue).isNotEqualTo(withoutValue);
            assertThat(withoutValue).isNotEqualTo(withValue);

            BackupContent other = full();
            other.setOffhandItem("different-offhand");
            assertThat(withValue).isNotEqualTo(other);
        }

        @Test
        @DisplayName("Differs by enderchestContents: null vs value, and value vs different value")
        void differsByEnderchestContents() {
            BackupContent withValue = full();
            BackupContent withoutValue = full();
            withoutValue.setEnderchestContents(null);
            assertThat(withValue).isNotEqualTo(withoutValue);
            assertThat(withoutValue).isNotEqualTo(withValue);

            BackupContent other = full();
            other.setEnderchestContents("different-enderchest");
            assertThat(withValue).isNotEqualTo(other);
        }

        @Test
        @DisplayName("Differs by expLevel")
        void differsByExpLevel() {
            BackupContent a = full();
            BackupContent b = full();
            b.setExpLevel(999);
            assertThat(a).isNotEqualTo(b);
        }

        @Test
        @DisplayName("Differs by expProgress")
        void differsByExpProgress() {
            BackupContent a = full();
            BackupContent b = full();
            b.setExpProgress(0.99f);
            assertThat(a).isNotEqualTo(b);
        }

        @Test
        @DisplayName("hashCode is consistent across repeated calls and changes when a field changes")
        void hashCodeConsistencyAndSensitivity() {
            BackupContent a = full();
            int h1 = a.hashCode();
            int h2 = a.hashCode();
            assertThat(h1).isEqualTo(h2);

            BackupContent b = full();
            b.setInventoryContents("different");
            assertThat(a.hashCode()).isNotEqualTo(b.hashCode());
        }

        @Test
        @DisplayName("hashCode of two default instances matches")
        void hashCodeOfDefaultsMatches() {
            BackupContent a = BackupContent.builder().build();
            BackupContent b = BackupContent.builder().build();
            assertThat(a.hashCode()).isEqualTo(b.hashCode());
        }
    }

    // ==================== saveToFile with null parent directory ====================

    @Nested
    @DisplayName("saveToFile edge cases")
    class SaveToFileEdgeCases {

        @Test
        @DisplayName("Should handle file with no parent directory")
        void noParentDir() throws IOException {
            BackupContent content = BackupContent.builder()
                    .inventoryContents("test")
                    .build();

            // Using a file directly in tempDir (parent exists)
            File file = tempDir.resolve("root_level.yml").toFile();
            String checksum = content.saveToFile(file);

            assertThat(file).exists();
            assertThat(checksum).hasSize(64);
        }

        @Test
        @DisplayName("Should save null fields as empty strings in YAML")
        void nullFields() throws IOException {
            BackupContent content = BackupContent.builder()
                    .inventoryContents(null)
                    .armorContents(null)
                    .offhandItem(null)
                    .enderchestContents(null)
                    .build();

            File file = tempDir.resolve("null_fields.yml").toFile();
            String checksum = content.saveToFile(file);

            assertThat(file).exists();
            assertThat(checksum).hasSize(64);

            // Round-trip: load and check defaults
            BackupContent loaded = BackupContent.loadFromFile(file);
            assertThat(loaded.getExpLevel()).isZero();
        }
    }

    // ==================== fromPlayer with null ItemInOffHand ====================

    @Nested
    @DisplayName("fromPlayer offhand handling")
    class FromPlayerOffhand {

        @Test
        @DisplayName("Should handle null offhand item")
        void nullOffhand() {
            Player player = UltiBackupTestHelper.createMockPlayer("P", UUID.randomUUID());
            // The mock already returns null for getItemInOffHand

            BackupContent content = BackupContent.fromPlayer(player, true, false, false);

            // offhand is serialized via serializeItem which handles null
            assertThat(content.getOffhandItem()).isNotNull();
        }
    }
}
