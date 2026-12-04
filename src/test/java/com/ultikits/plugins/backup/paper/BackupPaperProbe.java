package com.ultikits.plugins.backup.paper;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.InvocationTargetException;
import java.util.List;

public final class BackupPaperProbe extends JavaPlugin {
    public static final List<String> COMMANDS = List.of(
        "backup", "invbackup create", "bk restore 1", "backup restore 1 force", "backup saveall"
    );

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1 && args[0].equals("legacy")) {
            try {
                LegacyBackupProbe.restore();
            } catch (AssertionError | Exception failure) {
                Throwable detail = failure instanceof InvocationTargetException invocation
                    ? invocation.getTargetException() : failure;
                sender.sendMessage("Legacy backup restore probe failed: " + detail);
                return true;
            }
            sender.sendMessage("Legacy backup restored and verified");
            return true;
        }
        if (args.length != 0) {
            return false;
        }
        for (String input : COMMANDS) {
            getLogger().info("BackupProbe start " + input);
            if (!getServer().getCommandMap().dispatch(getServer().getConsoleSender(), input)) {
                throw new IllegalStateException("No registered command accepted: " + input);
            }
            getLogger().info("BackupProbe end " + input);
        }
        sender.sendMessage("BackupProbe completed");
        return true;
    }
}
