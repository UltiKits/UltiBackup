package com.ultikits.plugins.backup.service;

import com.ultikits.plugins.backup.BackupTestLog;
import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupContent;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.text.ConsoleText;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Scheduled;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.JdbcTransactionManager;
import com.ultikits.ultitools.interfaces.TransactionManager;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.beans.BeanOverrides;
import com.ultikits.ultitools.testkit.beans.ConfigureTestBeans;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLRecoverableException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.stream.Stream;

import static com.ultikits.plugins.backup.service.BackupService.RestoreResult.*;
import static org.assertj.core.api.Assertions.*;

@UltiToolsTest(value = UltiBackup.class, config = {
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.enabled", value = "false"),
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false"),
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.interval_seconds", value = "1")
})
class BackupServiceTest {
    private static final Instant CAPTURE_TIME = Instant.parse("2026-01-02T03:04:05Z");
    private static final String SECONDS_KEY = "auto_backup.interval_seconds";
    private static final String LEGACY_KEY = "auto_backup.interval";

    @Autowired private UltiBackup module;
    @Autowired private BackupService service;
    @Autowired private BackupConfig config;
    @Autowired private Messages messages;
    private final List<PlayerMock> online = new ArrayList<>();
    private ServerMock server;
    private DataOperator<BackupMetadata> rows;

    @ConfigureTestBeans
    static void clock(BeanOverrides beans) {
        beans.replace(UltiBackup.class, Clock.class, Clock.fixed(CAPTURE_TIME, ZoneOffset.UTC));
    }

    @BeforeEach
    void setUp(ServerMock server) {
        this.server = server;
        rows = module.getDataOperator(BackupMetadata.class);
    }

    @AfterEach
    void reset() {
        config.setAutoBackupEnabled(false);
        config.setAutoBackupInterval(30);
        config.setMaxBackupsPerPlayer(10);
        config.setBackupArmor(true);
        config.setBackupEnderchest(true);
        config.setBackupExp(true);
        online.forEach(PlayerMock::disconnect);
    }

    @Test
    void upgradesLegacyBackupTable() throws Exception {
        var owner = player("Owner", true);
        var legacy = create(owner, "MANUAL");
        var manager = (JdbcTransactionManager) module.getBeanRegistry().getBean(TransactionManager.class);
        manager.begin();
        try (var statement = manager.getConnection().createStatement()) {
            statement.executeUpdate("ALTER TABLE backup_metadata DROP COLUMN server_id");
        } finally {
            manager.commit();
        }

        service.init();
        assertThat(create(owner, "AUTO")).as("first backup after upgrade").isNotNull();
        assertThat(rows.getById(legacy.getId()).getServerId()).isNull();
        assertThat(service.getBackup(legacy.getId()).getServerId()).isEqualTo(legacy.getServerId());
        service.init();
        assertThat(service.getBackups(owner.getUniqueId())).hasSize(2);
    }

    @Test
    void sharedDatabaseAdoptsVerifiedLocalContentOnlyOnRead() {
        var owner = player("Owner", true);
        var saved = create(owner, "MANUAL");
        rows.delById(saved.getId());
        var legacy = row(owner, 1000);
        legacy.setFilePath(saved.getFilePath());
        legacy.setChecksum(saved.getChecksum());
        rows.insert(legacy);
        config.setMaxBackupsPerPlayer(1);
        create(owner, "AUTO");
        assertThat(rows.getById(legacy.getId()).getServerId()).isNull();
        assertThat(service.getBackup(legacy.getId())).isNotNull();
        assertThat(rows.getById(legacy.getId()).getServerId()).isEqualTo(saved.getServerId());
    }

    @Test
    void sharedDatabaseDoesNotAdoptAnUnrelatedFileAtTheSamePath() {
        var owner = player("Owner", true);
        var local = create(owner, "MANUAL");
        var remote = row(owner, 1000);
        remote.setFilePath(local.getFilePath());
        remote.setChecksum("different");
        rows.insert(remote);
        assertThat(service.getBackups(owner.getUniqueId())).extracting(BackupMetadata::getId)
            .containsExactly(local.getId());
        assertThat(service.forceRestore(owner, remote)).isEqualTo(NOT_FOUND);
        assertThat(rows.getById(remote.getId()).getServerId()).isNull();
        assertThat(service.deleteBackup(remote)).isFalse();
        assertThat(local.getBackupFile()).isFile();
    }

    @Test
    void sharedDatabaseRetentionLeavesRemoteLegacyRowsAlone() {
        var owner = player("Owner", true);
        var remote = row(owner, 1000);
        rows.insert(remote);
        config.setMaxBackupsPerPlayer(1);
        var local = create(owner, "AUTO");
        assertThat(rows.getById(remote.getId())).as("remote legacy row after pruning").isNotNull();
        assertThat(service.getBackups(owner.getUniqueId())).extracting(BackupMetadata::getId)
            .containsExactly(local.getId());
        assertThat(service.getBackup(remote.getId())).isNull();
        assertThat(service.deleteBackup(remote)).isFalse();
    }

    @Test
    void sharedDatabaseRejectsAnotherServerEvenWithIdenticalFiles() throws Exception {
        var owner = player("Owner", true);
        var saved = create(owner, "MANUAL");
        service.init();
        assertThat(service.getBackup(saved.getId())).isNotNull();
        // Simulate a different installation with a copy of the same content.
        Files.deleteIfExists(service.getBackupsDirectory().toPath().resolveSibling("backup-server-id"));
        service.init();
        assertThat(service.getBackups(owner.getUniqueId())).isEmpty();
        assertThat(service.getBackup(saved.getId())).isNull();
        assertThat(service.restoreBackup(owner, saved)).isEqualTo(NOT_FOUND);
        assertThat(service.forceRestore(owner, saved)).isEqualTo(NOT_FOUND);
        assertThat(service.deleteBackup(saved.getId())).isFalse();
        assertThat(service.deleteBackup(saved)).isFalse();
        config.setMaxBackupsPerPlayer(1);
        assertThat(create(owner, "AUTO")).isNotNull();
        assertThat(rows.getById(saved.getId())).isNotNull();
        assertThat(saved.getBackupFile()).isFile();
    }

    @Test
    void queriesByUuidAndOrdersNewestFirstEvenWhenStoredOutOfOrder() throws Exception {
        var owner = player("Owner", true);
        var sameNameRow = row(owner, 4000);
        sameNameRow.setPlayerUuid(UUID.randomUUID().toString());
        rows.insert(sameNameRow);
        for (long millis : new long[]{1000, 3000, 2000}) {
            var local = row(owner, millis);
            local.setServerId(localServerId());
            rows.insert(local);
        }
        assertThat(service.getBackups(owner.getUniqueId())).extracting(BackupMetadata::getBackupTime)
            .containsExactly(3000L, 2000L, 1000L);
        assertThat(service.getBackups(UUID.randomUUID())).isEmpty();
    }

    @Test
    void currentInjectedConfigAndExistingBackupDirectoryAreExposed() {
        assertThat(service.getConfig()).isSameAs(config);
        assertThat(service.getBackupsDirectory()).isDirectory().hasName("backups");
    }

    @Test
    void absentMetadataOrPathIsRejected() throws Exception {
        var player = player("Owner", true);
        var withoutPath = BackupMetadata.builder().serverId(localServerId()).build();
        assertThat(service.restoreBackup(player, null)).isEqualTo(NOT_FOUND);
        assertThat(service.restoreBackup(player, withoutPath)).isEqualTo(FILE_UNAVAILABLE);
        assertThat(service.forceRestore(player, null)).isEqualTo(NOT_FOUND);
        assertThat(service.forceRestore(player, withoutPath)).isEqualTo(FILE_UNAVAILABLE);
        for (BackupMetadata row : Arrays.asList(null, withoutPath)) {
            assertThat(service.verifyChecksum(row)).isFalse();
            assertThat(service.loadBackupContent(row)).isNull();
            assertThat(service.deleteBackup(row)).isFalse();
        }
        assertThat(service.deleteBackup(UUID.randomUUID().toString())).isFalse();
    }

    @Test
    void missingFileAndUnavailablePathCannotBeRestored() throws Exception {
        var owner = player("Owner", true);
        var missing = row(owner, 123L);
        missing.setChecksum("missing");
        assertThat(missing.getBackupFile()).doesNotExist();
        assertThat(service.verifyChecksum(missing)).isFalse();
        assertThat(service.loadBackupContent(missing)).isNull();
        missing.setServerId(localServerId());
        assertThat(service.checkFile(missing)).isEqualTo(BackupService.FileCheck.UNAVAILABLE);
        assertThat(service.restoreBackup(owner, missing)).isEqualTo(FILE_UNAVAILABLE);
        assertThat(service.forceRestore(owner, missing)).isEqualTo(FILE_UNAVAILABLE);

        var inaccessible = new BackupMetadata() {
            @Override
            public java.io.File getBackupFile() {
                return null;
            }
        };
        inaccessible.setFilePath("backups/unavailable.yml");
        assertThat(service.verifyChecksum(inaccessible)).isFalse();
        assertThat(service.loadBackupContent(inaccessible)).isNull();
    }

    @Test
    void restoreAppliesTheCheckedSnapshot() throws Exception {
        var owner = player("Owner", true);
        var saved = create(owner, "MANUAL");
        var path = saved.getBackupFile().toPath();
        owner.getInventory().clear();
        try (var checks = Mockito.mockStatic(BackupContent.class, Mockito.CALLS_REAL_METHODS)) {
            checks.when(() -> BackupContent.calculateChecksum(Mockito.anyString())).thenAnswer(call -> {
                var checksum = call.callRealMethod();
                Files.writeString(path, "inventory: ''\ncomplete: true\n");
                return checksum;
            });
            assertThat(service.restoreBackup(owner, saved)).isEqualTo(SUCCESS);
        }
        assertThat(service.verifyChecksum(saved)).isFalse();
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
    }

    @Test
    void validFileLoadsAndRestoresAndTamperingOnlyAllowsForceRestore() throws Exception {
        var owner = player("Owner", true);
        owner.setLevel(20);
        var armor = new ItemStack(Material.DIAMOND_HELMET);
        owner.getInventory().setHelmet(armor);
        BackupMetadata saved = create(owner, "MANUAL");
        var read = service.getBackup(saved.getId());
        assertThat(read.getFilePath()).isEqualTo(saved.getFilePath());
        assertThat(read.getChecksum()).hasSize(64).isEqualTo(saved.getChecksum());
        assertThat(read.getBackupTime()).isEqualTo(CAPTURE_TIME.toEpochMilli());
        assertThat(read.getPlayerUuid()).isEqualTo(owner.getUniqueId().toString());
        assertThat(read.getPlayerName()).isEqualTo(owner.getName());
        assertThat(read.getFilePath()).startsWith("backups/");
        assertThat(read.getBackupReason()).isEqualTo("MANUAL");
        assertThat(service.verifyChecksum(read)).isTrue();
        var content = service.loadBackupContent(read);
        assertThat(content.getExpLevel()).isEqualTo(20);
        assertThat(content.getArmorItems()[3]).isEqualTo(armor);
        owner.getInventory().clear();
        assertThat(service.restoreBackup(owner, read)).isEqualTo(SUCCESS);
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));

        owner.getInventory().clear();
        Files.writeString(read.getBackupFile().toPath(), "# changed\n", StandardOpenOption.APPEND);
        assertThat(service.verifyChecksum(read)).isFalse();
        assertThat(service.restoreBackup(owner, read)).isEqualTo(CHECKSUM_FAILED);
        assertThat(owner.getInventory().isEmpty()).isTrue();
        assertThat(service.forceRestore(owner, read)).isEqualTo(SUCCESS);
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
    }

    @Test
    void activeConfigurationControlsWhatTheSnapshotContains() {
        config.setBackupArmor(false);
        config.setBackupEnderchest(false);
        config.setBackupExp(false);
        var owner = player("Owner", true);
        owner.getInventory().setHelmet(new ItemStack(Material.DIAMOND_HELMET));
        owner.getInventory().setItemInOffHand(new ItemStack(Material.TORCH));
        owner.getEnderChest().setItem(0, new ItemStack(Material.GOLD_INGOT));
        owner.setLevel(15);
        owner.setExp(0.5f);

        BackupMetadata saved = create(owner, "AUTO");
        assertThat(saved.getBackupReason()).isEqualTo("AUTO");
        BackupContent content = service.loadBackupContent(saved);
        assertThat(content.getArmorContents()).isNullOrEmpty();
        assertThat(content.getOffhandItem()).isNullOrEmpty();
        assertThat(content.getEnderchestContents()).isNullOrEmpty();
        assertThat(content.isExperienceCaptured()).isFalse();
        assertThat(content.getInventoryItems()).containsExactly(new ItemStack(Material.DIAMOND, 3));
    }

    @Test
    void deleteByIdKeepsAnOlderBackupUntilExplicitlyDeleted() {
        var owner = player("Owner", true);
        var first = create(owner, "MANUAL");
        var second = create(owner, "MANUAL");
        assertThat(service.getBackups(owner.getUniqueId())).hasSize(2).allMatch(service::verifyChecksum);
        assertThat(service.deleteBackup(second.getId())).isTrue();
        assertThat(service.getBackup(second.getId())).isNull();
        assertThat(second.getBackupFile()).doesNotExist();
        assertThat(service.verifyChecksum(first)).isTrue();
    }

    @Test
    void rowDeletionMustSucceedBeforeItsFileIsRemoved() throws Exception {
        var saved = create(player("Owner", true), "MANUAL");
        try (var fault = new StorageFault(service, (actual, method, args) -> {
            if (method.getName().equals("delById")) {
                assertThat(saved.getBackupFile()).isFile();
                throw new IllegalStateException("Simulated delete failure");
            }
            return StorageFault.run(actual, method, args);
        })) {
            assertThatThrownBy(() -> service.deleteBackup(saved)).isInstanceOf(IllegalStateException.class);
        }
        assertThat(service.getBackup(saved.getId())).isNotNull();
        assertThat(service.verifyChecksum(saved)).isTrue();
        assertThat(service.deleteBackup(saved)).isTrue();
        assertThat(service.getBackup(saved.getId())).isNull();
        assertThat(saved.getBackupFile()).doesNotExist();
    }

    static Stream<SQLException> lostConnections() {
        return Stream.of(
            new SQLRecoverableException("Read timed out"),
            new SQLNonTransientConnectionException("Connection closed"),
            new SQLException("Communications link failure", "08S01"));
    }

    @ParameterizedTest
    @MethodSource("lostConnections")
    void insertThatLandsAfterItsConnectionIsLostKeepsARestorableBackup(SQLException lost) throws Exception {
        var owner = player("Owner", true);
        var attempted = new ArrayList<BackupMetadata>();
        try (var log = new BackupTestLog(); var fault = failingInsert(attempted, lost)) {
            assertThat(create(owner, "DEATH")).isNull();
            assertThat(log.messages(Level.SEVERE)).containsExactly(ConsoleText.render(messages,
                "backup.log.insert_unconfirmed", Arg.string("player", owner.getName()),
                Arg.string("file", attempted.getFirst().getFilePath())));
        }
        assertThat(attempted.getFirst().getBackupFile()).isFile();

        // The database finishes the blocked statement after the client has given up.
        rows.insert(attempted.getFirst());
        owner.getInventory().clear();
        var listed = service.getBackups(owner.getUniqueId());
        assertThat(listed).hasSize(1);
        assertThat(service.restoreBackup(owner, listed.getFirst())).isEqualTo(SUCCESS);
        assertThat(owner.getInventory().getItem(0)).isEqualTo(new ItemStack(Material.DIAMOND, 3));
    }

    @Test
    void insertRefusedByTheDatabaseLeavesNoFile() throws Exception {
        var attempted = new ArrayList<BackupMetadata>();
        try (var fault = failingInsert(attempted, new SQLException("Column cannot be null", "23000"))) {
            assertThat(create(player("Owner", true), "MANUAL")).isNull();
        }
        assertThat(attempted).hasSize(1);
        assertThat(attempted.getFirst().getBackupFile()).doesNotExist();
    }

    private StorageFault failingInsert(List<BackupMetadata> attempted, SQLException cause) throws Exception {
        return new StorageFault(service, (actual, method, args) -> {
            if (method.getName().equals("insert")) {
                attempted.add((BackupMetadata) args[0]);
                throw new IllegalStateException("Simulated insert failure", new RuntimeException(cause));
            }
            return StorageFault.run(actual, method, args);
        });
    }

    @Test
    void missingRowDoesNotGrantDeletionOfItsFile() throws Exception {
        var saved = create(player("Owner", true), "MANUAL");
        rows.delById(saved.getId());
        assertThat(service.deleteBackup(saved)).isFalse();
        assertThat(service.verifyChecksum(saved)).isTrue();
    }

    @Test
    void saveAllWithoutEligiblePlayersReturnsZero() {
        assertThat(service.saveAllOnlinePlayers()).isZero();
        var denied = player("Denied", false);
        assertThat(service.saveAllOnlinePlayers()).isZero();
        assertThat(service.getBackups(denied.getUniqueId())).isEmpty();
    }

    @Test
    void saveAllCountsOnlySuccessfulWrites() throws Exception {
        var saved = player("First", true);
        var failed = player("Second", true);
        try (var fault = new StorageFault(service, (actual, method, args) -> {
            if (method.getName().equals("insert") && args[0] instanceof BackupMetadata row
                && row.getPlayerUuid().equals(failed.getUniqueId().toString())) {
                throw new IllegalStateException("Simulated insert failure");
            }
            return StorageFault.run(actual, method, args);
        })) {
            assertThat(service.saveAllOnlinePlayers()).isEqualTo(1);
        }
        assertThat(service.getBackups(saved.getUniqueId())).singleElement().satisfies(row -> {
            assertThat(row.getBackupReason()).isEqualTo("ADMIN");
            assertThat(service.verifyChecksum(row)).isTrue();
        });
        assertThat(service.getBackups(failed.getUniqueId())).isEmpty();
    }

    @Test
    void automaticBackupsWriteAfterScheduledCaptureAndIgnoreLegacyInterval() throws Exception {
        var first = player("First", true);
        var second = player("Second", true);
        var denied = player("Denied", false);
        var schedule = scheduledMethod().getAnnotation(Scheduled.class);
        var time = new TestTime(server);
        config.setAutoBackupInterval(60);
        try (var log = new BackupTestLog()) {
            service.autoBackupAll();
            time.advanceTicksFor(20, schedule);
            assertThat(service.getBackups(first.getUniqueId())).isEmpty();
            assertThat(service.getBackups(second.getUniqueId())).isEmpty();
            assertThat(log.messages(Level.INFO)).isEmpty();

            config.setAutoBackupEnabled(true);
            time.advanceTicksFor(19, schedule);
            assertThat(service.getBackups(first.getUniqueId())).isEmpty();
            time.advanceTicksFor(1, schedule);
            StorageFault.awaitWrites(service);
            time.advanceTicks(1);
            for (var allowed : List.of(first, second)) {
                assertThat(service.getBackups(allowed.getUniqueId())).singleElement().satisfies(row -> {
                    assertThat(row.getBackupReason()).isEqualTo("AUTO");
                    assertThat(service.verifyChecksum(row)).isTrue();
                });
            }
            assertThat(service.getBackups(denied.getUniqueId())).isEmpty();
            assertThat(log.messages(Level.INFO)).containsOnlyOnce(ConsoleText.render(messages,
                "backup.log.auto_completed", Arg.number("count", 2)));
        }
    }

    @Test
    void overlappingAutoRoundSkipsOnlyScheduledSnapshots() throws Exception {
        var owner = player("Owner", true);
        var other = player("Other", true);
        config.setAutoBackupEnabled(true);
        var reasons = new ArrayList<String>();
        var secondInsert = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var log = new BackupTestLog(); var fault = new StorageFault(service, (actual, method, args) -> {
            if (method.getName().equals("insert")) {
                reasons.add(((BackupMetadata) args[0]).getBackupReason());
                if (reasons.size() == 2) {
                    secondInsert.countDown();
                    release.await(10, TimeUnit.SECONDS);
                }
            }
            return StorageFault.run(actual, method, args);
        })) {
            service.autoBackupAll();
            try {
                assertThat(secondInsert.await(5, TimeUnit.SECONDS)).isTrue();
                service.createBackupAsync(owner, "DEATH");
                service.autoBackupAll();
                owner.setLevel(owner.getLevel() + 1);
                service.createBackupAsync(owner, "QUIT");
                service.createBackupAsync(owner, "MANUAL", ignored -> {});
                service.saveAllOnlinePlayersAsync(ignored -> {});
            } finally {
                release.countDown();
            }
            StorageFault.awaitWrites(service);
            owner.setLevel(owner.getLevel() + 1);
            other.setLevel(other.getLevel() + 1);
            service.autoBackupAll();
            StorageFault.awaitWrites(service);
            assertThat(reasons).containsExactly("AUTO", "AUTO", "DEATH", "QUIT", "MANUAL",
                "ADMIN", "ADMIN", "AUTO", "AUTO");
            assertThat(log.messages(Level.WARNING)).containsExactly(
                ConsoleText.render(messages, "backup.log.auto_skipped", Arg.number("count", 1)));
        }
    }

    @Test
    void autoBackupWithZeroSuccessfulWritesDoesNotLogCompletion() throws Exception {
        config.setAutoBackupEnabled(true);
        player("Denied", false);
        try (var log = new BackupTestLog()) {
            service.autoBackupAll();
            StorageFault.awaitWrites(service);
            new TestTime(server).advanceTicks(1);
            assertThat(log.messages(Level.INFO)).isEmpty();
        }
    }

    @Test
    void bindsOnlyOneSyncMethodToSecondsAndHasNoMinuteCounter() {
        var scheduled = scheduledMethod();
        var binding = scheduled.getAnnotation(Scheduled.class);
        assertThat(scheduled.getName()).isEqualTo("autoBackupIfEnabled");
        assertThat(scheduled.getReturnType()).isEqualTo(void.class);
        assertThat(scheduled.getParameterCount()).isZero();
        assertThat(binding.config()).isEqualTo(BackupConfig.class);
        assertThat(binding.periodKey()).isEqualTo(SECONDS_KEY);
        assertThat(binding.delayKey()).isEqualTo(SECONDS_KEY);
        assertThat(binding.async()).isFalse();
        assertThat(binding.period()).isEqualTo(-1L);
        assertThat(binding.delay()).isZero();
        assertThat(BackupService.class.getDeclaredMethods()).extracting(Method::getName).doesNotContain("autoBackupTick");
        assertThat(BackupService.class.getDeclaredFields()).extracting(Field::getName)
            .noneMatch(name -> name.toLowerCase(Locale.ROOT).contains("minute"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void reloadWarnsOnceOnlyForNonDefaultMinutesAndLeavesTheValuesAlone(String locale) throws Exception {
        var framework = (JavaPlugin) Bukkit.getPluginManager().getPlugin("UltiTools");
        var previousLocale = framework.getConfig().get("fallback-language");
        framework.getConfig().set("fallback-language", locale);
        var file = Path.of(module.getResourceFolderPath(), "config/backup.yml").toFile();
        var yaml = YamlConfiguration.loadConfiguration(file);
        try (var log = new BackupTestLog()) {
            yaml.set(LEGACY_KEY, 30);
            yaml.save(file);
            assertThat(server.dispatchCommand(server.getConsoleSender(), "ul reload UltiBackup")).isTrue();
            assertThat(log.messages(Level.WARNING)).noneMatch(line -> line.contains(LEGACY_KEY));

            yaml.set(LEGACY_KEY, 60);
            yaml.save(file);
            assertThat(server.dispatchCommand(server.getConsoleSender(), "ul reload UltiBackup")).isTrue();
            var warnings = log.messages(Level.WARNING).stream().filter(line -> line.contains(LEGACY_KEY)).toList();
            assertThat(warnings).containsExactly(ConsoleText.render(messages, "backup.log.legacy_interval_ignored",
                Arg.number("value", 60)));
            assertThat(warnings.getFirst()).contains(LEGACY_KEY, SECONDS_KEY, "60");
            var after = YamlConfiguration.loadConfiguration(file);
            assertThat(after.getInt(LEGACY_KEY)).isEqualTo(60);
            assertThat(after.getInt(SECONDS_KEY)).isEqualTo(1);
        } finally {
            framework.getConfig().set("fallback-language", previousLocale);
            yaml.set(LEGACY_KEY, 30);
            yaml.save(file);
        }
    }

    @Test
    void resultNamesRemainStable() {
        assertThat(BackupService.RestoreResult.values()).containsExactlyInAnyOrder(SUCCESS, NOT_FOUND,
            FILE_UNAVAILABLE, CHECKSUM_FAILED, LOAD_FAILED, RESTORE_FAILED);
        for (var result : BackupService.RestoreResult.values()) {
            assertThat(BackupService.RestoreResult.valueOf(result.name())).isSameAs(result);
        }
    }

    private Method scheduledMethod() {
        var annotated = Arrays.stream(BackupService.class.getDeclaredMethods())
            .filter(method -> method.isAnnotationPresent(Scheduled.class)).toList();
        assertThat(annotated).hasSize(1);
        return annotated.getFirst();
    }

    private PlayerMock player(String name, boolean allowed) {
        var player = server.addPlayer(name);
        player.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.auto", allowed);
        online.add(player);
        return player;
    }

    private String localServerId() throws Exception {
        return Files.readString(service.getBackupsDirectory().toPath().resolveSibling("backup-server-id"));
    }

    private BackupMetadata row(PlayerMock owner, long timestamp) {
        return BackupMetadata.builder().playerUuid(owner.getUniqueId().toString()).playerName(owner.getName())
            .backupTime(timestamp).backupReason("MANUAL").filePath("backups/" + UUID.randomUUID() + ".yml").build();
    }

    private BackupMetadata create(PlayerMock owner, String reason) {
        owner.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        return service.createBackup(owner, reason);
    }
}
