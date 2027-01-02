package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.service.BackupService.FileCheck;
import com.ultikits.plugins.backup.service.BackupService.RestoreAccess;
import com.ultikits.plugins.backup.text.ConsoleText;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.Layout;
import com.ultikits.ultitools.ui.Choice;
import com.ultikits.ultitools.ui.UiIntent;
import com.ultikits.ultitools.ui.ChoiceOption;
import com.ultikits.ultitools.ui.layout.BuildScope;
import static com.ultikits.ultitools.ui.layout.FontSize.*;
import static com.ultikits.plugins.backup.gui.SnowPanel.*;
import com.ultikits.ultitools.ui.Tone;
import com.ultikits.ultitools.ui.layout.Theme;
import com.ultikits.ultitools.ui.UiSession;
import com.ultikits.ultitools.ui.UiService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.ref.WeakReference;
import java.util.UUID;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.RejectedExecutionException;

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
                if (!viewer.isOnline() || Bukkit.getPlayer(viewer.getUniqueId()) != viewer || viewer.isDead()) {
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

    // Prompts for the same row share a ticket until one commits. Open prompts keep the key alive.
    private final WeakHashMap<String, WeakReference<Ticket>> tickets = new WeakHashMap<>();
    record Ticket(String id) {}
    Ticket ticket(BackupMetadata row) {
        var reference = tickets.get(row.getId());
        Ticket existing = reference == null ? null : reference.get();
        if (existing != null) return existing;
        var ticket = new Ticket(row.getId());
        tickets.remove(ticket.id());
        tickets.put(ticket.id(), new WeakReference<>(ticket));
        return ticket;
    }
    boolean consume(Ticket ticket) {
        var current = tickets.get(ticket.id());
        return current != null && current.get() == ticket && tickets.remove(ticket.id()) != null;
    }
    public UiSession<Boolean> open(Player viewer, BackupMetadata row) {
        return open(viewer, row, false);
    }

    UiSession<Boolean> open(Player viewer, BackupMetadata row, boolean verified) {
        Player target = allowedTarget(viewer, row);
        if (target == null) {
            return null;
        }
        String world = target.getWorld().getName();
        Ticket ticket = ticket(row);
        var origin = viewer.getWorld();
        UiSession<Boolean> session = ui.show(viewer, prompt(row, world, verified, true));
        session.result().thenAcceptAsync(result -> {
            if (!result.isCompleted() || Bukkit.getPlayer(viewer.getUniqueId()) != viewer) {
                return;
            }
            if (Boolean.TRUE.equals(result.value())) {
                if (!canConfirm(viewer, target, row, origin)) return;
                scheduler.async().run(() -> {
                    BackupMetadata current = backupService.getBackup(row.getId());
                    scheduler.global().run(() -> {
                        if (!canConfirm(viewer, target, row, origin)) return;
                        if (!row.equals(current) || !consume(ticket)) {
                            send(viewer, "backup.message.not_found");
                            return;
                        }
                        restore(viewer, target, row, world, true);
                    });
                });
            } else {
                send(viewer, "backup.message.restore_cancelled");
            }
        }, scheduler.entity(viewer)).exceptionally(failure -> {
            if (!(failure instanceof RejectedExecutionException)
                    && !(failure.getCause() instanceof RejectedExecutionException)) {
                plugin.getLogger().error(failure, ConsoleText.render(messages, "backup.log.restore_failed",
                    Arg.string("id", String.valueOf(row.getId())), Arg.string("player", row.getPlayerName())));
            }
            return null;
        });
        return session;
    }

    private boolean canConfirm(Player viewer, Player target, BackupMetadata row, org.bukkit.World origin) {
        if (!viewer.isOnline() || Bukkit.getPlayer(viewer.getUniqueId()) != viewer) return false;
        if (!viewer.hasPermission("ultibackup.use")) {
            send(viewer, "backup.message.no_permission");
            return false;
        }
        if (viewer != target && viewer.getWorld() != origin) {
            send(viewer, "backup.message.viewer_moved");
            return false;
        }
        if (viewer.isDead()) {
            send(viewer, "backup.message.player_dead", Arg.string("player", viewer.getName()));
            return false;
        }
        return available(viewer, target, row);
    }

    boolean available(Player viewer, Player target, BackupMetadata row) {
        if (target == null || Bukkit.getPlayer(target.getUniqueId()) != target || !target.isOnline()) {
            answer(viewer, null, row, RestoreAccess.TARGET_OFFLINE);
            return false;
        }
        if (target.isDead()) {
            send(viewer, "backup.message.player_dead", Arg.string("player", target.getName()));
            return false;
        }
        return true;
    }

    Text summary(BackupMetadata row) {
        return message("backup.confirm.summary", Arg.string("player", row.getPlayerName()),
            Arg.string("time", row.getFormattedTime()));
    }

    Layout<Boolean> deletePrompt(BackupMetadata row) {
        var plain = Choice.<Boolean>builder(message("backup.gui.delete_title")).theme(Theme.DARK)
            .summary(summary(row)).addBody(message("backup.gui.delete_warning"));
        return question(row, plain, message("backup.gui.delete"), message("backup.panel.delete_title"),
            message("backup.panel.delete"), 108, false, p -> {
                heading(p, row, message("backup.panel.delete_title"), false);
                p.warning(message("backup.panel.delete_warning"), 63);
            });
    }

    private Layout<Boolean> question(BackupMetadata row, Choice.Builder<Boolean> plain, Text plainAction,
            Text title, Text action, int height, boolean force, java.util.function.Consumer<SnowPanel<Boolean>> body) {
        Text cancel = message("backup.confirm.button_cancel");
        var fallback = plain.columns(2).cancel(message("backup.panel.leave")).option(false, cancel)
            .option(ChoiceOption.builder(true, plainAction).tone(Tone.DANGER).build()).build();
        return SnowPanel.page(title, fallback, scope -> {
            var p = new SnowPanel<Boolean>(scope, 288, height);
            body.accept(p);
            p.button(0, 141, cancel, Kind.QUIET, "cancel-" + row.getId(), false, cancel);
            p.button(147, 141, action, Kind.DANGER, (force ? "force-" : "confirm-") + row.getId(), true, summary(row));
            return p.canvas.build();
        });
    }

    UiIntent<Boolean> prompt(BackupMetadata row, String world, boolean verified, boolean force) {
        boolean otherWorld = !world.equals(row.getWorldName());
        var dialog = Choice.<Boolean>builder(otherWorld
            ? message("backup.confirm.title_other_world")
            : force ? message("backup.confirm.title") : message("backup.confirm.normal"));
        dialog.theme(Theme.DARK).summary(summary(row));
        if (!verified) {
            dialog.addBody(message("backup.confirm.warning_title"))
                .addBody(message("backup.confirm.warning_line1"))
                .addBody(message("backup.confirm.warning_line2"));
        }
        dialog.addBody(message("backup.confirm.backup_info"))
            .addBody(message("backup.confirm.backup_time", Arg.string("time", row.getFormattedTime())))
            .addBody(message("backup.confirm.backup_player", Arg.string("player", row.getPlayerName())));
        if (otherWorld) {
            dialog.addBody(message("backup.confirm.world_from", Arg.text("world", BackupGUI.worldOf(messages, row))))
                .addBody(message("backup.confirm.world_to", Arg.string("world", world)));
        }
        dialog.addBody(message("backup.confirm.replaces"));
        if (!verified) {
            dialog.addBody(message("backup.confirm.risk_warning"));
        }
        Text plainAction = otherWorld ? message("backup.confirm.button_confirm_other_world")
            : force ? message("backup.confirm.button_confirm") : message("backup.gui.restore");
        boolean crossOnly = verified && otherWorld;
        Text title = crossOnly ? message("backup.panel.cross_title")
            : force ? message("backup.panel.force_title") : message("backup.panel.restore_title");
        Text action = crossOnly ? plainAction : force ? message("backup.panel.force") : message("backup.panel.restore");
        int height = 126 + (otherWorld ? 18 : 0) + (verified ? 0 : 18);
        return question(row, dialog, plainAction, title, action, height, force, p -> {
            var from = BackupGUI.worldLabel(p.scope, messages, row);
            if (row.getWorldName() == null || row.getWorldName().isBlank()) from = p.fit(from, 150, BODY, false);
            var to = Text.plain(world.replaceAll("\\R", " "));
            List<Text> source = otherWorld ? wrapped(p, message("backup.confirm.world_from", Arg.text("world", Text.plain(""))), from) : List.of();
            List<Text> destination = otherWorld ? wrapped(p, message("backup.confirm.world_to", Arg.string("world", "")), to) : List.of();
            int rows = source.size() + destination.size();
            // Use the full plain dialog if even the compact layout cannot fit both names.
            if (rows > 7) throw new IllegalArgumentException("World names exceed the confirmation panel");
            boolean compact = rows > 3;
            heading(p, row, title, compact);
            if (!verified) p.warning(message("backup.panel.warning"), compact ? 27 : 63);
            int start = height - 63;
            if (otherWorld && !worldRow(p, from, to, start - 18)) {
                int y = start - 18 - Math.max(0, rows - 3) * 9;
                for (Text line : source) {
                    p.label(6, y, line, SMALL, GOLD, false);
                    y += 9;
                }
                for (Text line : destination) {
                    p.label(6, y, line, SMALL, WHITE, false);
                    y += 9;
                }
                start = Math.min(height - 54, y + 9);
            }
            String[] lines = p.scope.plain(message("backup.confirm.replaces")).split("\\R", 3);
            for (int i = 0; i < lines.length; i++) {
                int y = i == 0 ? start : height - 54 + i * 9;
                p.label(6, y, p.fit(Text.plain(lines[i]), 276, BODY, false), BODY, i == 0 ? WHITE : MUTED, false);
            }
        });
    }

    private void heading(SnowPanel<Boolean> p, BackupMetadata row, Text title, boolean compact) {
        Text owner = Text.plain(row.getPlayerName());
        if (!compact) {
            p.header(title, owner);
            p.summary(row, shortReason(row));
            return;
        }
        // Free four more text rows by dropping the landscape and portrait.
        p.label(6, 0, p.fit(title, 150, BODY, true), BODY, WHITE, true);
        p.right(282, 0, owner, BODY, ICE, false);
        p.label(6, 9, p.fit(shortReason(row), 120, BODY, false), BODY, GOLD, false);
        p.right(282, 9, Text.plain(row.getFormattedTime()), BODY, WHITE, false);
    }

    private List<Text> wrapped(SnowPanel<Boolean> p, Text prefix, Text world) {
        String label = p.scope.plain(p.fit(prefix, 110, SMALL, false)).strip();
        String value = label + " " + p.scope.plain(world);
        return p.wrap(value, 276, SMALL);
    }

    private boolean worldRow(SnowPanel<Boolean> p, Text from, Text to, int y) {
        BuildScope scope = p.scope;
        Text cross = p.fit(message("backup.panel.cross"), 74, BODY, false);
        int fromWidth = scope.width(from, BODY, false);
        int toWidth = scope.width(to, BODY, false);
        // Keep the preferred positions, then use the spare space on either side of the arrow.
        int minStart = 6 + scope.width(cross, BODY, false) + 8;
        int maxArrow = 282 - toWidth - 13;
        int start = Math.min(83, maxArrow - fromWidth - 5);
        if (start >= minStart) {
            int arrow = Math.clamp(136, start + fromWidth + 5, maxArrow);
            p.label(6, y, cross, BODY, GOLD, false);
            p.label(start, y, from, BODY, WHITE, false);
            p.arrow(arrow, y + 2, true, GOLD);
            p.label(arrow + 13, y, to, BODY, WHITE, false);
            return true;
        }
        return false;
    }

    Text shortReason(BackupMetadata row) {
        return switch (row.getReasonKey()) {
            case "backup.reason.death" -> message("backup.panel.death");
            case "backup.reason.quit" -> message("backup.panel.quit");
            case "backup.reason.manual" -> message("backup.panel.manual");
            case "backup.reason.admin" -> message("backup.panel.admin");
            case "backup.reason.auto" -> message("backup.panel.auto");
            default -> message("backup.reason.unknown");
        };
    }

    Player allowedTarget(Player viewer, BackupMetadata row) {
        Player target = Bukkit.getPlayer(UUID.fromString(row.getPlayerUuid()));
        if (!available(viewer, target, row)) return null;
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

    /** What a restore reported, and the color of its receipt. */
    record Outcome(Text status, int color) {}

    /** Restore if it is still allowed. Returns null when the reason for a refusal was already sent. */
    Outcome restore(Player viewer, Player target, BackupMetadata row, String world, boolean force) {
        var restore = backupService.restoreBackup(viewer, target, row, world, force);
        if (restore.access() != RestoreAccess.ALLOWED) {
            answer(viewer, target, row, restore.access());
            return null;
        }
        Text status = switch (restore.result()) {
            case SUCCESS -> {
                if (!viewer.equals(target)) {
                    send(target, "backup.message.restored_by_admin", Arg.string("admin", viewer.getName()));
                }
                if (!force) yield message("backup.message.restored");
                Arg[] details = {
                    Arg.string("admin", viewer.getName()), Arg.string("id", String.valueOf(row.getId())),
                    Arg.string("player", target.getName())};
                plugin.getLogger().warn(restore.checksumVerified()
                    ? ConsoleText.render(messages, "backup.log.force_restored_verified", details)
                    : ConsoleText.render(messages, "backup.log.force_restored", details));
                yield restore.checksumVerified() ? message("backup.message.force_restored_verified")
                    : message("backup.message.force_restored");
            }
            case FILE_UNAVAILABLE -> message("backup.message.file_unavailable");
            case LOAD_FAILED -> message("backup.message.load_failed");
            case CHECKSUM_FAILED -> force ? message("backup.message.restore_failed") : message("backup.message.checksum_failed");
            default -> message("backup.message.restore_failed");
        };
        messages.send(viewer, status);
        if (!force && restore.result() == BackupService.RestoreResult.CHECKSUM_FAILED) {
            send(viewer, "backup.message.checksum_hint");
        }
        int color = restore.result() != BackupService.RestoreResult.SUCCESS ? RED
            : force && !restore.checksumVerified() ? GOLD : GREEN;
        return new Outcome(status, color);
    }

    private Text message(String path, Arg... arguments) {
        return Text.of(messages.key(path), arguments);
    }

    private void send(Player viewer, String path, Arg... arguments) {
        messages.send(viewer, messages.key(path), arguments);
    }
}
