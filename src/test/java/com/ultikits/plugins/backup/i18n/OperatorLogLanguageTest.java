package com.ultikits.plugins.backup.i18n;

import com.ultikits.plugins.backup.BackupTestLog;
import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupContent;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.service.StorageFault;
import com.ultikits.plugins.backup.text.ConsoleText;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Scheduled;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;

import static com.ultikits.ultitools.text.Arg.string;
import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config = {
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false"),
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.interval_seconds", value = "1"),
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "max_backups_per_player", value = "1")
})
class OperatorLogLanguageTest {
    @Autowired private UltiBackup module;
    @Autowired private BackupService service;
    @Autowired private Messages messages;
    private BackupTestLog log;
    private FileConfiguration frameworkConfig;
    private Object oldFallback;
    private PlayerMock player;

    @BeforeEach
    void setUp(ServerMock server) {
        frameworkConfig = ((JavaPlugin) Bukkit.getPluginManager().getPlugin("UltiTools")).getConfig();
        oldFallback = frameworkConfig.get("fallback-language");
        frameworkConfig.set("fallback-language", "zh");
        log = new BackupTestLog();
        player = server.addPlayer("TestPlayer");
        player.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
    }

    @AfterEach
    void tearDown() {
        log.close();
        frameworkConfig.set("fallback-language", oldFallback);
    }

    @Test
    void enableLine() {
        assertThat(module.registerSelf()).isTrue();
        assertLogged(Level.INFO, "backup.log.enabled");
    }

    @Test
    void backupCreated() {
        BackupMetadata saved = service.createBackup(player, "MANUAL");
        assertThat(saved).isNotNull();
        assertThat(service.verifyChecksum(saved)).isTrue();
        assertLogged(Level.INFO, "backup.log.created", playerArg(), string("file", saved.getFilePath()));
    }

    @Test
    void backupCreationFailed() throws Exception {
        Path directory = service.getBackupsDirectory().toPath();
        Path parked = directory.resolveSibling("backups-" + UUID.randomUUID());
        Files.move(directory, parked);
        try {
            Files.createFile(directory);
            try {
                assertThat(service.createBackup(player, "MANUAL")).isNull();
                assertLogged(Level.SEVERE, "backup.log.create_failed", playerArg());
                assertThat(log.records(Level.SEVERE).getLast().getThrown()).isInstanceOf(IOException.class);
            } finally {
                Files.delete(directory);
            }
        } finally {
            Files.move(parked, directory);
        }
    }

    @Test
    void fileDeleteFailed() throws Exception {
        BackupMetadata saved = row("stuck");
        var directory = Files.createDirectory(saved.getBackupFile().toPath());
        Files.createFile(directory.resolve("child"));
        module.getDataOperator(BackupMetadata.class).insert(saved);

        assertThat(service.deleteBackup(saved)).isTrue();
        assertThat(service.getBackup(saved.getId())).isNull();
        assertThat(directory).isDirectory();
        assertLogged(Level.WARNING, "backup.log.file_delete_failed", idArg(saved), string("file", directory.toString()));
    }

    @Test
    void insertFailed() throws Exception {
        var written = new AtomicReference<BackupMetadata>();
        var failure = new IllegalStateException("database down");
        try (var ignored = insertFailure(written, failure, false, false)) {
            assertThat(service.createBackup(player, "MANUAL")).isNull();
        }
        assertThat(written.get().getBackupFile()).doesNotExist();
        assertLogged(Level.SEVERE, "backup.log.create_failed", playerArg());
        assertThat(log.records(Level.SEVERE).getLast().getThrown()).isSameAs(failure);
    }

    @Test
    void insertErrorButStored() throws Exception {
        var written = new AtomicReference<BackupMetadata>();
        var failure = new IllegalStateException("connection lost after commit");
        BackupMetadata saved;
        try (var ignored = insertFailure(written, failure, true, false)) {
            saved = service.createBackup(player, "MANUAL");
        }
        assertThat(saved).isSameAs(written.get());
        assertThat(service.getBackup(saved.getId())).isNotNull();
        assertThat(service.verifyChecksum(saved)).isTrue();
        assertLogged(Level.WARNING, "backup.log.insert_error_but_stored", playerArg(), string("file", saved.getFilePath()));
        assertThat(log.records(Level.WARNING).getLast().getThrown()).isSameAs(failure);
    }

    @Test
    void insertErrorUnconfirmed() throws Exception {
        var written = new AtomicReference<BackupMetadata>();
        var failure = new IllegalStateException("database down");
        try (var ignored = insertFailure(written, failure, false, true)) {
            assertThat(service.createBackup(player, "MANUAL")).isNull();
        }
        BackupMetadata unconfirmed = written.get();
        assertThat(service.verifyChecksum(unconfirmed)).isTrue();
        assertLogged(Level.SEVERE, "backup.log.insert_unconfirmed", playerArg(), string("file", unconfirmed.getFilePath()));
        assertThat(log.records(Level.SEVERE).getLast().getThrown()).isSameAs(failure);
    }

    @Test
    void pruneFailed() throws Exception {
        var old = service.createBackup(player, "MANUAL");
        var failure = new IllegalStateException("database down");
        BackupMetadata saved;
        try (var ignored = new StorageFault(service, (actual, method, arguments) -> {
            if (method.getName().equals("delById")) {
                assertThat(arguments[0]).isEqualTo(old.getId());
                assertThat(old.getBackupFile()).isFile();
                throw failure;
            }
            return StorageFault.run(actual, method, arguments);
        })) {
            saved = service.createBackup(player, "MANUAL");
        }
        assertThat(service.verifyChecksum(saved)).isTrue();
        assertThat(service.verifyChecksum(old)).isTrue();
        assertThat(service.getBackups(player.getUniqueId())).hasSize(2);
        assertLogged(Level.WARNING, "backup.log.cleanup_failed", playerArg());
        assertThat(log.records(Level.WARNING).getLast().getThrown()).isSameAs(failure);
    }

    @Test
    void checksumUnreadable() throws Exception {
        BackupMetadata row = row("checksum-directory");
        row.setChecksum("abc");
        Files.createDirectory(row.getBackupFile().toPath());

        assertThat(service.verifyChecksum(row)).isFalse();
        assertLogged(Level.WARNING, "backup.log.verify_failed", idArg(row));
        assertThat(log.records(Level.WARNING).getLast().getThrown()).isInstanceOf(IOException.class);
    }

    @Test
    void contentUnloadable() throws Exception {
        BackupMetadata row = row("unloadable-content");
        Files.writeString(row.getBackupFile().toPath(), "inventory: [\n");

        assertThat(service.loadBackupContent(row)).isNull();
        assertLogged(Level.WARNING, "backup.log.load_failed", idArg(row));
        assertThat(log.records(Level.WARNING).getLast().getThrown()).isInstanceOf(IOException.class);
    }

    @Test
    void backupRestored() throws Exception {
        BackupMetadata row = row("restored");
        BackupContent.builder().expLevel(1).build().saveToFile(row.getBackupFile());
        assertThat(service.forceRestore(player, row)).isEqualTo(BackupService.RestoreResult.SUCCESS);
        assertThat(player.getLevel()).isEqualTo(1);
        assertLogged(Level.INFO, "backup.log.restored", idArg(row), playerArg());
    }

    @Test
    void backupRestoreFailed(ServerMock server) throws Exception {
        BackupMetadata row = row("restore-failed");
        BackupContent.builder().expLevel(1).build().saveToFile(row.getBackupFile());
        var failure = new IllegalStateException("inventory unavailable");
        PlayerMock faultingPlayer = new PlayerMock(server, "TestPlayer") {
            @Override
            public PlayerInventory getInventory() {
                throw failure;
            }
        };

        assertThat(service.forceRestore(faultingPlayer, row)).isEqualTo(BackupService.RestoreResult.RESTORE_FAILED);
        assertLogged(Level.SEVERE, "backup.log.restore_failed", idArg(row), playerArg());
        assertThat(log.records(Level.SEVERE).getLast().getThrown()).isSameAs(failure);
    }

    @Test
    void autoBackupCompleted(ServerMock server) throws Exception {
        player.addAttachment(Bukkit.getPluginManager().getPlugin("UltiTools"), "ultibackup.auto", true);
        Scheduled schedule = BackupService.class.getMethod("autoBackupIfEnabled").getAnnotation(Scheduled.class);
        new TestTime(server).advanceTicksFor(20, schedule);
        StorageFault.awaitWrites(service);
        new TestTime(server).advanceTicks(1);
        assertThat(service.getBackups(player.getUniqueId())).hasSize(1).allMatch(service::verifyChecksum);
        assertLogged(Level.INFO, "backup.log.auto_completed_one", Arg.number("count", 1));
    }

    @Test
    void control() {
        assertThat(ConsoleText.render(messages, "backup.log.enabled")).isEqualTo("UltiBackup 已启用！");
        module.getLogger().info("probe");
        assertThat(log.messages(Level.INFO)).containsExactly("probe");
    }

    private StorageFault insertFailure(AtomicReference<BackupMetadata> written, RuntimeException failure,
            boolean commit, boolean failLookup) throws ReflectiveOperationException {
        return new StorageFault(service, (actual, method, arguments) -> {
            if (method.getName().equals("insert")) {
                BackupMetadata row = (BackupMetadata) arguments[0];
                assertThat(row.getBackupFile()).isFile();
                written.set(row);
                if (commit) {
                    StorageFault.run(actual, method, arguments);
                }
                throw failure;
            }
            if (failLookup && written.get() != null && method.getName().equals("query")) {
                throw new IllegalStateException("database still down");
            }
            return StorageFault.run(actual, method, arguments);
        });
    }

    private BackupMetadata row(String name) throws IOException {
        BackupMetadata metadata = BackupMetadata.builder().playerUuid(player.getUniqueId().toString())
            .serverId(Files.readString(service.getBackupsDirectory().toPath().resolveSibling("backup-server-id")))
            .playerName(player.getName()).filePath("backups/" + name + "-" + UUID.randomUUID() + ".yml").build();
        metadata.setId(name);
        return metadata;
    }

    private Arg idArg(BackupMetadata row) {
        return string("id", row.getId());
    }

    private Arg playerArg() {
        return string("player", player.getName());
    }

    private void assertLogged(Level level, String path, Arg... arguments) {
        assertThat(log.messages(level)).contains(ConsoleText.render(messages, path, arguments));
    }
}
