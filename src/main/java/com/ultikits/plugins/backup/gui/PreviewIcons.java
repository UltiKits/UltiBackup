package com.ultikits.plugins.backup.gui;

import com.ultikits.ultitools.ui.UiIcon;
import com.ultikits.ultitools.ui.layout.Node;
import org.bukkit.Material;
import org.bukkit.Bukkit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

import static com.ultikits.plugins.backup.gui.SnowPanel.*;

/** UltiTools-API 7.15.0 silently skips item models without static sprites. */
final class PreviewIcons {
    private static final Set<String> SPRITES = sprites();

    private static Set<String> sprites() {
        try (var stream = PreviewIcons.class.getResourceAsStream("/backup-icons.txt")) {
            if (stream == null) return Set.of();
            String file = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            return Set.of(file.substring(file.indexOf('\n') + 1).strip().split("\\s+"));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static boolean supportsFallback(String version) {
        try {
            String number = version.split("[-+]", 2)[0].replaceFirst("(\\.0)+$", "");
            return Runtime.Version.parse(number).compareTo(Runtime.Version.parse("7.15.2")) >= 0;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static <A> Node<A> draw(Material item) {
        String key = item.name().toLowerCase(Locale.ROOT);
        if (item == Material.CROSSBOW) return Node.icon(UiIcon.item(Material.BOW), 16);
        if (item == Material.ENCHANTED_GOLDEN_APPLE) return Node.icon(UiIcon.item(Material.GOLDEN_APPLE), 16);
        if (SPRITES.contains(key)) return Node.icon(UiIcon.item(item), 16);
        var art = new SnowPanel<A>(null, 16, 16);
        int wood = 0xc47a42, red = 0xff5362;
        if (item == Material.SHIELD) {
            art.rect(2, 1, 12, 10, MUTED);
            art.rect(4, 11, 8, 2, MUTED);
            art.rect(6, 13, 4, 2, MUTED);
            art.rect(4, 3, 8, 7, wood);
            art.rect(7, 3, 2, 9, GOLD);
        } else if (item == Material.CHEST || item == Material.ENDER_CHEST || item == Material.TRAPPED_CHEST) {
            boolean ender = item == Material.ENDER_CHEST;
            art.tile(1, 3, 14, 11, ender ? 0x227773 : wood);
            art.rect(2, 4, 12, 2, ender ? ICE : GOLD);
            art.rect(1, 7, 14, 2, INK);
            art.rect(7, 6, 2, 4, item == Material.TRAPPED_CHEST ? red : WHITE);
        } else if (key.endsWith("_bed")) {
            art.rect(1, 8, 14, 3, wood);
            art.rect(1, 11, 2, 2, wood);
            art.rect(13, 11, 2, 2, wood);
            art.rect(1, 5, 5, 3, WHITE);
            art.rect(6, 5, 9, 3, red);
        } else if (key.endsWith("_banner")) {
            art.rect(7, 1, 2, 14, wood);
            art.rect(2, 1, 12, 2, GOLD);
            art.rect(3, 3, 10, 9, red);
            art.rect(7, 3, 2, 9, WHITE);
        } else if (key.endsWith("_head") || key.endsWith("_skull")) {
            art.tile(2, 2, 12, 12, 0xffbc82);
            art.rect(2, 2, 12, 3, 0x784230);
            art.rect(4, 7, 2, 2, INK);
            art.rect(10, 7, 2, 2, INK);
            art.rect(6, 11, 4, 1, wood);
        } else {
            var host = Bukkit.getPluginManager().getPlugin("UltiTools");
            if (host != null && supportsFallback(host.getPluginMeta().getVersion())) return Node.icon(UiIcon.item(item), 16);
            // A wrapped gift for unknown models on older versions.
            art.tile(2, 4, 12, 10, red);
            art.rect(1, 3, 14, 3, GOLD);
            art.rect(7, 2, 2, 12, WHITE);
        }
        return art.canvas.build();
    }
}
