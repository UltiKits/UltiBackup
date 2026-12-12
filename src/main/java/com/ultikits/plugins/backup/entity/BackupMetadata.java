package com.ultikits.plugins.backup.entity;

import com.ultikits.ultitools.abstracts.data.BaseDataEntity;
import com.ultikits.ultitools.annotations.Column;
import com.ultikits.ultitools.annotations.Table;
import org.bukkit.Bukkit;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;
import lombok.Builder;

import java.io.File;
import java.text.SimpleDateFormat;
import java.time.Clock;
import java.util.Date;
import java.util.Locale;

/**
 * Backup metadata entity (hot data).
 * Stores only metadata, actual backup content is stored in YAML files.
 *
 * @author wisdomme
 * @version 2.0.0
 */
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Table("backup_metadata")
public class BackupMetadata extends BaseDataEntity<String> {
    
    @Column("player_uuid")
    private String playerUuid;
    
    @Column("player_name")
    private String playerName;
    
    @Column("backup_time")
    private long backupTime;
    
    @Column("backup_reason")
    private String backupReason;
    
    @Column("file_path")
    private String filePath;
    
    @Column("checksum")
    private String checksum;
    
    @Column("world_name")
    private String worldName;
    
    @Column(value = "location_x", type = "DOUBLE")
    private double locationX;
    
    @Column(value = "location_y", type = "DOUBLE")
    private double locationY;
    
    @Column(value = "location_z", type = "DOUBLE")
    private double locationZ;
    
    @Column("exp_level")
    private int expLevel;

    @Column("server_id")
    private String serverId;

    /** Preserve the original constructor for callers creating legacy metadata. */
    public BackupMetadata(String playerUuid, String playerName, long backupTime, String backupReason,
                          String filePath, String checksum, String worldName, double locationX,
                          double locationY, double locationZ, int expLevel) {
        this(playerUuid, playerName, backupTime, backupReason, filePath, checksum, worldName,
            locationX, locationY, locationZ, expLevel, null);
    }
    
    /**
     * Lifecycle hook: deliberately does nothing. The framework fires it before the row's DELETE runs,
     * so deleting the cold data file here could leave a row pointing at a missing file when that
     * DELETE fails; {@code BackupService#deleteBackup} removes the file after the row instead
     * (UltiKits/UltiBackup#29).
     */
    @Override
    public void onDelete() {
        // intentionally empty, see the javadoc
    }

    /**
     * Delete the cold data file.
     *
     * @return true if the file is gone afterwards (including when there was none), false if it
     *         exists and could not be deleted
     */
    public boolean deleteBackupFile() {
        File backupFile = getBackupFile();
        return backupFile == null || !backupFile.exists() || backupFile.delete();
    }
    
    /**
     * Get the backup file.
     *
     * @return the backup file, or null if file path is not set
     */
    public File getBackupFile() {
        if (filePath == null || filePath.isEmpty()) {
            return null;
        }
        return new File(Bukkit.getPluginManager().getPlugin("UltiTools").getDataFolder(), filePath);
    }
    
    /**
     * Generate file path for this backup.
     * Format: backups/{playerUuid}_{timestamp}.yml
     *
     * @return the generated file path
     */
    public String generateFilePath() {
        return "backups/" + playerUuid + "_" + backupTime + ".yml";
    }
    
    /**
     * Get formatted backup time string.
     *
     * @return formatted time string
     */
    public String getFormattedTime() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        return sdf.format(new Date(backupTime));
    }
    
    /**
     * Get the language key that labels this backup's reason.
     * The five stored reasons (MANUAL, AUTO, DEATH, QUIT, ADMIN) map to {@code backup.reason.<reason>};
     * a missing or unrecognised reason maps to {@code backup.reason.unknown}.
     *
     * @return the language key
     */
    public String getReasonKey() {
        if (backupReason != null) {
            String reason = backupReason.toLowerCase(Locale.ROOT);
            switch (reason) {
                case "manual":
                case "auto":
                case "death":
                case "quit":
                case "admin":
                    return "backup.reason." + reason;
                default:
                    break;
            }
        }
        return "backup.reason.unknown";
    }

    /**
     * Create metadata from player.
     *
     * @param player the player
     * @param reason the backup reason
     * @param clock the clock supplying the creation time
     * @return the backup metadata
     */
    public static BackupMetadata fromPlayer(org.bukkit.entity.Player player, String reason, Clock clock) {
        long timestamp = clock.millis();
        String uuid = player.getUniqueId().toString();
        
        BackupMetadata metadata = BackupMetadata.builder()
            .playerUuid(uuid)
            .playerName(player.getName())
            .backupTime(timestamp)
            .backupReason(reason)
            .worldName(player.getWorld().getName())
            .locationX(player.getLocation().getX())
            .locationY(player.getLocation().getY())
            .locationZ(player.getLocation().getZ())
            .expLevel(player.getLevel())
            .build();
        
        // Generate file path
        metadata.setFilePath(metadata.generateFilePath());
        
        return metadata;
    }
}
