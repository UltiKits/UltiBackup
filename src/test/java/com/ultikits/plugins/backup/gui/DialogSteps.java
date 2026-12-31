package com.ultikits.plugins.backup.gui;

import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.testkit.ui.TestDialogs;
import org.bukkit.entity.Player;
import java.time.Duration;
import java.util.List;

public record DialogSteps(TestDialogs pages, TestTime time, Player viewer) {
    public void settle() {
        for (int i = 0; i < 15; i++) {
            time.advanceTicks(1);
            try { Thread.sleep(3); } catch (InterruptedException ex) { throw new AssertionError(ex); }
        }
        time.advance(Duration.ofMillis(400));
    }

    public List<String> keys() {
        return pages.layout(viewer).orElseThrow(() -> new AssertionError(pages.current(viewer).map(p -> p.title() + p.body() + p.buttons())))
            .targets().stream().filter(t -> t.clickable() && t.key() != null).map(t -> t.key()).toList();
    }

    public List<String> hints() {
        return pages.layout(viewer).orElseThrow().targets().stream().filter(t -> !t.clickable())
            .map(t -> t.hint()).toList();
    }

    public void hit(String prefix) {
        pages.clickKey(viewer, keys().stream().filter(k -> k.startsWith(prefix)).findFirst()
            .orElseThrow(() -> new AssertionError(keys())));
        settle();
    }

    public void answer(boolean yes) {
        if (pages.layout(viewer).isPresent()) { hit(!yes ? "cancel-" : keys().getLast()); return; }
        pages.click(viewer, yes);
        settle();
    }
}
