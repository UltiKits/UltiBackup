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
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import java.nio.charset.StandardCharsets;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.block.ShulkerBox;
import net.kyori.adventure.text.TranslatableComponent;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import io.papermc.paper.inventory.tooltip.TooltipContext;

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
    private static final int PAGE_SIZE = 9;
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
        var initial = load(viewer, row);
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
                    return java.util.Optional.of(new State(page, state.content));
                }, scheduler.global());
        }).show(ui, viewer);
    }

    private State load(Player viewer, BackupMetadata row) {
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
        return new State(new Page(Section.INVENTORY, 0), content);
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

    private record SectionItems(List<ItemStack> items, Text notice) {}

    private SectionItems contents(BackupContent content, Section section) {
        ItemStack[] source = switch (section) {
            case INVENTORY -> content.getInventoryItems();
            case ARMOR -> content.getArmorItems();
            case ENDER_CHEST -> content.getEnderchestItems();
        };
        String saved = switch (section) {
            case INVENTORY -> content.getInventoryContents();
            case ARMOR -> content.getArmorContents();
            case ENDER_CHEST -> content.getEnderchestContents();
        };
        boolean unreadable = saved != null && !saved.isEmpty() && source == null;
        ItemStack[] items = source == null ? new ItemStack[DISPLAY_SLOTS] : Arrays.copyOf(source, DISPLAY_SLOTS);
        if (section == Section.ARMOR) {
            items[44] = content.getOffhandItemStack();
            String hand = content.getOffhandItem();
            unreadable |= hand != null && !hand.isEmpty() && items[44] == null;
        }
        var values = Arrays.stream(items).map(item -> item == null ? ItemStack.empty() : item).toList();
        Text notice = unreadable ? message("backup.preview.unreadable")
            : saved == null ? message("backup.preview.not_saved") : null;
        return new SectionItems(values, notice);
    }

    private Text plainReason(BackupMetadata row, Player viewer) {
        var reason = Text.of(messages.key(row.getReasonKey()));
        return Text.plain(PlainTextComponentSerializer.plainText().serialize(messages.render(reason, viewer)));
    }

    private Layout<Page> view(Player viewer, BackupMetadata row, State state) {
        var content = state.content;
        Section selected = state.page.section;
        var sectionItems = contents(content, selected);
        var items = sectionItems.items;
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
        Text notice = sectionItems.notice != null ? sectionItems.notice : visible.isEmpty() ? message("backup.preview.empty") : null;
        if (notice != null) plain.addBody(notice);
        var hints = new java.util.HashMap<Integer, Component>();
        for (int i : slots) {
            Text slot = selected == Section.ARMOR && i == 44 ? message("backup.preview.offhand")
                : Text.plain(String.format(Locale.ROOT, "%02d", i + 1));
            var item = items.get(i);
            var hint = describe(viewer, item, slot);
            hints.put(i, safe(hint, true));
            if (visible.contains(i)) {
                var label = safe(label(viewer, item, slot, true), false);
                plain.addBody(Text.literal(label.hoverEvent(hint)));
            }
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
                var value = info.get(i);
                p.label(i == 2 ? 147 : 5, i == 3 ? 38 : 28, p.fit(value, width, SMALL, false), SMALL, MUTED, false);
            }
            var tabs = new SnowPanel<Page>(scope, 288, 23);
            for (Section tab : Section.values()) {
                tabs.button(tab.ordinal() * 97, 94, labels.get(tab), tab == selected ? Kind.PRIMARY : Kind.QUIET,
                    "tab-" + tab, Page.tab(tab), labels.get(tab));
            }
            p.canvas.at(0, 49, tabs.canvas.build());
            if (notice != null) p.label(8, 100, p.fit(notice, 272, BODY, false), BODY, MUTED, false);
            if (slots.isEmpty()) return p.canvas.build();
            int count = switch (selected) { case INVENTORY -> 36; case ARMOR -> 5; case ENDER_CHEST -> 27; };
            for (int pos = 0; pos < count; pos++) {
                int source = switch (selected) {
                    case INVENTORY -> (pos + 9) % 36;
                    case ARMOR -> pos == 4 ? 44 : 3 - pos;
                    case ENDER_CHEST -> pos;
                };
                int x = (pos % 9) * 32 + (selected == Section.ARMOR ? 65 : 1);
                int y = 69 + pos / 9 * 22 + (pos >= 27 ? 4 : 0);
                p.tile(x, y, 30, 21, CARD);
                var item = items.get(source);
                if (item.isEmpty()) continue;
                // The renderer repeats the hint for each hit region. Keep it on the icon only.
                var cell = new SnowPanel<Page>(scope, 17, 16);
                cell.canvas.at(0, 0, PreviewIcons.draw(item.getType()));
                if (item.getAmount() > 1) {
                    Text amount = Text.plain(String.valueOf(item.getAmount()));
                    int left = Math.max(0, 16 - scope.width(amount, SMALL, false));
                    cell.rect(left, 8, 16 - left, 8, INK);
                    cell.label(left, 8, amount, SMALL, WHITE, false);
                }
                var hint = hints.get(source);
                p.canvas.at(x + 7, y + 2, Node.hover(Text.plain(String.valueOf(source + 1)), Text.literal(hint), cell.canvas.build()));
            }
            return p.canvas.build();
        });
    }

    private Component label(Player viewer, ItemStack item, Text slot, boolean brief) {
        var meta = item.getItemMeta();
        var name = meta.hasDisplayName() ? meta.displayName() : meta.hasItemName() ? meta.itemName() : null;
        var text = Component.text();
        if (slot != null) text.append(messages.render(slot, viewer)).append(Component.text(" · "));
        text.append(Component.text(item.getAmount() + " × ")).append(Component.translatable(item.getType().translationKey()));
        if (name != null) {
            if (brief) {
                String raw = PlainTextComponentSerializer.plainText().serialize(name);
                if (raw.codePointCount(0, raw.length()) > 40)
                    name = name instanceof net.kyori.adventure.text.TextComponent literal
                        && literal.content().codePointCount(0, literal.content().length()) > 40
                        ? Component.text(literal.content().substring(0, literal.content().offsetByCodePoints(0, 40)) + "...", literal.style())
                        : Component.text("...");
            }
            text.append(Component.text(" · ")).append(name);
        }
        return text.build();
    }

    Component describe(Player viewer, ItemStack item, Text slot) {
        var meta = item.getItemMeta();
        var text = Component.text().append(label(viewer, item, slot, false));
        if (meta instanceof Damageable damage) {
            int max = damage.hasMaxDamage() ? damage.getMaxDamage() : item.getType().getMaxDurability();
            if (max > 0) text.append(Component.text(" · " + (max - damage.getDamage()) + "/" + max));
        }
        List<Component> lore = meta.hasLore() ? meta.lore() : List.of();
        int omitted = Math.max(0, lore.size() - 20);
        ItemStack display = item;
        if (omitted > 0) {
            display = item.clone();
            display.lore(lore.subList(0, 20));
        }
        // Containers use the longer list below instead of the vanilla five-stack summary.
        var lines = meta instanceof BundleMeta || item.getType().name().endsWith("SHULKER_BOX")
            ? List.<Component>of() : tooltip(display, viewer);
        if (lines.isEmpty()) {
            meta.getEnchants().forEach((key, level) -> text.appendNewline().append(key.displayName(level)));
            if (meta instanceof EnchantmentStorageMeta book)
                book.getStoredEnchants().forEach((key, level) -> text.appendNewline().append(key.displayName(level)));
            lore.stream().limit(20).forEach(line -> text.appendNewline().append(line));
        } else {
            // Keep specialized names (potions, written books, heads) from the server.
            var first = lines.getFirst();
            boolean duplicate = first instanceof TranslatableComponent t && t.key().equals(item.getType().translationKey())
                && t.arguments().isEmpty() && t.children().isEmpty();
            lines.stream().skip(duplicate ? 1 : 0).limit(40).forEach(line -> text.appendNewline().append(line));
            omitted += Math.max(0, lines.size() - (duplicate ? 41 : 40));
        }
        if (omitted > 0) text.appendNewline().append(messages.render(omitted == 1
            ? message("backup.preview.one_more_line") : message("backup.preview.more_lines", Arg.number("count", omitted)), viewer));
        List<ItemStack> contents = List.of();
        if (meta instanceof BundleMeta bundle) contents = bundle.getItems();
        if (meta instanceof BlockStateMeta block && block.hasBlockState() && block.getBlockState() instanceof ShulkerBox box)
            contents = Arrays.stream(box.getSnapshotInventory().getContents()).filter(i -> i != null && !i.isEmpty()).toList();
        int budget = 2400;
        for (int i = 0; i < contents.size(); i++) {
            var child = contents.get(i);
            var line = safe(label(viewer, child, null, false), false);
            if (i >= 10 || (budget -= bytes(line)) < 0) {
                text.appendNewline().append(Component.translatable("item.container.more_items",
                    Component.text(contents.size() - i)));
                break;
            }
            text.appendNewline().append(line);
        }
        return safe(text.build(), false);
    }

    private static List<Component> tooltip(ItemStack item, Player viewer) {
        try {
            return item.computeTooltipLines(TooltipContext.create(), viewer);
        } catch (RuntimeException unavailable) {
            // A stack without a server tooltip can still show its stored enchantments and lore.
            return List.of();
        }
    }

    private static int bytes(Component value) {
        return GsonComponentSerializer.gson().serialize(value).getBytes(StandardCharsets.UTF_8).length;
    }

    // Keep the client's translations and colors, including nested translation arguments.
    private static Component safe(Component value, boolean packed) {
        value = value.clickEvent(null).hoverEvent(null).insertion(null);
        if (packed) {
            for (var style : List.of(TextDecoration.ITALIC, TextDecoration.UNDERLINED, TextDecoration.STRIKETHROUGH))
                if (value.hasDecoration(style)) value = value.decoration(style, false);
        }
        if (value instanceof TranslatableComponent t && !t.arguments().isEmpty())
            value = t.arguments(t.arguments().stream().map(arg ->
                arg.value() instanceof Component c ? safe(c, packed) : arg).toList());
        return value.children(value.children().stream().map(child -> safe(child, packed)).toList());
    }

    private Text message(String path, Arg... arguments) {
        return Text.of(messages.key(path), arguments);
    }
}
