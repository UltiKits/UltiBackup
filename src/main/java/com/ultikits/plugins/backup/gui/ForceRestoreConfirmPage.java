package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.service.BackupService.FileCheck;
import com.ultikits.plugins.backup.service.BackupService.RestoreAccess;
import com.ultikits.plugins.backup.text.ConsoleText;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.Grid;
import com.ultikits.ultitools.ui.GridItem;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.GridSlot;
import com.ultikits.ultitools.ui.UiService;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class ForceRestoreConfirmPage {
    @Autowired private UltiToolsPlugin plugin;
    @Autowired private BackupService backupService;
    @Autowired private UiService ui;
    @Autowired private Messages messages;
    @Autowired private Scheduler scheduler;

    /** Check the file in the background, then ask for confirmation. */
    public void checkAndOpen(Player viewer, BackupMetadata row) {
        if (allowedTarget(viewer, row) == null) {
            return;
        }
        scheduler.async().run(() -> {
            FileCheck check = backupService.checkFile(row);
            scheduler.global().run(() -> {
                if (Bukkit.getPlayer(viewer.getUniqueId()) != viewer) {
                    return;
                }
                if (check == FileCheck.UNAVAILABLE) {
                    send(viewer, "backup.message.file_unavailable");
                } else {
                    open(viewer, row, check == FileCheck.VERIFIED);
                }
            });
        });
    }

    // The backup menu has already checked the file and received CHECKSUM_FAILED.
    public GridSession open(Player viewer, BackupMetadata row) {
        return open(viewer, row, false);
    }

    GridSession open(Player viewer, BackupMetadata row, boolean verified) {
        Player target = allowedTarget(viewer, row);
        if (target == null) {
            return null;
        }
        String world = target.getWorld().getName();
        boolean otherWorld = !world.equals(row.getWorldName());
        AtomicBoolean answered = new AtomicBoolean();
        Grid.Builder grid = Grid.builder(otherWorld
            ? message("backup.confirm.title_other_world", Arg.string("world", world))
            : message("backup.confirm.title"), 3);
        Text time = message("backup.confirm.backup_time", Arg.string("time", row.getFormattedTime()));
        Text player = message("backup.confirm.backup_player", Arg.string("player", row.getPlayerName()));
        Text info = message("backup.confirm.backup_info");
        List<Text> lore = new ArrayList<>(List.of(time, player));
        if (otherWorld) {
            lore.add(message("backup.confirm.world_from", Arg.text("world", BackupGUI.worldOf(messages, row))));
            lore.add(message("backup.confirm.world_to", Arg.string("world", world)));
        }
        if (!verified) {
            lore.addAll(0, List.of(Text.plain(""), message("backup.confirm.warning_line1"),
                message("backup.confirm.warning_line2"), Text.plain(""), info));
            lore.addAll(List.of(Text.plain(""), message("backup.confirm.risk_warning")));
        }
        ItemSpec details = ItemSpec.builder(verified ? Material.PAPER : Material.BARRIER)
            .name(verified ? info : message("backup.confirm.warning_title")).lore(lore).build();
        grid.set(GridSlot.of(0, 4), GridItem.of(details));
        grid.set(2, 3, ItemSpec.builder(Material.RED_STAINED_GLASS_PANE)
            .name(message("backup.confirm.button_cancel")).build(), click -> {
                if (answered.compareAndSet(false, true)) {
                    send(click.viewer(), "backup.message.restore_cancelled");
                    click.session().close();
                }
            });
        grid.set(2, 5, ItemSpec.builder(Material.GREEN_STAINED_GLASS_PANE)
            .name(otherWorld ? message("backup.confirm.button_confirm_other_world", Arg.string("world", world))
                : message("backup.confirm.button_confirm")).build(), click -> {
                if (answered.compareAndSet(false, true)) {
                    restore(click.viewer(), target, row, world);
                    click.session().close();
                }
            });
        return ui.show(viewer, grid.build());
    }

    private Player allowedTarget(Player viewer, BackupMetadata row) {
        Player target = Bukkit.getPlayer(UUID.fromString(row.getPlayerUuid()));
        if (target == null) {
            answer(viewer, null, row, RestoreAccess.TARGET_OFFLINE);
            return null;
        }
        RestoreAccess access = backupService.checkRestore(viewer, target, row, target.getWorld().getName());
        if (access != RestoreAccess.ALLOWED) {
            answer(viewer, target, row, access);
            return null;
        }
        return target;
    }

    /** Answer a restore that did not go ahead: ask for the confirmation it needs, or say why not. */
    public void answer(Player viewer, Player target, BackupMetadata row, RestoreAccess access) {
        switch (access) {
            case CONFIRM_WORLD -> checkAndOpen(viewer, row);
            case OTHER_WORLD -> {
                if (row.getWorldName() == null || row.getWorldName().isBlank()) {
                    send(viewer, "backup.message.restore_unknown_world");
                } else {
                    send(viewer, "backup.message.restore_other_world", Arg.string("world", row.getWorldName()));
                }
            }
            case WORLD_CHANGED -> send(viewer, "backup.message.restore_world_changed",
                Arg.string("player", target.getName()));
            case NO_PERMISSION -> send(viewer, "backup.message.restore_no_permission", Arg.string("permission",
                viewer.equals(target) ? "ultibackup.restore" : "ultibackup.admin"));
            case TARGET_OFFLINE -> send(viewer, "backup.message.player_offline",
                Arg.string("player", row.getPlayerName()));
            case ALLOWED -> { }
        }
    }

    private void restore(Player viewer, Player target, BackupMetadata row, String world) {
        var restore = backupService.restoreBackup(viewer, target, row, world, true);
        if (restore.access() != RestoreAccess.ALLOWED) {
            answer(viewer, target, row, restore.access());
            return;
        }
        switch (restore.result()) {
            case SUCCESS -> {
                if (restore.checksumVerified()) {
                    send(viewer, "backup.message.force_restored_verified");
                } else {
                    send(viewer, "backup.message.force_restored");
                }
                if (!viewer.equals(target)) {
                    send(target, "backup.message.restored_by_admin", Arg.string("admin", viewer.getName()));
                }
                Arg[] details = {
                    Arg.string("admin", viewer.getName()), Arg.string("id", String.valueOf(row.getId())),
                    Arg.string("player", target.getName())};
                plugin.getLogger().warn(restore.checksumVerified()
                    ? ConsoleText.render(messages, "backup.log.force_restored_verified", details)
                    : ConsoleText.render(messages, "backup.log.force_restored", details));
            }
            case FILE_UNAVAILABLE -> send(viewer, "backup.message.file_unavailable");
            case LOAD_FAILED -> send(viewer, "backup.message.load_failed");
            default -> send(viewer, "backup.message.restore_failed");
        }
    }

    private Text message(String path, Arg... arguments) {
        return Text.of(messages.key(path), arguments);
    }

    private void send(Player viewer, String path, Arg... arguments) {
        messages.send(viewer, messages.key(path), arguments);
    }
}
