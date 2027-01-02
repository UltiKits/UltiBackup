package com.ultikits.plugins.backup.service;

import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupContent;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.text.ConsoleText;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Scheduled;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.entities.WhereCondition;
import com.ultikits.ultitools.interfaces.DataOperator;
import com.ultikits.ultitools.interfaces.JdbcTransactionManager;
import com.ultikits.ultitools.interfaces.TransactionManager;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permissible;
import org.bukkit.plugin.Plugin;

import com.ultikits.ultitools.annotations.PreDestroy;
import com.ultikits.ultitools.annotations.PostConstruct;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLRecoverableException;
import java.sql.Statement;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

/**
 * Service for inventory backup operations.
 * Implements cold/hot data separation:
 * - Hot data (metadata) stored via DataOperator
 * - Cold data (backup content) stored in YAML files
 *
 * @author wisdomme
 * @version 2.0.0
 */
@Service
public class BackupService {

    @Autowired
    private UltiToolsPlugin plugin;

    @Autowired
    private BackupConfig config;

    @Autowired
    private Messages messages;

    @Autowired
    private Scheduler scheduler;

    @Autowired
    private Clock clock;

    private DataOperator<BackupMetadata> dataOperator;
    private File dataDirectory;
    private File backupsDirectory;
    private String serverId;
    // One FIFO writer keeps same-tick snapshots in capture order, including across different triggers.
    private final ExecutorService writer = Executors.newSingleThreadExecutor(
        Thread.ofPlatform().daemon().name("UltiBackup-writer").factory());
    // The server starts a round only at zero. Only the writer updates a running round.
    private volatile int pendingAutoWrites;
    private final Object[] backupLocks = IntStream.range(0, 32).mapToObj(index -> new Object()).toArray();

    /** The legacy minutes key's default; any other value draws the load-time warning. */
    private static final int LEGACY_INTERVAL_DEFAULT = 30;

    /**
     * Initialize the service, and warn when the legacy minutes key {@code auto_backup.interval} holds a value
     * other than its default: that key no longer drives automatic backups. The check runs now and again after
     * every successful {@code /ul reload} (a config change listener), so an operator who edits the old key and
     * reloads is told at once rather than at the next restart.
     */
    @PostConstruct
    public void init() {
        this.dataOperator = plugin.getDataOperator(BackupMetadata.class);
        if (plugin.getBeanRegistry().getBean(TransactionManager.class) instanceof JdbcTransactionManager jdbc) {
            migrateOwnership(jdbc);
        }
        Plugin bukkitPlugin = Bukkit.getPluginManager().getPlugin("UltiTools");

        // Ensure backups directory exists
        this.dataDirectory = bukkitPlugin.getDataFolder();
        this.backupsDirectory = new File(dataDirectory, "backups");
        if (!backupsDirectory.exists()) {
            backupsDirectory.mkdirs();
        }
        serverId = loadServerId(dataDirectory.toPath().resolve("backup-server-id"));
        warnIfLegacyIntervalSet();
        // Notified only after a reload that loaded and validated; never at init, which has already run.
        config.addChangeListener(reloaded -> warnIfLegacyIntervalSet());
    }

    // The framework normally adds this column when it opens the table; this only covers a table still without it.
    private static void migrateOwnership(JdbcTransactionManager jdbc) {
        jdbc.begin();
        try {
            try (Statement statement = jdbc.getConnection().createStatement()) {
                if (!hasServerId(statement)) {
                    try {
                        statement.executeUpdate("ALTER TABLE backup_metadata ADD COLUMN server_id VARCHAR(36)");
                    } catch (SQLException failure) {
                        // Another server may have added the column since the schema check.
                        if (!hasServerId(statement)) {
                            throw failure;
                        }
                    }
                }
            }
            jdbc.commit();
        } catch (SQLException | RuntimeException failure) {
            jdbc.rollback();
            throw new IllegalStateException("Cannot migrate backup ownership", failure);
        }
    }

    private static boolean hasServerId(Statement statement) throws SQLException {
        try (var rows = statement.executeQuery("SELECT * FROM backup_metadata WHERE 1 = 0")) {
            var columns = rows.getMetaData();
            for (int i = 1; i <= columns.getColumnCount(); i++) {
                if ("server_id".equalsIgnoreCase(columns.getColumnName(i))) {
                    return true;
                }
            }
            return false;
        }
    }

    private static String loadServerId(Path path) {
        try {
            if (Files.notExists(path)) {
                Files.writeString(path, UUID.randomUUID().toString(), StandardOpenOption.CREATE_NEW);
            }
            return UUID.fromString(Files.readString(path).trim()).toString();
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException("Cannot initialize backup server ID at " + path, e);
        }
    }

    /**
     * Logs one WARNING, in the server's language, when {@code auto_backup.interval} (minutes) holds a value
     * other than its default 30, naming {@code auto_backup.interval_seconds}, the key automatic backups now
     * follow. Read-only: the file is never written and the legacy value is never converted into the new key,
     * because operator-written configuration is never rewritten automatically and reading a minutes value as
     * seconds is exactly the backup storm the new key exists to avoid. Runs once at load and once after each
     * successful {@code /ul reload}.
     */
    private void warnIfLegacyIntervalSet() {
        int legacy = config.getAutoBackupInterval();
        if (legacy != LEGACY_INTERVAL_DEFAULT) {
            plugin.getLogger().warn(ConsoleText.render(messages, "backup.log.legacy_interval_ignored",
                Arg.number("value", legacy)));
        }
    }
    
    /**
     * Create a backup for a player, on the calling thread: {@link #snapshot} then {@link #write}.
     * The caller must be on the server's main thread, since the snapshot reads the player.
     *
     * @param player the player
     * @param reason the backup reason
     * @return the backup metadata
     */
    public BackupMetadata createBackup(Player player, String reason) {
        return write(snapshot(player, reason));
    }

    /**
     * Takes everything a backup needs from the player -- metadata, inventory, armour, off-hand,
     * ender chest and experience, already serialized to text -- so that writing it touches no
     * player, entity or world state. Must run on the server's main thread: reading an inventory
     * while the main thread changes it can give a torn copy (UltiKits/UltiBackup#13).
     *
     * @param player the player
     * @param reason the backup reason
     * @return the snapshot, to be handed to {@link #write}
     */
    public PendingBackup snapshot(Player player, String reason) {
        BackupMetadata metadata = BackupMetadata.fromPlayer(player, reason, clock);
        BackupContent content = BackupContent.fromPlayer(
            player,
            config.isBackupArmor(),
            config.isBackupEnderchest(),
            config.isBackupExp()
        );
        return new PendingBackup(metadata, content.toYaml(), player.getUniqueId(), player.getName());
    }

    /**
     * Writes a snapshot: the backup file and its checksum, the database row, and the pruning of old
     * backups. Reads nothing from the player, so it may run off the main thread.
     * <p>
     * A scheduled or quit backup whose items and experience match this player's newest backup on this server is
     * not written, and nothing is pruned. Manual, death and administrator backups are always written.
     *
     * @param pending the snapshot {@link #snapshot} took
     * @return the backup metadata, or {@code null} if the file could not be written or nothing had changed
     */
    public BackupMetadata write(PendingBackup pending) {
        synchronized (lockFor(pending.metadata.getPlayerUuid())) {
            return unchanged(pending) ? null : writeAndPrune(pending);
        }
    }

    // World and position are left out: a restore does not apply them, and a login or lobby plugin may move the player.
    private boolean unchanged(PendingBackup pending) {
        String reason = pending.metadata.getBackupReason();
        if (!"AUTO".equals(reason) && !"QUIT".equals(reason)) {
            return false;
        }
        try {
            List<BackupMetadata> saved = localBackups(pending.playerUuid, false);
            if (saved.isEmpty() || saved.getFirst().getFilePath() == null) {
                return false;
            }
            BackupMetadata newest = saved.getFirst();
            File file = new File(dataDirectory, newest.getFilePath());
            String source = BackupContent.readVerified(file, newest.getChecksum());
            return source != null && BackupContent.parse(file, source)
                .sameContent(BackupContent.parse(file, pending.content));
        } catch (IOException | RuntimeException | StackOverflowError unavailable) {
            // Save unless the newest backup is known to be intact and equal. The write reports a database failure.
            return false;
        }
    }

    private Object lockFor(String playerUuid) {
        return backupLocks[Math.floorMod(Objects.hashCode(playerUuid), backupLocks.length)];
    }

    private BackupMetadata writeAndPrune(PendingBackup pending) {
        BackupMetadata metadata = pending.metadata;
        metadata.setServerId(serverId);
        File backupFile;
        try {
            backupFile = saveNewFile(metadata, pending.content);
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().error(e, ConsoleText.render(messages, "backup.log.create_failed",
                Arg.string("player", pending.playerName)));
            return null;
        }

        try {
            // Save metadata to database
            dataOperator.insert(metadata);
        } catch (RuntimeException e) {
            // An error does not prove nothing was committed (a connection lost after the commit), so the
            // file is removed only once the row is confirmed absent (UltiBackup#29). After a lost
            // connection an absent row proves nothing: the database may still finish the insert.
            Boolean stored = rowExistsFor(metadata);
            if (Boolean.FALSE.equals(stored) && connectionLost(e)) {
                stored = null;
            }
            if (stored == null) {
                plugin.getLogger().error(e, ConsoleText.render(messages, "backup.log.insert_unconfirmed",
                Arg.string("player", pending.playerName),
                Arg.string("file", metadata.getFilePath())));
                return null;
            }
            if (!stored) {
                removeOrphanFile(backupFile, metadata);
                plugin.getLogger().error(e, ConsoleText.render(messages, "backup.log.create_failed",
                Arg.string("player", pending.playerName)));
                return null;
            }
            plugin.getLogger().warn(e, ConsoleText.render(messages, "backup.log.insert_error_but_stored",
                Arg.string("player", pending.playerName),
                Arg.string("file", metadata.getFilePath())));
        }

        // Clean up old backups; the new backup is saved, so a failed prune must not report it as failed
        try {
            cleanupOldBackups(pending.playerUuid);
        } catch (RuntimeException e) {
            plugin.getLogger().warn(e, ConsoleText.render(messages, "backup.log.cleanup_failed",
                Arg.string("player", pending.playerName)));
        }

        plugin.getLogger().info(ConsoleText.render(messages, "backup.log.created",
                Arg.string("player", pending.playerName),
                Arg.string("file", metadata.getFilePath())));

        return metadata;
    }

    private File saveNewFile(BackupMetadata metadata, String content) throws IOException {
        String base = metadata.generateFilePath();
        String prefix = base.substring(0, base.length() - ".yml".length()) + "-";
        long sequence;
        try {
            sequence = dataOperator.query()
                .where("player_uuid").eq(metadata.getPlayerUuid())
                .and("server_id").eq(serverId)
                .and("backup_time").eq(metadata.getBackupTime())
                .list().stream().mapToLong(BackupService::fileSequence).max().orElse(-1) + 1;
        } catch (RuntimeException unavailable) {
            sequence = 0;
        }
        while (true) {
            String path = sequence == 0 ? base : prefix + sequence + ".yml";
            File file = new File(dataDirectory, path);
            try {
                metadata.setChecksum(BackupContent.saveYaml(file, content));
                metadata.setFilePath(path);
                return file;
            } catch (FileAlreadyExistsException collision) {
                sequence++;
            }
        }
    }

    private static long fileSequence(BackupMetadata metadata) {
        String path = metadata.getFilePath();
        String base = metadata.generateFilePath();
        String prefix = base.substring(0, base.length() - ".yml".length()) + "-";
        if (path != null && path.startsWith(prefix) && path.endsWith(".yml")) {
            try {
                return Long.parseLong(path, prefix.length(), path.length() - ".yml".length(), 10);
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    /**
     * Whether a row for this backup's file is stored.
     *
     * @return true if a row exists, false if none does, null if the lookup itself failed
     */
    private Boolean rowExistsFor(BackupMetadata metadata) {
        try {
            return !dataOperator.query()
                .where("file_path").eq(metadata.getFilePath())
                .and("server_id").eq(serverId)
                .list().isEmpty();
        } catch (RuntimeException lookupFailure) {
            return null;
        }
    }

    /** Whether the client lost the database (a read timeout included) and so cannot know a write's outcome. */
    private static boolean connectionLost(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLRecoverableException || cause instanceof SQLNonTransientConnectionException
                || cause instanceof SQLException sql && sql.getSQLState() != null && sql.getSQLState().startsWith("08")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Deletes a backup file that has no database row, logging its path if it cannot be deleted.
     */
    private void removeOrphanFile(File backupFile, BackupMetadata metadata) {
        if (backupFile.exists() && !backupFile.delete()) {
            warnFileNotDeleted(metadata, backupFile);
        }
    }

    private void warnFileNotDeleted(BackupMetadata metadata, File file) {
        plugin.getLogger().warn(ConsoleText.render(messages, "backup.log.file_delete_failed",
                Arg.string("id", metadata.getId() != null ? String.valueOf(metadata.getId()) : file.getName()),
                Arg.string("file", file.getPath())));
    }

    /** Finish accepted snapshots before the module releases storage. */
    @PreDestroy
    public void finishWrites() {
        writer.close();
    }

    private void replyOnServer(Runnable reply) {
        if (writer.isShutdown()) {
            return;
        }
        try {
            scheduler.global().run(reply);
        } catch (RejectedExecutionException unloaded) {
            // UltiTools retires the scheduler before the drain starts. Never run UI callbacks here.
        }
    }

    /** Capture an event snapshot immediately, even if the player is about to disconnect. */
    public void createBackupAsync(Player player, String reason) {
        PendingBackup pending = snapshot(player, reason);
        writer.execute(() -> write(pending));
    }

    /**
     * Backs a player up for a command: the snapshot is taken now, on the calling (main) thread;
     * the file and database writes run asynchronously; {@code whenWritten} then runs back on the main
     * thread with the result ({@code null} on failure). This replaces running the whole command
     * asynchronously, which read the inventory off the main thread (UltiKits/UltiBackup#13).
     *
     * @param player      the player, read now
     * @param reason      the backup reason
     * @param whenWritten receives the metadata, or {@code null}, on the main thread
     */
    public void createBackupAsync(Player player, String reason, Consumer<BackupMetadata> whenWritten) {
        PendingBackup pending = snapshot(player, reason);
        writer.execute(() -> {
            BackupMetadata result = write(pending);
            replyOnServer(() -> whenWritten.accept(result));
        });
    }

    /**
     * {@link #saveAllOnlinePlayers()} for a command: every snapshot is taken now, on the calling
     * (main) thread; the writes run asynchronously; {@code whenWritten} then runs back on the main
     * thread with the number of backups written (UltiKits/UltiBackup#13).
     *
     * @param whenWritten receives the number of backups written, on the main thread
     */
    public void saveAllOnlinePlayersAsync(IntConsumer whenWritten) {
        saveAllAsync("ADMIN", whenWritten);
    }

    private void saveAllAsync(String reason, IntConsumer whenWritten) {
        List<PendingBackup> pending = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.hasPermission("ultibackup.auto")) {
                pending.add(snapshot(player, reason));
            }
        }
        boolean automatic = reason.equals("AUTO");
        if (automatic) {
            if (pending.isEmpty()) {
                return;
            }
            pendingAutoWrites = pending.size();
        }
        writer.execute(() -> {
            int count = 0;
            try {
                for (int i = 0; i < pending.size(); i++) {
                    if (automatic) {
                        pendingAutoWrites = pending.size() - i;
                    }
                    if (write(pending.get(i)) != null) {
                        count++;
                    }
                }
            } finally {
                if (automatic) {
                    pendingAutoWrites = 0;
                }
            }
            int written = count;
            replyOnServer(() -> whenWritten.accept(written));
        });
    }

    /**
     * Everything one backup needs, read from the player on the main thread by {@link #snapshot}.
     */
    public static final class PendingBackup {
        private final BackupMetadata metadata;
        private final String content;
        private final UUID playerUuid;
        private final String playerName;

        PendingBackup(BackupMetadata metadata, String content, UUID playerUuid, String playerName) {
            this.metadata = metadata;
            this.content = content;
            this.playerUuid = playerUuid;
            this.playerName = playerName;
        }
    }
    
    /**
     * Get all backups for a player.
     *
     * @param playerUuid the player UUID
     * @return list of backups sorted by time descending
     */
    public List<BackupMetadata> getBackups(UUID playerUuid) {
        return localBackups(playerUuid, true);
    }

    private List<BackupMetadata> localBackups(UUID playerUuid, boolean adoptLegacy) {
        var query = dataOperator.query().where("player_uuid").eq(playerUuid.toString());
        if (!adoptLegacy) {
            query.and("server_id").eq(serverId);
        }
        List<BackupMetadata> backups = query.list();
        if (adoptLegacy) {
            backups.removeIf(row -> !ownedOrAdopted(row));
        }
        backups.sort(Comparator.comparingLong(BackupMetadata::getBackupTime)
            .thenComparingLong(BackupService::fileSequence).reversed());

        return backups;
    }
    
    /**
     * Get a specific backup by ID.
     *
     * @param id the backup ID
     * @return the backup metadata
     */
    public BackupMetadata getBackup(String id) {
        BackupMetadata row = dataOperator.getById(id);
        return row != null && ownedOrAdopted(row) ? row : null;
    }

    // Only an explicit read may claim legacy content. A path alone can collide across servers.
    private boolean ownedOrAdopted(BackupMetadata row) {
        String previous = row.getServerId();
        if (previous != null && !previous.isBlank()) {
            return serverId.equals(previous);
        }
        if (row.getFilePath() == null) {
            return false;
        }
        File file = new File(dataDirectory, row.getFilePath());
        try {
            if (!file.isFile() || !BackupContent.verifyChecksum(file, row.getChecksum())) {
                return false;
            }
        } catch (IOException unreadable) {
            return false;
        }
        row.setServerId(serverId);
        return dataOperator.updateIf(row, WhereCondition.builder().column("server_id").value(previous).build());
    }

    private boolean owned(BackupMetadata metadata) {
        return metadata != null && serverId.equals(metadata.getServerId());
    }
    
    /**
     * Verify backup checksum.
     *
     * @param metadata the backup metadata
     * @return true if checksum is valid
     */
    public boolean verifyChecksum(BackupMetadata metadata) {
        return checkFile(metadata) == FileCheck.VERIFIED;
    }

    /**
     * Check a backup's file, telling a file that is missing or cannot be read (nothing to restore, not even by
     * force) from one whose content does not match the stored checksum (UltiKits/UltiBackup#78).
     */
    public FileCheck checkFile(BackupMetadata metadata) {
        if (!owned(metadata) || metadata.getFilePath() == null) {
            return FileCheck.UNAVAILABLE;
        }
        try {
            String source = BackupContent.readVerified(new File(dataDirectory, metadata.getFilePath()),
                metadata.getChecksum());
            return source == null ? FileCheck.CHECKSUM_FAILED : FileCheck.VERIFIED;
        } catch (IOException e) {
            logUnreadable(metadata, e);
            return FileCheck.UNAVAILABLE;
        }
    }

    private void logUnreadable(BackupMetadata metadata, IOException failure) {
        if (!(failure instanceof NoSuchFileException)) {
            plugin.getLogger().warn(failure, ConsoleText.render(messages, "backup.log.verify_failed",
                Arg.string("id", String.valueOf(metadata.getId()))));
        }
    }
    
    /**
     * Load backup content from file.
     *
     * @param metadata the backup metadata
     * @return the backup content, or null if load fails
     */
    public BackupContent loadBackupContent(BackupMetadata metadata) {
        var loaded = loadBackup(metadata, null);
        return loaded == null ? null : loaded.content();
    }

    private BackupContent.LoadedBackup loadBackup(BackupMetadata metadata, String expectedChecksum) {
        if (!owned(metadata) || metadata.getFilePath() == null) {
            return null;
        }
        
        File backupFile = new File(dataDirectory, metadata.getFilePath());
        if (!backupFile.exists()) {
            return null;
        }
        
        try {
            return BackupContent.loadFromFile(backupFile, expectedChecksum);
        } catch (IOException e) {
            plugin.getLogger().warn(e, ConsoleText.render(messages, "backup.log.load_failed",
                Arg.string("id", String.valueOf(metadata.getId()))));
            return null;
        }
    }
    
    /** Whether {@code operator} may restore backups: their own with ultibackup.restore, anyone's with ultibackup.admin. */
    public boolean mayRestore(Permissible operator, boolean own) {
        return operator.hasPermission("ultibackup.admin") || own && operator.hasPermission("ultibackup.restore");
    }

    /**
     * The check behind every way this module restores a backup. It runs before a confirmation opens, and again
     * in {@link #restoreBackup(Player, Player, BackupMetadata, String, boolean)} when the player is about to change.
     *
     * @param confirmedWorld the target's world the operator was shown and agreed to, or null if none was shown
     */
    public RestoreAccess checkRestore(Player operator, Player target, BackupMetadata metadata, String confirmedWorld) {
        // A restore to a connection that has ended would be lost, so only the same live connection counts.
        if (Bukkit.getPlayer(target.getUniqueId()) != target) {
            return RestoreAccess.TARGET_OFFLINE;
        }
        if (!mayRestore(operator, operator.getUniqueId().equals(target.getUniqueId()))) {
            return RestoreAccess.NO_PERMISSION;
        }
        String world = target.getWorld().getName();
        if (confirmedWorld != null && !confirmedWorld.equals(world)) {
            return RestoreAccess.WORLD_CHANGED;
        }
        if (world.equals(metadata.getWorldName())) {
            return RestoreAccess.ALLOWED;
        }
        if (!operator.hasPermission("ultibackup.admin")) {
            return RestoreAccess.OTHER_WORLD;
        }
        return confirmedWorld == null ? RestoreAccess.CONFIRM_WORLD : RestoreAccess.ALLOWED;
    }

    /** Restore for {@code operator} if {@link #checkRestore} allows it now; {@code force} accepts a failed checksum. */
    public CheckedRestore restoreBackup(Player operator, Player target, BackupMetadata metadata,
                                        String confirmedWorld, boolean force) {
        RestoreAccess access = checkRestore(operator, target, metadata, confirmedWorld);
        if (access != RestoreAccess.ALLOWED) {
            return new CheckedRestore(access, null, false);
        }
        if (!force) {
            RestoreResult result = restoreBackup(target, metadata);
            return new CheckedRestore(access, result, result == RestoreResult.SUCCESS);
        }
        ForcedRestore forced = forceRestoreWithChecksum(target, metadata);
        return new CheckedRestore(access, forced.result(), forced.checksumVerified());
    }

    /** The outcome of a checked restore; {@code result} is null unless {@code access} is ALLOWED. */
    public record CheckedRestore(RestoreAccess access, RestoreResult result, boolean checksumVerified) {}

    /**
     * Restore a backup to a player (with checksum verification). The caller checks who asks, and in which world.
     *
     * @param player the player
     * @param metadata the backup metadata
     * @return RestoreResult indicating success, failure, or checksum error
     */
    public RestoreResult restoreBackup(Player player, BackupMetadata metadata) {
        if (!owned(metadata)) {
            return RestoreResult.NOT_FOUND;
        }
        
        String path = metadata.getFilePath();
        if (path == null) {
            return RestoreResult.FILE_UNAVAILABLE;
        }
        File file = new File(dataDirectory, path);
        String source;
        try {
            source = BackupContent.readVerified(file, metadata.getChecksum());
            if (source == null) {
                return RestoreResult.CHECKSUM_FAILED;
            }
        } catch (IOException e) {
            logUnreadable(metadata, e);
            return RestoreResult.FILE_UNAVAILABLE;
        }
        try {
            return applyBackup(player, metadata, BackupContent.parse(file, source));
        } catch (IOException e) {
            plugin.getLogger().warn(e, ConsoleText.render(messages, "backup.log.load_failed",
                Arg.string("id", String.valueOf(metadata.getId()))));
            return RestoreResult.LOAD_FAILED;
        }
    }
    
    /**
     * Force restore a backup without checksum verification.
     * Use this when user confirms to restore a corrupted backup.
     *
     * @param player the player
     * @param metadata the backup metadata
     * @return RestoreResult indicating success or failure
     */
    public RestoreResult forceRestore(Player player, BackupMetadata metadata) {
        return restore(player, metadata, false).result();
    }

    public record ForcedRestore(RestoreResult result, boolean checksumVerified) {}

    /** Report the checksum of the restored file without requiring it to match. */
    public ForcedRestore forceRestoreWithChecksum(Player player, BackupMetadata metadata) {
        return restore(player, metadata, true);
    }

    private ForcedRestore restore(Player player, BackupMetadata metadata, boolean checkChecksum) {
        if (!owned(metadata)) {
            return new ForcedRestore(RestoreResult.NOT_FOUND, false);
        }
        var loaded = loadBackup(metadata, checkChecksum ? metadata.getChecksum() : null);
        if (loaded == null) {
            return new ForcedRestore(checkFile(metadata) == FileCheck.UNAVAILABLE
                ? RestoreResult.FILE_UNAVAILABLE : RestoreResult.LOAD_FAILED, false);
        }
        return new ForcedRestore(applyBackup(player, metadata, loaded.content()), loaded.checksumVerified());
    }

    private RestoreResult applyBackup(Player player, BackupMetadata metadata, BackupContent content) {
        try {
            content.restoreToPlayer(
                player,
                config.isBackupArmor(),
                config.isBackupEnderchest(),
                config.isBackupExp()
            );
            
            plugin.getLogger().info(ConsoleText.render(messages, "backup.log.restored",
                Arg.string("id", String.valueOf(metadata.getId())),
                Arg.string("player", player.getName())));
            
            return RestoreResult.SUCCESS;
        } catch (BackupContent.UnreadablePartException e) {
            // restoreToPlayer read every part before touching the player, so nothing was changed:
            // report failure, never success (UltiKits/UltiBackup#21).
            plugin.getLogger().warn(e, ConsoleText.render(messages, "backup.log.restore_unreadable",
                Arg.string("id", String.valueOf(metadata.getId())),
                Arg.string("player", player.getName()),
                Arg.string("part", e.getPart())));
            return RestoreResult.RESTORE_FAILED;
        } catch (Exception e) {
            plugin.getLogger().error(e, ConsoleText.render(messages, "backup.log.restore_failed",
                Arg.string("id", String.valueOf(metadata.getId())),
                Arg.string("player", player.getName())));
            return RestoreResult.RESTORE_FAILED;
        }
    }
    
    /** Queue a browser deletion behind earlier writes and report its outcome on the server thread. */
    public void deleteBackupAsync(BackupMetadata metadata, Consumer<Boolean> whenDeleted) {
        writer.execute(() -> {
            boolean deleted = deleteBackup(metadata);
            replyOnServer(() -> whenDeleted.accept(deleted));
        });
    }

    /**
     * Delete a backup.
     *
     * @param metadata the backup metadata
     * @return true if its database row was deleted; false if it had no row (already deleted)
     */
    public boolean deleteBackup(BackupMetadata metadata) {
        if (metadata == null || metadata.getId() == null) {
            return false;
        }
        synchronized (lockFor(metadata.getPlayerUuid())) {
            return deleteRowAndFile(metadata);
        }
    }

    private boolean deleteRowAndFile(BackupMetadata metadata) {
        // A row that is already gone was not deleted by this call (UltiBackup#29)
        var current = dataOperator.getById(metadata.getId());
        if (!metadata.equals(current)) return false;
        metadata = current;
        if (!owned(metadata) || metadata.getFilePath() == null) {
            return false;
        }

        // Row first: if this throws, the file is still there for the row that remains
        dataOperator.delById(metadata.getId());

        // Then the cold data file; a failure leaves a file without a row, so name it
        String path = metadata.getFilePath();
        File file = path == null || path.isEmpty() ? null : new File(dataDirectory, path);
        if (file != null && file.exists() && !file.delete()) {
            warnFileNotDeleted(metadata, file);
        }

        return true;
    }
    
    /**
     * Delete a backup by ID.
     *
     * @param id the backup ID
     * @return true if deleted successfully
     */
    public boolean deleteBackup(String id) {
        BackupMetadata metadata = dataOperator.getById(id);
        return deleteBackup(metadata);
    }
    
    /**
     * Save all online players' backups.
     *
     * @return the number of backups created
     */
    public int saveAllOnlinePlayers() {
        int count = 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.hasPermission("ultibackup.auto")) {
                BackupMetadata result = createBackup(player, "ADMIN");
                if (result != null) {
                    count++;
                }
            }
        }
        return count;
    }
    
    /**
     * The scheduled automatic backup: backs up every online player holding {@code ultibackup.auto} if
     * {@code auto_backup.enabled} is true right now, and does nothing otherwise.
     * <p>
     * Timing is bound to {@code auto_backup.interval_seconds} (seconds) through the framework's config-bound
     * {@code @Scheduled}; the default, 1800, lives only in {@link BackupConfig}. The same key is the first
     * delay, so the first automatic backup comes one full interval after the module loads, not at load.
     * {@code /ul reload} applies a changed interval keeping the task's place in its cycle; an out-of-range
     * value is refused by the framework, which keeps the running interval and reports the reload as partial.
     * The binding runs synchronously.
     * <p>
     * The old minutes key {@code auto_backup.interval} is not bound and not read here: the binding reads
     * seconds, so binding it would have turned an existing {@code interval: 30} into a backup every 30
     * seconds (it only draws a warning at load and after each reload, see {@link #init()}).
     */
    @Scheduled(config = BackupConfig.class, periodKey = "auto_backup.interval_seconds",
            delayKey = "auto_backup.interval_seconds")
    public void autoBackupIfEnabled() {
        if (!config.isAutoBackupEnabled()) {
            return;
        }
        autoBackupAll();
    }

    /**
     * Auto backup all online players. Run by {@link #autoBackupIfEnabled()} every
     * {@code auto_backup.interval_seconds} seconds. Checks config.auto_backup.enabled before executing.
     */
    public void autoBackupAll() {
        // Check if auto backup is enabled
        if (!config.isAutoBackupEnabled()) {
            return;
        }

        int waiting = pendingAutoWrites;
        if (waiting > 0) {
            plugin.getLogger().warn(ConsoleText.render(messages, "backup.log.auto_skipped",
                Arg.number("count", waiting)));
            return;
        }
        saveAllAsync("AUTO", count -> {
            if (count == 1) {
                plugin.getLogger().info(ConsoleText.render(messages, "backup.log.auto_completed_one",
                    Arg.number("count", count)));
            } else if (count > 1) {
                plugin.getLogger().info(ConsoleText.render(messages, "backup.log.auto_completed",
                    Arg.number("count", count)));
            }
        });
    }
    
    /**
     * Clean up old backups for a player.
     *
     * @param playerUuid the player UUID
     */
    private void cleanupOldBackups(UUID playerUuid) {
        List<BackupMetadata> backups = localBackups(playerUuid, false);
        
        if (backups.size() > config.getMaxBackupsPerPlayer()) {
            // Remove oldest backups
            for (int i = config.getMaxBackupsPerPlayer(); i < backups.size(); i++) {
                deleteBackup(backups.get(i));
            }
        }
    }
    
    /**
     * Get the config.
     *
     * @return the backup config
     */
    public BackupConfig getConfig() {
        return config;
    }
    
    /**
     * Get the backups directory.
     *
     * @return the backups directory
     */
    public File getBackupsDirectory() {
        return backupsDirectory;
    }
    
    /** What {@link #checkRestore} found. */
    public enum RestoreAccess {
        ALLOWED,
        /** The backup is from another world, or records none: an administrator may confirm, others may not restore */
        CONFIRM_WORLD, OTHER_WORLD,
        /** The target is no longer in the world the operator confirmed */
        WORLD_CHANGED,
        NO_PERMISSION, TARGET_OFFLINE
    }

    /** What {@link #checkFile} found. */
    public enum FileCheck { VERIFIED, CHECKSUM_FAILED, UNAVAILABLE }

    /**
     * Restore result enum.
     */
    public enum RestoreResult {
        /** Restore successful */
        SUCCESS,
        /** Backup not found */
        NOT_FOUND,
        /** The backup file is missing or cannot be read, so a forced restore cannot work either */
        FILE_UNAVAILABLE,
        /** Checksum verification failed */
        CHECKSUM_FAILED,
        /** Failed to load backup content */
        LOAD_FAILED,
        /** Failed to restore to player */
        RESTORE_FAILED
    }
}
