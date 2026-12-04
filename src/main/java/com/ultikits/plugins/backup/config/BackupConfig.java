package com.ultikits.plugins.backup.config;

import com.ultikits.ultitools.abstracts.AbstractConfigEntity;
import com.ultikits.ultitools.annotations.ConfigEntity;
import com.ultikits.ultitools.annotations.ConfigEntry;
import com.ultikits.ultitools.annotations.config.Range;

import lombok.Getter;
import lombok.Setter;

/**
 * Backup configuration entity.
 *
 * @author wisdomme
 * @version 2.0.0
 */
@Getter
@Setter
@ConfigEntity("config/backup.yml")
public class BackupConfig extends AbstractConfigEntity {

    @ConfigEntry(path = "auto_backup.enabled", comment = "{backup.config.auto.enabled}",
            previousComments = {"Enable automatic backups"})
    private boolean autoBackupEnabled = true;

    /**
     * Seconds between automatic backups, and before the first one after the module loads. Bound to
     * {@code BackupService#autoBackupIfEnabled} through the framework's config-bound {@code @Scheduled}:
     * 1 to 107374182 seconds, enforced by the framework's binding, not by {@code @Range} -- a module
     * {@code @Range} here would make an out-of-range {@code /ul reload} abort this module's reload instead
     * of keeping the running interval. An invalid value refuses the module at load and is ignored, with a
     * WARNING, at {@code /ul reload}. The default, 1800, is the 30 minutes the old minutes key defaulted to.
     * <p>
     * A file written before this key existed lacks it; the framework inserts it with its default at load and
     * changes nothing else in the file. This module never writes the file itself.
     */
    @ConfigEntry(path = "auto_backup.interval_seconds", comment = "{backup.config.auto.seconds}",
            previousComments = {"Seconds between automatic backups (1 to 107374182; default 1800 = 30 minutes)"})
    private int autoBackupIntervalSeconds = 1800;

    /**
     * Deprecated: the old automatic-backup interval, in minutes. Nothing reads it for scheduling any more:
     * binding it to the framework's seconds-valued {@code @Scheduled} would have turned an existing
     * {@code interval: 30} into a backup every 30 seconds. It stays declared, with its path, range and
     * default unchanged, so an operator's file keeps its meaning and is never rewritten; when it holds a
     * value other than its default, {@code BackupService} logs one warning at load and one after each
     * successful {@code /ul reload}, naming {@code auto_backup.interval_seconds}. Its value is never
     * converted into the new key, on disk or in memory. Its {@code @Range} still applies: a value outside
     * 1-1440 refuses the module at load and fails its reload, as in earlier versions (documented in the
     * README's known limitations).
     */
    @Range(min = 1, max = 1440)
    @ConfigEntry(path = "auto_backup.interval",
            comment = "{backup.config.auto.legacy}", previousComments = {"Auto backup interval in minutes (1-1440)",
                "Deprecated: no longer used. Set auto_backup.interval_seconds (seconds) instead"})
    private int autoBackupInterval = 30;

    @ConfigEntry(path = "auto_backup.on_death", comment = "{backup.config.auto.death}",
            previousComments = {"Backup inventory on player death"})
    private boolean backupOnDeath = true;

    @ConfigEntry(path = "auto_backup.on_quit", comment = "{backup.config.auto.quit}",
            previousComments = {"Backup inventory when player quits"})
    private boolean backupOnQuit = true;

    @Range(min = 1, max = 1000)
    @ConfigEntry(path = "max_backups_per_player", comment = "{backup.config.retention}",
            previousComments = {"Maximum number of backups to keep per player (1-1000)"})
    private int maxBackupsPerPlayer = 10;

    @ConfigEntry(path = "backup_armor", comment = "{backup.config.armor}",
            previousComments = {"Include armor in backups"})
    private boolean backupArmor = true;

    @ConfigEntry(path = "backup_enderchest", comment = "{backup.config.enderchest}",
            previousComments = {"Include ender chest in backups"})
    private boolean backupEnderchest = true;

    @ConfigEntry(path = "backup_exp", comment = "{backup.config.experience}",
            previousComments = {"Include experience levels in backups"})
    private boolean backupExp = true;

    public BackupConfig(String configFilePath) {
        super(configFilePath);
    }
}
