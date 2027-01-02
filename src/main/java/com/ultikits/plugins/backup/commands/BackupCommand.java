package com.ultikits.plugins.backup.commands;

import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.gui.BackupGUI;
import com.ultikits.plugins.backup.gui.ForceRestoreConfirmPage;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.ultitools.abstracts.command.BaseCommandExecutor;
import com.ultikits.ultitools.abstracts.command.CommandContext;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.command.*;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Backup command executor.
 * Uses BaseCommandExecutor with @CmdCD. The backup-creating commands read the inventory on the main
 * thread and write asynchronously through BackupService (UltiKits/UltiBackup#13).
 *
 * @author wisdomme
 * @version 2.0.0
 */
@CmdTarget(CmdTarget.CmdTargetType.PLAYER)
@CmdExecutor(
    alias = {"backup", "invbackup", "bk"},
    permission = "ultibackup.use",
    description = "backup.command.description"
)
public class BackupCommand extends BaseCommandExecutor {

    @Autowired
    private Messages messages;

    @Autowired
    private BackupService backupService;

    @Autowired
    private BackupGUI backupGui;

    @Autowired
    private ForceRestoreConfirmPage confirmation;

    @Autowired
    private Scheduler scheduler;
    
    /**
     * Open backup GUI (default command).
     */
    @CmdMapping(format = "")
    public void openBackups(@CmdSender Player player) {
        backupGui.open(player, player.getUniqueId(), player.getName());
    }
    
    /**
     * List backups.
     */
    @CmdMapping(format = "list")
    public void listBackups(@CmdSender Player player) {
        List<BackupMetadata> backups = backupService.getBackups(player.getUniqueId());
        
        if (backups.isEmpty()) {
            send(player, "backup.message.no_backups");
            return;
        }
        
        send(player, "backup.message.list_header");
        for (int i = 0; i < Math.min(5, backups.size()); i++) {
            BackupMetadata backup = backups.get(i);
            send(player, "backup.message.list_item",
                Arg.number("number", i + 1),
                Arg.string("time", backup.getFormattedTime()),
                Arg.text("reason", Text.of(messages.key(backup.getReasonKey()))));
        }
        if (backups.size() > 5) {
            send(player, "backup.message.list_more", Arg.number("count", backups.size() - 5));
        }
    }
    
    /**
     * Create a manual backup.
     */
    @CmdMapping(format = "create")
    @CmdCD(30)
    public void createBackup(@CmdSender Player player) {
        if (!player.hasPermission("ultibackup.create")) {
            send(player, "backup.message.no_permission");
            return;
        }
        
        // Not @RunAsync: the inventory is read here, on the main thread; only the writes run
        // asynchronously (UltiKits/UltiBackup#13)
        backupService.createBackupAsync(player, "MANUAL", result -> {
            if (result != null) {
                send(player, "backup.message.created");
            } else {
                send(player, "backup.message.create_failed");
            }
        });
    }
    
    /**
     * Ask, for the backup menu's create button, whether the player may create a backup of their own
     * now, and start the cooldown if so. The permission and the cooldown are those of
     * {@code /backup create} (UltiKits/UltiBackup#76). Returns the refusal to display, or null on success.
     */
    public Text claimCreate(Player player) {
        if (!player.hasPermission("ultibackup.create")) {
            return Text.of(messages.key("backup.message.no_permission"));
        }
        var context = CommandContext.builder().sender(player).executor(this)
            .matchedMethod(getMappings().get("create")).build();
        var cooldown = getCooldownValidator().validate(context);
        if (!cooldown.isValid()) {
            return cooldown.getErrorText();
        }
        getCooldownValidator().applyCooldown(context);
        return null;
    }
    
    /**
     * Restore a backup by number.
     */
    @CmdMapping(format = "restore <number>")
    @CmdCD(30)
    public void restoreBackup(@CmdSender Player player, @CmdParam("number") int number) {
        List<BackupMetadata> backups = backupService.getBackups(player.getUniqueId());
        
        if (backups.isEmpty() || number < 1 || number > backups.size()) {
            send(player, "backup.message.invalid_number");
            return;
        }
        
        BackupMetadata backup = backups.get(number - 1);
        handleRestore(player, player, backup);
    }
    
    /**
     * Check the checksum for the prompt only. Confirmation still forces the restore.
     */
    @CmdMapping(format = "restore <number> force")
    @CmdCD(30)
    public void forceRestoreBackup(@CmdSender Player player, @CmdParam("number") int number) {
        List<BackupMetadata> backups = backupService.getBackups(player.getUniqueId());
        
        if (backups.isEmpty() || number < 1 || number > backups.size()) {
            send(player, "backup.message.invalid_number");
            return;
        }
        
        BackupMetadata backup = backups.get(number - 1);
        
        confirmation.checkAndOpen(player, backup);
    }
    
    /**
     * Save all online players' backups.
     */
    @CmdMapping(format = "saveall")
    @CmdCD(60)
    public void saveAllPlayers(@CmdSender Player sender) {
        if (!sender.hasPermission("ultibackup.admin")) {
            send(sender, "backup.message.no_permission");
            return;
        }
        
        // Not @RunAsync: every inventory is read here, on the main thread; only the writes run
        // asynchronously (UltiKits/UltiBackup#13)
        backupService.saveAllOnlinePlayersAsync(count -> {
            if (count == 1) {
                send(sender, "backup.message.saveall_complete_one", Arg.number("count", count));
            } else {
                send(sender, "backup.message.saveall_complete", Arg.number("count", count));
            }
        });
    }
    
    /**
     * View another player's backups (admin).
     */
    @CmdMapping(format = "admin <player>")
    public void adminBackups(
            @CmdSender Player sender, 
            @CmdParam(value = "player", suggest = "suggestOnlinePlayers") String targetName) {
        if (!sender.hasPermission("ultibackup.admin")) {
            send(sender, "backup.message.no_permission");
            return;
        }
        
        OfflinePlayer known = Bukkit.getPlayerExact(targetName);
        if (known == null) {
            known = Bukkit.getOfflinePlayerIfCached(targetName);
            // The cache ignores case, but in offline mode each spelling is a different player.
            if (known != null && !targetName.equals(known.getName())) {
                known = null;
            }
        }
        if (known != null) {
            openAdminBrowser(sender, known, targetName);
            return;
        }
        // Looking up an uncached name can wait for the network (UltiKits/UltiBackup#77).
        scheduler.async().run(() -> {
            OfflinePlayer found = Bukkit.getOfflinePlayer(targetName);
            scheduler.entity(sender).run(() -> openAdminBrowser(sender, found, targetName));
        });
    }

    private void openAdminBrowser(Player sender, OfflinePlayer target, String targetName) {
        if (!target.hasPlayedBefore() && !target.isOnline()) {
            send(sender, "backup.message.player_not_found", Arg.string("player", targetName));
            return;
        }
        
        backupGui.open(sender, target.getUniqueId(), targetName);
    }
    
    /**
     * Create backup for another player (admin).
     */
    @CmdMapping(format = "admin create <player>")
    @CmdCD(30)
    public void adminCreateBackup(
            @CmdSender Player sender, 
            @CmdParam(value = "player", suggest = "suggestOnlinePlayers") String targetName) {
        if (!sender.hasPermission("ultibackup.admin")) {
            send(sender, "backup.message.no_permission");
            return;
        }
        
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            send(sender, "backup.message.player_offline", Arg.string("player", targetName));
            return;
        }
        
        // Not @RunAsync: the target's inventory is read here, on the main thread; only the writes
        // run asynchronously (UltiKits/UltiBackup#13)
        backupService.createBackupAsync(target, "ADMIN", result -> {
            if (result != null) {
                send(sender, "backup.message.admin_created", Arg.string("player", targetName));
            } else {
                send(sender, "backup.message.create_failed");
            }
        });
    }
    
    @Override
    protected void handleHelp(CommandSender sender) {
        send(sender, "backup.help.header");
        send(sender, "backup.help.open");
        send(sender, "backup.help.list");
        send(sender, "backup.help.create");
        if (backupService.mayRestore(sender, true)) {
            send(sender, "backup.help.restore");
            send(sender, "backup.help.restore_force");
        }
        if (sender.hasPermission("ultibackup.admin")) {
            send(sender, "backup.help.saveall");
            send(sender, "backup.help.admin");
            send(sender, "backup.help.admin_create");
        }
    }
    
    /**
     * Handle restore operation with checksum verification.
     */
    private void handleRestore(Player sender, Player target, BackupMetadata backup) {
        var restore = backupService.restoreBackup(sender, target, backup, null, false);
        if (restore.access() != BackupService.RestoreAccess.ALLOWED) {
            confirmation.answer(sender, target, backup, restore.access());
            return;
        }
        
        switch (restore.result()) {
            case SUCCESS:
                send(sender, "backup.message.restored");
                if (!sender.equals(target)) {
                    send(target, "backup.message.restored_by_admin", Arg.string("admin", sender.getName()));
                }
                break;
                
            case CHECKSUM_FAILED:
                send(sender, "backup.message.checksum_failed");
                send(sender, "backup.message.checksum_hint");
                break;
                
            case FILE_UNAVAILABLE:
                send(sender, "backup.message.file_unavailable");
                break;
                
            case NOT_FOUND:
                send(sender, "backup.message.not_found");
                break;
                
            case LOAD_FAILED:
                send(sender, "backup.message.load_failed");
                break;
                
            case RESTORE_FAILED:
                send(sender, "backup.message.restore_failed");
                break;
        }
    }
    
    /**
     * Suggest online player names for tab completion.
     */
    public List<String> suggestOnlinePlayers() {
        return Bukkit.getOnlinePlayers().stream()
            .map(Player::getName)
            .collect(Collectors.toList());
    }

    private void send(CommandSender sender, String path, Arg... arguments) {
        messages.send(sender, messages.key(path), arguments);
    }
}
