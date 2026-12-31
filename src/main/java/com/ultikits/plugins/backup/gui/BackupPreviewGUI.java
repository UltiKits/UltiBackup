package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.entity.BackupContent;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.text.ConsoleText;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.scheduling.Scheduler;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.*;
import com.ultikits.ultitools.ui.layout.Node;
import com.ultikits.ultitools.ui.layout.Theme;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.PotionMeta;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import static com.ultikits.plugins.backup.gui.SnowPanel.*;
import static com.ultikits.ultitools.ui.layout.FontSize.*;

@Service
public class BackupPreviewGUI {
    private static final int DISPLAY_SLOTS = 45;

    @Autowired private UltiToolsPlugin plugin;
    @Autowired private BackupService backupService;
    @Autowired private UiService ui;
    @Autowired private Messages messages;

    @Autowired private Scheduler scheduler;
    private static final int PAGE_SIZE = 4;
    private record Page(Section section, int index) {
        // A tab and Previous can both lead to the first page. Choice values must remain distinct.
        static Page tab(Section section) { return new Page(section, -1); }
    }
    private record State(Page page, BackupContent content) {}

    private boolean allowed(Player viewer, BackupMetadata row) {
        if (!viewer.isOnline() || Bukkit.getPlayer(viewer.getUniqueId()) != viewer || viewer.isDead()) return false;
        if (viewer.hasPermission("ultibackup.use") && (viewer.getUniqueId().toString().equals(row.getPlayerUuid())
                || viewer.hasPermission("ultibackup.admin"))) return true;
        messages.send(viewer, messages.key("backup.message.no_permission"));
        return false;
    }

    public UiSession<Ack> open(Player viewer, BackupMetadata row) {
        if (!allowed(viewer, row)) return null;
        var origin = viewer.getWorld();
        var initial = load(viewer, row, new Page(Section.INVENTORY, 0));
        if (initial == null) return null;
        return UiPage.of(initial).<Page>view(state -> view(viewer, row, state)).onAsync((state, page) -> {
            if (viewer.getWorld() != origin || !allowed(viewer, row)) return CompletableFuture.completedFuture(UiPage.end());
            return CompletableFuture.supplyAsync(() -> backupService.getBackup(row.getId()), scheduler.async())
                .thenApplyAsync(current -> {
                    if (viewer.getWorld() != origin || !allowed(viewer, row)) return UiPage.<State>end();
                    if (!row.equals(current)) {
                        messages.send(viewer, messages.key("backup.message.not_found"));
                        return UiPage.end();
                    }
                    return java.util.Optional.ofNullable(load(viewer, row, page));
                }, scheduler.global());
        }).show(ui, viewer);
    }

    private State load(Player viewer, BackupMetadata row, Page page) {
        BackupContent content = backupService.loadBackupContent(row);
        if (content == null) {
            messages.send(viewer, messages.key("backup.message.load_failed"));
            return null;
        }
        BackupContent.UnreadablePartException unreadable = content.findUnreadablePart();
        if (unreadable != null) {
            plugin.getLogger().warn(unreadable, ConsoleText.render(messages, "backup.log.preview_unreadable",
                Arg.string("id", String.valueOf(row.getId())), Arg.string("part", unreadable.getPart())));
        }
        return new State(page, content);
    }

    private enum Section {
        INVENTORY("backup.preview.tab_inventory"),
        ARMOR("backup.preview.tab_armor"),
        ENDER_CHEST("backup.preview.tab_enderchest");

        private final String label;

        Section(String label) {
            this.label = label;
        }
    }

    private List<ItemStack> contents(BackupContent content, Section section) {
        ItemStack[] source = switch (section) {
            case INVENTORY -> content.getInventoryItems();
            case ARMOR -> content.getArmorItems();
            case ENDER_CHEST -> content.getEnderchestItems();
        };
        ItemStack[] items = source == null ? new ItemStack[DISPLAY_SLOTS] : Arrays.copyOf(source, DISPLAY_SLOTS);
        if (section == Section.ARMOR) {
            items[44] = content.getOffhandItemStack();
        }
        return Arrays.stream(items).map(item -> item == null ? ItemStack.empty() : item).toList();
    }

    private Text plainReason(BackupMetadata row, Player viewer) {
        var reason = Text.of(messages.key(row.getReasonKey()));
        return Text.plain(PlainTextComponentSerializer.plainText().serialize(messages.render(reason, viewer)));
    }

    private Layout<Page> view(Player viewer, BackupMetadata row, State state) {
        var content = state.content;
        Section selected = state.page.section;
        var items = contents(content, selected);
        var slots = IntStream.range(0, DISPLAY_SLOTS).filter(i -> !items.get(i).isEmpty()).boxed().toList();
        int total = Math.max(1, Math.ceilDiv(slots.size(), PAGE_SIZE));
        int index = Math.clamp(state.page.index, 0, total - 1);
        var visible = slots.subList(index * PAGE_SIZE, Math.min(slots.size(), (index + 1) * PAGE_SIZE));
        var title = message("backup.preview.title", Arg.string("time", row.getFormattedTime()));
        var info = List.of(message("backup.preview.info_time", Arg.string("time", row.getFormattedTime())),
            message("backup.preview.info_reason", Arg.text("reason", plainReason(row, viewer))),
            content.isExperienceCaptured() ? message("backup.preview.info_level", Arg.number("level", content.getExpLevel()))
                : message("backup.preview.info_level_not_saved"),
            message("backup.preview.info_world", Arg.text("world", BackupGUI.worldOf(messages, row))));
        var plain = Choice.<Page>builder(title).theme(Theme.DARK).columns(3).summary(message("backup.preview.info")).body(info)
            .cancel(message("backup.preview.close"));
        var labels = new java.util.EnumMap<Section, Text>(Section.class);
        for (Section section : Section.values()) {
            var label = message(section.label);
            if (section == selected) label = Text.literal(Component.text("✓ ").append(messages.render(label, viewer)));
            labels.put(section, label);
            plain.option(Page.tab(section), label);
        }
        var empty = message("backup.preview.empty");
        if (visible.isEmpty()) plain.addBody(empty);
        var lines = visible.stream().map(i -> describe(viewer, items.get(i), selected == Section.ARMOR && i == 44
            ? message("backup.preview.offhand") : Text.plain(String.format(Locale.ROOT, "%02d", i + 1)))).toList();
        for (var line : lines) {
            var body = Component.text().append(line).applyDeep(part -> part.color(null)).build();
            plain.addBody(Text.literal(body.hoverEvent(line)));
        }
        Text number = Text.plain((index + 1) + " / " + total);
        var previous = message("backup.gui.previous_page");
        var next = message("backup.gui.next_page");
        if (total > 1) plain.addBody(number);
        if (index > 0) plain.option(new Page(selected, index - 1), previous);
        if (index + 1 < total) plain.option(new Page(selected, index + 1), next);
        return SnowPanel.page(title, plain.build(), scope -> {
            var p = new SnowPanel<Page>(scope, 288, 162);
            p.header(title, Text.plain(row.getFormattedTime()));
            for (int i = 1; i <= 3; i++) {
                int width = i == 3 ? 278 : 136;
                var value = Text.plain(scope.plain(info.get(i)).replaceAll("\\R", " "));
                if (scope.width(value, SMALL, false) > width) throw new IllegalArgumentException("Use wrapping dialog");
                p.label(i == 2 ? 147 : 5, i == 3 ? 38 : 28, value, SMALL, MUTED, false);
            }
            var tabs = new SnowPanel<Page>(scope, 288, 23);
            for (Section tab : Section.values()) {
                tabs.button(tab.ordinal() * 97, 94, labels.get(tab), tab == selected ? Kind.PRIMARY : Kind.QUIET,
                    "tab-" + tab, Page.tab(tab), labels.get(tab));
            }
            p.canvas.at(0, 49, tabs.canvas.build());
            if (visible.isEmpty()) p.label(8, 93, empty, BODY, MUTED, false);
            for (int i = 0; i < visible.size(); i++) {
                var card = new SnowPanel<Page>(scope, 288, 16);
                card.tile(0, 0, 288, 16, CARD);
                var item = items.get(visible.get(i));
                card.canvas.at(3, 0, Node.icon(UiIcon.item(item.getType()), 16));
                var label = Text.plain(PlainTextComponentSerializer.plainText().serialize(lines.get(i)).lines().findFirst().orElse(""));
                card.label(24, 4, p.fit(label, 258, BODY, false), BODY, WHITE, false);
                p.canvas.at(0, 69 + i * 17, Node.hover(label, Text.literal(lines.get(i)), card.canvas.build()));
            }
            if (total > 1) {
                p.pageKey(91, false, previous, index > 0 ? new Page(selected, index - 1) : null);
                p.label(144 - scope.width(number, BODY, false) / 2, 144, number, BODY, WHITE, false);
                p.pageKey(170, true, next, index + 1 < total ? new Page(selected, index + 1) : null);
            }
            return p.canvas.build();
        });
    }

    Component describe(Player viewer, ItemStack item, Text slot) {
        var meta = item.getItemMeta();
        var name = meta.hasDisplayName() ? meta.displayName() : meta.hasItemName() ? meta.itemName() : null;
        String type = item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        var text = Component.text().append(messages.render(slot, viewer)).append(Component.text(" · " + item.getAmount() + " × "))
            .append(name == null ? Component.text(type) : name)
            .appendNewline().append(Component.translatable(item.translationKey()));
        if (meta instanceof Damageable damage) {
            int max = damage.hasMaxDamage() ? damage.getMaxDamage() : item.getType().getMaxDurability();
            if (max > 0) text.append(Component.text(" · " + (max - damage.getDamage()) + "/" + max));
        }
        meta.getEnchants().forEach((key, level) -> text.appendNewline().append(key.displayName(level)));
        if (meta instanceof EnchantmentStorageMeta book)
            book.getStoredEnchants().forEach((key, level) -> text.appendNewline().append(key.displayName(level)));
        if (meta instanceof PotionMeta potion) {
            var effects = new java.util.ArrayList<>(potion.getCustomEffects());
            if (potion.getBasePotionType() != null) effects.addAll(potion.getBasePotionType().getPotionEffects());
            effects.forEach(effect -> text.appendNewline().append(Component.translatable(effect.getType().translationKey()))
                .append(Component.text(" " + (effect.getAmplifier() + 1) + " · " + effect.getDuration() / 20 + "s")));
        }
        if (meta.hasLore()) meta.lore().forEach(line -> text.appendNewline().append(line));
        // Saved item names and lore must not introduce actions into the dialog.
        return text.applyDeep(part -> part.clickEvent(null).hoverEvent(null).insertion(null)).build();
    }

    private Text message(String path, Arg... arguments) {
        return Text.of(messages.key(path), arguments);
    }
}
