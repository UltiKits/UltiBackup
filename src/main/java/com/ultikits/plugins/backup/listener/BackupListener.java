package com.ultikits.plugins.backup.listener;

import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.EventListener;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Listener for backup events.
 * Handles death/quit auto-backup.
 *
 * @author wisdomme
 * @version 2.0.0
 */
@EventListener
public class BackupListener implements Listener {

    @Autowired
    private BackupService backupService;
    
    /**
     * Handle player death - create backup if enabled.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        
        if (!backupService.getConfig().isBackupOnDeath()) {
            return;
        }
        
        if (!player.hasPermission("ultibackup.auto")) {
            return;
        }
        
        // Create backup before death drops
        backupService.createBackupAsync(player, "DEATH");
    }
    
    /**
     * Handle player quit - create backup if enabled.
     */
    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        
        if (!backupService.getConfig().isBackupOnQuit()) {
            return;
        }
        
        if (!player.hasPermission("ultibackup.auto")) {
            return;
        }
        
        backupService.createBackupAsync(player, "QUIT");
    }
}
