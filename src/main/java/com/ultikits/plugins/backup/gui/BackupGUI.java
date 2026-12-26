package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.commands.BackupCommand;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.Grid;
import com.ultikits.ultitools.ui.GridClick;
import com.ultikits.ultitools.ui.GridItem;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.GridSlot;
import com.ultikits.ultitools.ui.UiService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

@Service
public class BackupGUI {
    private static final int ITEMS_PER_PAGE = 45;

    @Autowired private BackupService backupService;
    @Autowired private BackupCommand command;
    @Autowired private BackupPreviewGUI preview;
    @Autowired private ForceRestoreConfirmPage confirmation;
    @Autowired private UiService ui;
    @Autowired private Messages messages;

    public GridSession open(Player viewer, UUID targetUuid, String targetName) {
        return ui.show(viewer, new Browser(viewer, targetUuid, targetName).grid());
    }

    private Text message(String path, Arg... arguments) {
        return Text.of(messages.key(path), arguments);
    }

    private void send(Player player, String path, Arg... arguments) {
        messages.send(player, messages.key(path), arguments);
    }

    /** The world a backup was made in, or a note that it records none. */
    static Text worldOf(Messages messages, BackupMetadata backup) {
        String world = backup.getWorldName();
        return world == null || world.isBlank() ? Text.of(messages.key("backup.gui.world_unknown")) : Text.plain(world);
    }

    private final class Browser {
        private final Player viewer;
        private final UUID targetUuid;
        private final String targetName;
        private List<BackupMetadata> backups;
        private int currentPage;

        private Browser(Player viewer, UUID targetUuid, String targetName) {
            this.viewer = viewer;
            this.targetUuid = targetUuid;
            this.targetName = targetName;
            backups = List.copyOf(backupService.getBackups(targetUuid));
        }

        private Grid grid() {
            Grid.Builder grid = Grid.builder(message("backup.gui.title", Arg.string("player", targetName)), 6);
            int start = currentPage * ITEMS_PER_PAGE;
            int end = Math.min(start + ITEMS_PER_PAGE, backups.size());
            for (int index = start; index < end; index++) {
                BackupMetadata row = backups.get(index);
                grid.set(GridSlot.ofIndex(index - start), GridItem.of(backupIcon(row), click -> select(click, row)));
            }
            ItemSpec filler = ItemSpec.builder(Material.GRAY_STAINED_GLASS_PANE).name(Text.plain(" ")).build();
            for (int column = 0; column < 9; column++) {
                grid.set(GridSlot.of(5, column), GridItem.of(filler));
            }
            int totalPages = Math.max(1, Math.ceilDiv(backups.size(), ITEMS_PER_PAGE));
            grid.set(5, 0, currentPage > 0 ? navigation("backup.gui.previous_page") : filler,
                click -> turnPage(click.session(), -1));
            grid.set(5, 8, currentPage < totalPages - 1 ? navigation("backup.gui.next_page") : filler,
                click -> turnPage(click.session(), 1));
            grid.set(GridSlot.of(5, 4), GridItem.of(ItemSpec.builder(Material.BOOK)
                .name(message("backup.gui.page_indicator", Arg.number("current", currentPage + 1),
                    Arg.number("total", totalPages))).build()));
            grid.set(5, 2, ItemSpec.builder(Material.EMERALD).name(message("backup.gui.create_new"))
                .lore(List.of(message("backup.gui.create_new_lore"))).build(), this::create);
            return grid.build();
        }

        private void turnPage(GridSession session, int offset) {
            int requested = currentPage + offset;
            if (requested >= 0 && requested < Math.ceilDiv(backups.size(), ITEMS_PER_PAGE)) {
                currentPage = requested;
                session.update(grid());
            }
        }

        private ItemSpec navigation(String path) {
            return ItemSpec.builder(Material.LIME_STAINED_GLASS_PANE).name(message(path)).build();
        }

        private ItemSpec backupIcon(BackupMetadata backup) {
            boolean restorable = backupService.mayRestore(viewer, viewer.getUniqueId().equals(targetUuid));
            return ItemSpec.builder(Material.CHEST)
                .name(Text.literal(Component.text(backup.getFormattedTime(), NamedTextColor.GOLD)))
                .lore(Stream.of(
                    message("backup.gui.reason", Arg.text("reason", message(backup.getReasonKey()))),
                    message("backup.gui.world", Arg.text("world", worldOf(messages, backup))),
                    message("backup.gui.location", Arg.string("location", String.format("%.1f, %.1f, %.1f",
                        backup.getLocationX(), backup.getLocationY(), backup.getLocationZ()))),
                    message("backup.gui.level", Arg.number("level", backup.getExpLevel())), Text.plain(""),
                    restorable ? message("backup.gui.click_restore") : null, message("backup.gui.click_preview"),
                    message("backup.gui.click_delete")).filter(Objects::nonNull).toList())
                .build();
        }

        private void select(GridClick click, BackupMetadata row) {
            switch (click.kind()) {
                case LEFT -> restore(click, row);
                case SHIFT_LEFT -> preview.open(click.viewer(), row);
                case RIGHT, SHIFT_RIGHT -> delete(click, row);
                default -> { }
            }
        }

        private void create(GridClick click) {
            Player viewer = click.viewer();
            boolean self = viewer.getUniqueId().equals(targetUuid);
            if (!self && !viewer.hasPermission("ultibackup.admin")) {
                return;
            }
            Player target = Bukkit.getPlayer(targetUuid);
            if (target == null) {
                send(viewer, "backup.message.player_offline", Arg.string("player", targetName));
            } else if (!self || command.claimCreate(viewer)) {
                GridSession session = click.session();
                backupService.createBackupAsync(target, "MANUAL", result -> {
                    if (!viewer.isOnline()) {
                        return;
                    }
                    if (result == null) {
                        send(viewer, "backup.message.create_failed");
                        return;
                    }
                    send(viewer, "backup.message.created");
                    if (session.isOpen()) {
                        refresh(session);
                    }
                });
            }
        }

        private void delete(GridClick click, BackupMetadata row) {
            Player viewer = click.viewer();
            if (!viewer.hasPermission("ultibackup.delete") && !viewer.hasPermission("ultibackup.admin")) {
                send(viewer, "backup.message.no_permission");
                return;
            }
            GridSession session = click.session();
            backupService.deleteBackupAsync(row, deleted -> {
                if (viewer.isOnline() && session.isOpen()) {
                    send(viewer, deleted ? "backup.message.deleted" : "backup.message.not_found");
                    refresh(session);
                }
            });
        }

        private void refresh(GridSession session) {
            backups = List.copyOf(backupService.getBackups(targetUuid));
            session.update(grid());
        }

        private void restore(GridClick click, BackupMetadata row) {
            Player viewer = click.viewer();
            Player target = Bukkit.getPlayer(targetUuid);
            if (target == null) {
                send(viewer, "backup.message.player_offline", Arg.string("player", row.getPlayerName()));
                return;
            }
            var restore = backupService.restoreBackup(viewer, target, row, null, false);
            if (restore.access() != BackupService.RestoreAccess.ALLOWED) {
                confirmation.answer(viewer, target, row, restore.access());
                return;
            }
            switch (restore.result()) {
                case SUCCESS -> {
                    send(viewer, "backup.message.restored");
                    if (!viewer.equals(target)) {
                        send(target, "backup.message.restored_by_admin", Arg.string("admin", viewer.getName()));
                    }
                    click.session().close();
                }
                case CHECKSUM_FAILED -> {
                    send(viewer, "backup.message.checksum_failed");
                    send(viewer, "backup.message.checksum_hint");
                    confirmation.open(viewer, row);
                }
                case FILE_UNAVAILABLE -> send(viewer, "backup.message.file_unavailable");
                case NOT_FOUND -> send(viewer, "backup.message.not_found");
                case LOAD_FAILED -> send(viewer, "backup.message.load_failed");
                case RESTORE_FAILED -> send(viewer, "backup.message.restore_failed");
            }
        }
    }
}
