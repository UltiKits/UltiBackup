package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.commands.BackupCommand;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.*;
import com.ultikits.ultitools.ui.layout.*;
import com.ultikits.ultitools.scheduling.Scheduler;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import com.ultikits.ultitools.item.ItemSpec;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import static com.ultikits.plugins.backup.gui.SnowPanel.*;
import static com.ultikits.ultitools.ui.layout.FontSize.BODY;
import static java.util.concurrent.CompletableFuture.completedFuture;

@Service
public class BackupGUI {
    private static final int ITEMS_PER_PAGE = 8;

    @Autowired private BackupService backupService;
    @Autowired private BackupCommand command;
    @Autowired private BackupPreviewGUI preview;
    @Autowired private ForceRestoreConfirmPage confirmation;
    @Autowired private UiService ui;
    @Autowired private Messages messages;
    @Autowired private Scheduler scheduler;
    private final java.util.Map<UUID, Browser> opening = new java.util.HashMap<>();
    private final java.util.Set<UUID> creating = new java.util.HashSet<>();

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

    static Text worldLabel(BuildScope scope, Messages messages, BackupMetadata row) {
        String world = row.getWorldName();
        return Text.plain(world == null || world.isBlank() ? clean(scope.plain(worldOf(messages, row)))
            : world.replaceAll("\\R", " "));
    }

    private sealed interface Action {}
    private record Page(int number) implements Action {}
    private record Select(BackupMetadata row) implements Action {}
    private enum Button implements Action { BACK, CREATE, PREVIEW, DELETE, RESTORE }
    private record Prompt(UiIntent<Boolean> dialog, ForceRestoreConfirmPage.Ticket ticket, Player target,
                          String world, boolean force) {}
    private record State(List<BackupMetadata> rows, int page, BackupMetadata row, Prompt prompt, Text status) {
        State detail(BackupMetadata selected) { return new State(rows, page, selected, null, null); }
        State ask(Prompt question) { return new State(rows, page, row, question, null); }
    }

    public void open(Player viewer, UUID targetUuid, String targetName) {
        new Browser(viewer, targetUuid, targetName).open();
    }

    private final class Browser {
        private final Player viewer;
        private final UUID owner;
        private final String name;
        private final boolean self;
        private final org.bukkit.World origin;
        private UiSession<Ack> session;

        Browser(Player viewer, UUID owner, String name) {
            this.viewer = viewer;
            this.owner = owner;
            this.name = name;
            self = viewer.getUniqueId().equals(owner);
            origin = viewer.getWorld();
        }

        // Shared chat labels carry colors. Use neutral text on canvas and plain dialog surfaces.
        Text panel(Text value) {
            String plain = PlainTextComponentSerializer.plainText().serialize(messages.render(value, viewer));
            return Text.plain(clean(plain));
        }

        boolean connected() {
            return viewer.isOnline() && Bukkit.getPlayer(viewer.getUniqueId()) == viewer;
        }

        boolean active(boolean restoring) {
            if (!connected()) return false;
            if (viewer.isDead()) send(viewer, "backup.message.player_dead", Arg.string("player", viewer.getName()));
            else if (viewer.getWorld() != origin) send(viewer, "backup.message.viewer_moved");
            else if (!viewer.hasPermission("ultibackup.use")) send(viewer, "backup.message.no_permission");
            else if (self || viewer.hasPermission("ultibackup.admin")) return true;
            else if (restoring) send(viewer, "backup.message.restore_no_permission", Arg.string("permission", "ultibackup.admin"));
            else send(viewer, "backup.message.no_permission");
            return false;
        }

        void open() {
            if (!active(false)) return;
            UUID id = viewer.getUniqueId();
            opening.put(id, this);
            load(1, null).whenCompleteAsync((state, failure) -> {
                if (!opening.remove(id, this) || !active(false)) return;
                if (failure != null) {
                    send(viewer, "backup.gui.list_failed");
                    return;
                }
                session = UiPage.of(state).<Object>view(this::view).onAsync(this::act).show(ui, viewer);
                session.result().thenAcceptAsync(result -> {
                    if (result instanceof UiResult.Closed<?> closed && closed.reason() == CloseReason.UNSUPPORTED
                            && active(false)) session = ui.show(viewer, legacy(state.rows, 0));
                }, scheduler.entity(viewer));
            }, scheduler.global());
        }

        // The details dialog itself is unavailable on these clients. Offer only preview selection.
        Grid legacy(List<BackupMetadata> rows, int page) {
            var grid = Grid.builder(message("backup.gui.title", Arg.string("player", name)), 2);
            if (rows.isEmpty()) grid.set(GridSlot.of(0, 4), GridItem.of(ItemSpec.builder(Material.PAPER)
                .name(message("backup.gui.empty")).build()));
            for (int i = 0; i < 9 && page * 9 + i < rows.size(); i++) {
                var row = rows.get(page * 9 + i);
                grid.set(0, i, ItemSpec.builder(Material.PAPER).name(Text.plain(row.getFormattedTime()))
                    .lore(List.of(reason(row), message("backup.gui.preview"))).build(), click -> {
                        if (!active(false)) { click.session().close(); return; }
                        CompletableFuture.supplyAsync(() -> backupService.getBackup(row.getId()), scheduler.async())
                            .thenAcceptAsync(current -> {
                                if (!click.session().isOpen() || !active(false)) return;
                                if (!row.equals(current)) { send(viewer, "backup.message.not_found"); return; }
                                click.session().close();
                                preview.open(viewer, row);
                            }, scheduler.global());
                    });
            }
            for (int next : new int[]{page - 1, page + 1}) {
                if (next < 0 || next * 9 >= rows.size()) continue;
                grid.set(1, next < page ? 0 : 8, ItemSpec.builder(Material.ARROW)
                    .name(next < page ? message("backup.gui.previous_page") : message("backup.gui.next_page")).build(), click -> {
                        if (active(false)) click.session().update(legacy(rows, next));
                        else click.session().close();
                    });
            }
            return grid.build();
        }

        CompletionStage<State> load(int page, Text status) {
            return CompletableFuture.supplyAsync(() -> {
                var rows = List.copyOf(backupService.getBackups(owner));
                return new State(rows, Math.clamp(page, 1, pages(rows)), null, null, status);
            }, scheduler.async());
        }

        int pages(List<BackupMetadata> rows) {
            return Math.max(1, Math.ceilDiv(rows.size(), ITEMS_PER_PAGE));
        }

        UiIntent<?> view(State s) {
            if (s.prompt != null) return s.prompt.dialog;
            if (s.row != null) return detail(s.row);
            var title = message("backup.gui.title", Arg.string("player", name));
            boolean single = s.rows.size() == 1;
            var amount = Arg.number("count", s.rows.size());
            var count = single ? message("backup.gui.count_one", amount) : message("backup.gui.count", amount);
            var status = s.status == null ? count : s.status;
            var visible = s.rows.stream().skip((long) (s.page - 1) * ITEMS_PER_PAGE).limit(ITEMS_PER_PAGE).toList();
            var plain = Choice.<Action>builder(title).theme(Theme.DARK).columns(2).addBody(panel(status));
            if (pages(s.rows) > 1) plain.addBody(message("backup.gui.page_indicator", Arg.number("current", s.page),
                    Arg.number("total", pages(s.rows))));
            if (visible.isEmpty()) plain.addBody(message("backup.gui.empty"));
            for (var backup : visible) {
                plain.option(ChoiceOption.<Action>builder(new Select(backup), Text.plain(backup.getFormattedTime()))
                    .detail(panel(reason(backup))).build());
            }
            if (s.page > 1) plain.option(new Page(s.page - 1), message("backup.gui.previous_page"));
            if (s.page < pages(s.rows)) plain.option(new Page(s.page + 1), message("backup.gui.next_page"));
            plain.option(Button.CREATE, message("backup.gui.create_new"));
            return SnowPanel.page(panel(title), plain.build(), scope -> {
                var p = new SnowPanel<Action>(scope, 288, visible.isEmpty() ? 117 : 162);
                if (s.status != null) p.result(status);
                else {
                    var player = Arg.string("player", name);
                    p.header(message("backup.panel.title"), single ? message("backup.panel.count_one", player, amount)
                        : message("backup.panel.count", player, amount));
                }
                if (visible.isEmpty()) {
                    p.empty(message("backup.panel.empty"), message("backup.panel.save"));
                    p.button(68, 152, message("backup.gui.create_new"), Kind.PRIMARY, "create", Button.CREATE, status);
                    return p.canvas.build();
                }
                long now = System.currentTimeMillis();
                for (int i = 0; i < visible.size(); i++) {
                    var backup = visible.get(i);
                    Text age = age(Math.max(0, now - backup.getBackupTime()) / 60000);
                    Text hint = message("backup.panel.hint", Arg.text("reason", reason(backup)), Arg.text("age", age));
                    p.card(i, visible.size() == 1 ? 288 : 142, backup, confirmation.shortReason(backup),
                        age, hint, new Select(backup));
                }
                p.button(0, 135, message("backup.gui.create_new"), Kind.PRIMARY, "create", Button.CREATE, status);
                int total = pages(s.rows);
                if (total > 1) {
                    p.pageKey(false, message("backup.gui.previous_page"), s.page > 1 ? new Page(s.page - 1) : null);
                    Text number = Text.plain(s.page + " / " + total);
                    p.label(235 - scope.width(number, FontSize.BODY, false) / 2, 144, number, FontSize.BODY, SnowPanel.WHITE, false);
                    p.pageKey(true, message("backup.gui.next_page"), s.page < total ? new Page(s.page + 1) : null);
                }
                return p.canvas.build();
            });
        }

        Text age(long minutes) {
            if (minutes == 0) return message("backup.panel.now");
            if (minutes < 60) return message("backup.panel.minutes", Arg.number("n", minutes));
            if (minutes < 1440) return message("backup.panel.hours", Arg.number("n", minutes / 60));
            return message("backup.panel.days", Arg.number("n", minutes / 1440));
        }

        Text reason(BackupMetadata backup) { return message(backup.getReasonKey()); }

        Layout<Action> detail(BackupMetadata backup) {
            String id = backup.getId();
            Text world = message("backup.gui.world", Arg.text("world", worldOf(messages, backup)));
            String position = String.format("%.1f, %.1f, %.1f", backup.getLocationX(), backup.getLocationY(), backup.getLocationZ());
            var info = List.of(message("backup.gui.reason", Arg.text("reason", panel(reason(backup)))),
                world, message("backup.gui.location", Arg.string("location", position)),
                message("backup.gui.level", Arg.number("level", backup.getExpLevel())));
            var plain = Choice.<Action>builder(confirmation.summary(backup)).theme(Theme.DARK).body(info)
                .option(Button.BACK, message("backup.gui.back")).option(Button.PREVIEW, message("backup.gui.preview"))
                .option(ChoiceOption.<Action>builder(Button.DELETE, message("backup.gui.delete")).tone(Tone.DANGER).build());
            boolean restore = backupService.mayRestore(viewer, self);
            if (restore) plain.option(Button.RESTORE, message("backup.gui.restore"));
            Text title = message("backup.panel.detail");
            return SnowPanel.page(title, plain.build(), scope -> {
                var p = new SnowPanel<Action>(scope, 288, 144);
                p.header(title, Text.plain(backup.getPlayerName()));
                p.summary(backup, confirmation.shortReason(backup));
                p.label(8, 72, p.fit(message("backup.panel.world"), 48, BODY, false), BODY, MUTED, false);
                Text level = p.fit(message("backup.panel.level", Arg.number("level", backup.getExpLevel())), 90, BODY, false);
                int width = 212 - scope.width(level, BODY, false);
                Text value = worldLabel(scope, messages, backup);
                p.canvas.at(60, 72, Node.hover(value, world, Node.<Action>stack(width, 10, List.of(
                    Node.at(0, 0, Node.<Action>text(value).size(BODY).color(WHITE).overflow(Node.Overflow.ELLIPSIS))))));
                p.right(280, 72, level, BODY, ICE, false);
                p.label(8, 90, p.fit(message("backup.panel.position"), 48, BODY, false), BODY, MUTED, false);
                p.label(60, 90, Text.plain(position), BODY, WHITE, false);
                p.rect(0, 109, 288, 1, 0x42506b);
                p.button(0, 56, message("backup.gui.back"), Kind.QUIET, "back", Button.BACK, message("backup.gui.back"));
                p.button(60, 70, message("backup.gui.preview"), Kind.PRIMARY, "preview-" + id, Button.PREVIEW, reason(backup));
                p.button(140, 67, message("backup.gui.delete"), Kind.WEAK, "delete-" + id, Button.DELETE, confirmation.summary(backup));
                if (restore) p.button(211, 77, message("backup.gui.restore"), Kind.QUIET,
                    "restore-" + id, Button.RESTORE, confirmation.summary(backup));
                return p.canvas.build();
            });
        }

        CompletionStage<Optional<State>> act(State s, Object action) {
            boolean restoring = action == Button.RESTORE || s.prompt != null && s.prompt.target != null;
            if (!active(restoring)) return completedFuture(UiPage.end());
            if (action instanceof Page(int page)) return completedFuture(UiPage.next(
                new State(s.rows, page, null, null, null)));
            if (action instanceof Select(BackupMetadata row)) return completedFuture(UiPage.next(s.detail(row)));
            if (action == Button.BACK) return completedFuture(UiPage.next(s.detail(null)));
            if (action == Button.CREATE) return create(s);
            if (s.prompt != null && !Boolean.TRUE.equals(action)) {
                if (s.prompt.target != null) send(viewer, "backup.message.restore_cancelled");
                return completedFuture(UiPage.next(s.detail(s.row)));
            }
            if (action == Button.DELETE || s.prompt != null && s.prompt.target == null) return delete(s);
            return CompletableFuture.supplyAsync(() -> {
                if (!s.row.equals(backupService.getBackup(s.row.getId()))) return null;
                return action == Button.RESTORE ? backupService.checkFile(s.row) : BackupService.FileCheck.VERIFIED;
            }, scheduler.async()).thenComposeAsync(check -> {
                if (!session.isOpen() || !active(restoring)) return completedFuture(UiPage.end());
                if (check == null) return refresh(s, message("backup.message.not_found"));
                if (action == Button.PREVIEW) {
                    preview.open(viewer, s.row);
                } else if (action == Button.RESTORE) {
                    return askRestore(s, check);
                } else if (Boolean.TRUE.equals(action) && s.prompt != null
                        && confirmation.available(viewer, s.prompt.target, s.row)) {
                    if (!confirmation.consume(s.prompt.ticket)) return refresh(s, message("backup.message.not_found"));
                    Text status = confirmation.restore(viewer, s.prompt.target, s.row, s.prompt.world, s.prompt.force);
                    if (status != null) ui.show(viewer, Notice.builder(confirmation.summary(s.row)).theme(Theme.DARK).addBody(panel(status)).build());
                }
                return completedFuture(UiPage.end());
            }, scheduler.entity(viewer));
        }

        CompletionStage<Optional<State>> askRestore(State s, BackupService.FileCheck check) {
            Player target = confirmation.allowedTarget(viewer, s.row);
            if (target == null) return completedFuture(UiPage.end());
            if (check == BackupService.FileCheck.UNAVAILABLE) {
                send(viewer, "backup.message.file_unavailable");
                return completedFuture(UiPage.end());
            }
            String world = target.getWorld().getName();
            boolean verified = check == BackupService.FileCheck.VERIFIED;
            boolean cross = !world.equals(s.row.getWorldName());
            if (!verified && !cross) {
                send(viewer, "backup.message.checksum_failed");
                send(viewer, "backup.message.checksum_hint");
            }
            boolean force = !verified || cross;
            return completedFuture(UiPage.next(s.ask(new Prompt(confirmation.prompt(s.row, world, verified, force),
                confirmation.ticket(s.row), target, world, force))));
        }

        CompletionStage<Optional<State>> create(State s) {
            Player target = Bukkit.getPlayer(owner);
            if (target == null || !target.isOnline()) return refresh(s,
                message("backup.message.player_offline", Arg.string("player", name)));
            if (target.isDead()) return refresh(s, message("backup.message.player_dead", Arg.string("player", name)));
            if (creating.contains(owner)) return refresh(s, message("backup.gui.pending"));
            Text error = self ? command.claimCreate(viewer) : null;
            if (error != null) return refresh(s, error);
            var result = new CompletableFuture<BackupMetadata>();
            backupService.createBackupAsync(target, "MANUAL", result::complete);
            creating.add(owner);
            result.whenComplete((row, failure) -> creating.remove(owner));
            return result.thenCompose(row -> refresh(s, row == null
                ? message("backup.message.create_failed") : message("backup.message.created")));
        }

        CompletionStage<Optional<State>> delete(State s) {
            if (!viewer.hasPermission("ultibackup.delete") && !viewer.hasPermission("ultibackup.admin")) {
                return refresh(s, message("backup.message.no_permission"));
            }
            if (s.prompt == null) {
                var confirm = confirmation.deletePrompt(s.row);
                return completedFuture(UiPage.next(s.ask(new Prompt(confirm, confirmation.ticket(s.row), null, null, false))));
            }
            if (!confirmation.consume(s.prompt.ticket)) return refresh(s, message("backup.message.not_found"));
            var result = new CompletableFuture<Boolean>();
            backupService.deleteBackupAsync(s.row, result::complete);
            return result.thenCompose(deleted -> refresh(s, message(deleted ? "backup.message.deleted" : "backup.message.not_found")));
        }

        CompletionStage<Optional<State>> refresh(State s, Text status) {
            if (connected()) messages.send(viewer, status);
            if (!session.isOpen() || !active(false)) return completedFuture(UiPage.end());
            return load(s.page, status).thenApply(UiPage::next);
        }
    }
}
