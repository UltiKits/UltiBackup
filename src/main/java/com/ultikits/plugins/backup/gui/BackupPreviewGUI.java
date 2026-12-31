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
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.ui.layout.Node;
import com.ultikits.ultitools.ui.layout.Theme;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.block.ShulkerBox;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.TextComponent;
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
        var initial = load(viewer, row, new Page(Section.INVENTORY, 0));
        if (initial == null) return null;
        var pages = UiPage.of(initial).<Page>view(state -> view(viewer, row, state)).onAsync((state, page) -> {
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
        });
        var session = pages.show(ui, viewer);
        session.result().thenAcceptAsync(result -> {
            if (result instanceof UiResult.Closed<?> closed && closed.reason() == CloseReason.UNSUPPORTED
                    && viewer.getWorld() == origin && allowed(viewer, row)) {
                var slots = ui.container(ContainerSpec.template(DISPLAY_SLOTS).build());
                slots.setReadOnly(true);
                slots.load(contents(initial.content, Section.INVENTORY));
                var chest = ui.show(viewer, grid(slots, row, initial, pages));
                chest.result().thenRun(slots::end);
            }
        }, scheduler.entity(viewer));
        return session;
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

    private Text tabLabel(Section section) {
        return message(section.label);
    }

    private Text reason(BackupMetadata row) {
        return message(row.getReasonKey());
    }

    private Text plainReason(BackupMetadata row, Player viewer) {
        var reason = reason(row);
        return Text.plain(PlainTextComponentSerializer.plainText().serialize(messages.render(reason, viewer)));
    }

    private UiIntent<Page> view(Player viewer, BackupMetadata row, State state) {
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
            var label = tabLabel(section);
            if (section == selected) label = Text.literal(Component.text("✓ ").append(messages.render(label, viewer)));
            labels.put(section, label);
            plain.option(Page.tab(section), label);
        }
        var empty = message("backup.preview.empty");
        if (visible.isEmpty()) plain.addBody(empty);
        var hints = new java.util.HashMap<Integer, Component>();
        for (int i : slots) {
            Text slot = selected == Section.ARMOR && i == 44 ? message("backup.preview.offhand")
                : Text.plain(String.format(Locale.ROOT, "%02d", i + 1));
            var hint = describe(viewer, items.get(i), slot);
            hints.put(i, hint);
            if (visible.contains(i)) {
                String label = plain(hint).lines().findFirst().orElse("");
                plain.addBody(Text.literal(Component.text(shortLabel(label)).hoverEvent(hint)));
            }
        }
        Text number = Text.plain((index + 1) + " / " + total);
        var previous = message("backup.gui.previous_page");
        var next = message("backup.gui.next_page");
        if (total > 1) plain.addBody(number);
        if (index > 0) plain.option(new Page(selected, index - 1), previous);
        if (index + 1 < total) plain.option(new Page(selected, index + 1), next);
        // Avoid sending one enormous panel for inventories full of named container contents.
        if (hints.values().stream().mapToLong(h -> plain(h).getBytes(java.nio.charset.StandardCharsets.UTF_8).length).sum() > 24000)
            return plain.build();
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
            if (slots.isEmpty()) {
                p.label(8, 93, empty, BODY, MUTED, false);
                return p.canvas.build();
            }
            int count = switch (selected) { case INVENTORY -> 36; case ARMOR -> 5; case ENDER_CHEST -> 27; };
            for (int pos = 0; pos < count; pos++) {
                int source = switch (selected) {
                    case INVENTORY -> (pos + 9) % 36;
                    case ARMOR -> pos == 4 ? 44 : 3 - pos;
                    case ENDER_CHEST -> pos;
                };
                int x = (pos % 9) * 32 + (selected == Section.ARMOR ? 65 : 1);
                int y = 69 + pos / 9 * 22 + (pos >= 27 ? 4 : 0);
                var cell = new SnowPanel<Page>(scope, 30, 21);
                cell.tile(0, 0, 30, 21, CARD);
                var item = items.get(source);
                if (item.isEmpty()) {
                    p.canvas.at(x, y, cell.canvas.build());
                    continue;
                }
                cell.canvas.at(7, 2, PreviewIcons.draw(item.getType()));
                if (item.getAmount() > 1) {
                    Text amount = Text.plain(String.valueOf(item.getAmount()));
                    int left = 29 - scope.width(amount, SMALL, false);
                    cell.rect(left - 1, 12, 31 - left, 9, INK);
                    cell.label(left, 12, amount, SMALL, WHITE, false);
                }
                var hint = hints.get(source);
                p.canvas.at(x, y, Node.hover(Text.plain(type(item)), Text.literal(hint), cell.canvas.build()));
            }
            return p.canvas.build();
        });
    }

    Component describe(Player viewer, ItemStack item, Text slot) {
        var meta = item.getItemMeta();
        var name = meta.hasDisplayName() ? meta.displayName() : meta.hasItemName() ? meta.itemName() : null;
        String type = type(item);
        var text = Component.text().append(messages.render(slot, viewer)).append(Component.text(" · " + item.getAmount() + " × "))
            .append(Component.text(type));
        if (name != null) text.append(Component.text(" · ")).append(name);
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
        if (meta instanceof BundleMeta bundle) bundle.getItems().forEach(child -> appendItem(text, child));
        if (meta instanceof BlockStateMeta block && block.hasBlockState() && block.getBlockState() instanceof ShulkerBox box)
            Arrays.stream(box.getSnapshotInventory().getContents()).forEach(child -> appendItem(text, child));
        return Component.text(plain(text.build()));
    }

    private static void appendItem(TextComponent.Builder text, ItemStack child) {
        if (child == null || child.isEmpty()) return;
        text.appendNewline().append(Component.text("  " + child.getAmount() + " × " + type(child)));
        var meta = child.getItemMeta();
        if (meta.hasDisplayName()) text.append(Component.text(" · ")).append(meta.displayName());
        else if (meta.hasItemName()) text.append(Component.text(" · ")).append(meta.itemName());
    }

    private static String type(ItemStack item) {
        return item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    // Never flatten client translation keys or carry saved interactions/decorations into a panel.
    private static String plain(Component value) {
        if (value instanceof TextComponent text && value.children().isEmpty()) return text.content();
        var result = new StringBuilder();
        if (value instanceof TranslatableComponent translated) {
            String key = translated.key();
            result.append(translated.fallback() != null ? translated.fallback()
                : key.substring(key.lastIndexOf('.') + 1).replace('_', ' '));
            for (var arg : translated.arguments())
                result.append(' ').append(arg.value() instanceof Component c ? plain(c) : arg.value());
        } else {
            result.append(PlainTextComponentSerializer.plainText().serialize(value.children(List.of())));
        }
        value.children().forEach(child -> result.append(plain(child)));
        return result.toString();
    }

    private static String shortLabel(String value) {
        int width = 0;
        for (int i = 0; i < value.length();) {
            int cp = value.codePointAt(i);
            width += cp < 128 ? 6 : 12;
            if (width > 180) return value.substring(0, i) + "...";
            i += Character.charCount(cp);
        }
        return value;
    }

    private Grid grid(SlotContainer slots, BackupMetadata row, State state, UiPage<State, Page> pages) {
        var content = state.content;
        var selected = state.page.section;
        Grid.Builder grid = Grid.builder(message("backup.preview.title", Arg.string("time", row.getFormattedTime())), 6);
        grid.bindRange(0, 0, DISPLAY_SLOTS, slots, 0, BindingMode.VIEW);
        ItemSpec filler = ItemSpec.builder(Material.GRAY_STAINED_GLASS_PANE).name(Text.plain(" ")).build();
        for (int column = 0; column < 9; column++) {
            grid.set(GridSlot.of(5, column), GridItem.of(filler));
        }
        for (Section section : Section.values()) {
            Material material = section == selected ? Material.LIME_STAINED_GLASS_PANE : Material.WHITE_STAINED_GLASS_PANE;
            grid.set(5, section.ordinal(), ItemSpec.builder(material).name(tabLabel(section)).build(), click -> {
                var session = click.session();
                pages.on(state, Page.tab(section)).thenAccept(next -> {
                    if (!session.isOpen()) return;
                    if (next.isEmpty()) {
                        session.close();
                        return;
                    }
                    slots.load(contents(next.get().content, section));
                    session.update(grid(slots, row, next.get(), pages));
                });
            });
        }
        if (IntStream.range(0, DISPLAY_SLOTS).allMatch(i -> slots.get(i).isEmpty()))
            grid.set(GridSlot.of(5, 6), GridItem.of(ItemSpec.builder(Material.BARRIER).name(message("backup.preview.empty")).build()));
        grid.set(GridSlot.of(5, 4), GridItem.of(ItemSpec.builder(Material.PAPER)
            .name(message("backup.preview.info"))
            .lore(List.of(message("backup.preview.info_time", Arg.string("time", row.getFormattedTime())),
                message("backup.preview.info_reason", Arg.text("reason", reason(row))),
                content.isExperienceCaptured()
                    ? message("backup.preview.info_level", Arg.number("level", content.getExpLevel()))
                    : message("backup.preview.info_level_not_saved"),
                message("backup.preview.info_world", Arg.text("world", BackupGUI.worldOf(messages, row)))))
            .build()));
        grid.set(5, 8, ItemSpec.builder(Material.RED_STAINED_GLASS_PANE)
            .name(message("backup.preview.close")).build(), click -> click.session().close());
        return grid.build();
    }

    private Text message(String path, Arg... arguments) {
        return Text.of(messages.key(path), arguments);
    }
}
