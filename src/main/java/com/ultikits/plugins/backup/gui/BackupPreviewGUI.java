package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.entity.BackupContent;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.text.ConsoleText;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.Service;
import com.ultikits.ultitools.item.ItemSpec;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.ui.BindingMode;
import com.ultikits.ultitools.ui.ContainerSpec;
import com.ultikits.ultitools.ui.Grid;
import com.ultikits.ultitools.ui.GridItem;
import com.ultikits.ultitools.ui.GridSession;
import com.ultikits.ultitools.ui.GridSlot;
import com.ultikits.ultitools.ui.SlotContainer;
import com.ultikits.ultitools.ui.UiService;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.List;

@Service
public class BackupPreviewGUI {
    private static final int DISPLAY_SLOTS = 45;

    @Autowired private UltiToolsPlugin plugin;
    @Autowired private BackupService backupService;
    @Autowired private UiService ui;
    @Autowired private Messages messages;

    public GridSession open(Player viewer, BackupMetadata row) {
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
        SlotContainer slots = ui.container(ContainerSpec.template(DISPLAY_SLOTS).build());
        slots.setReadOnly(true);
        slots.load(contents(content, Section.INVENTORY));
        var session = ui.show(viewer, grid(slots, row, content, Section.INVENTORY));
        session.result().thenRun(slots::end);
        return session;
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

    private Grid grid(SlotContainer slots, BackupMetadata row, BackupContent content, Section selected) {
        Grid.Builder grid = Grid.builder(message("backup.preview.title", Arg.string("time", row.getFormattedTime())), 6);
        grid.bindRange(0, 0, DISPLAY_SLOTS, slots, 0, BindingMode.VIEW);
        ItemSpec filler = ItemSpec.builder(Material.GRAY_STAINED_GLASS_PANE).name(Text.plain(" ")).build();
        for (int column = 0; column < 9; column++) {
            grid.set(GridSlot.of(5, column), GridItem.of(filler));
        }
        for (Section section : Section.values()) {
            Material material = section == selected ? Material.LIME_STAINED_GLASS_PANE : Material.WHITE_STAINED_GLASS_PANE;
            grid.set(5, section.ordinal(), ItemSpec.builder(material).name(message(section.label)).build(), click -> {
                slots.load(contents(content, section));
                click.session().update(grid(slots, row, content, section));
            });
        }
        grid.set(GridSlot.of(5, 4), GridItem.of(ItemSpec.builder(Material.PAPER)
            .name(message("backup.preview.info"))
            .lore(List.of(message("backup.preview.info_time", Arg.string("time", row.getFormattedTime())),
                message("backup.preview.info_reason", Arg.text("reason", message(row.getReasonKey()))),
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
