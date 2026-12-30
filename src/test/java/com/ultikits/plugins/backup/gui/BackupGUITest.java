package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.testkit.ui.TestDialogs;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;
import java.util.Locale;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(UltiBackup.class)
class BackupGUITest {
    @Autowired private BackupGUI browser;
    @Autowired private BackupService backups;
    @Autowired private UltiBackup module;

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void decoratedWorldAndDamagedCrossWorldPrompt(String language, ServerMock server, TestDialogs pages) throws Exception {
        var viewer = server.addPlayer("WWWWWWWWWWWWWWWW");
        viewer.setOp(true);
        viewer.setLocale(Locale.forLanguageTag(language));
        var steps = new DialogSteps(pages, new TestTime(server), viewer);
        var saved = backups.createBackup(viewer, "MANUAL");
        String world = "&f&nOld&o&m§aWorld\nEast";
        saved.setWorldName(world);
        module.getDataOperator(BackupMetadata.class).update(saved);
        Files.writeString(saved.getBackupFile().toPath(), "# changed\n", StandardOpenOption.APPEND);
        browser.open(viewer, viewer.getUniqueId(), viewer.getName());
        steps.settle();
        assertThat(steps.keys()).noneMatch(k -> k.startsWith("pager"));
        assertThat(pages.layout(viewer).orElseThrow().lines()).allSatisfy(line ->
            assertThat(line).doesNotContain("item.minecraft.", "block.minecraft.", "§"));
        steps.hit("row-");
        var detail = pages.layout(viewer).orElseThrow();
        assertThat(detail.lines()).anyMatch(line -> line.contains("OldWorld East"));
        assertThat(detail.targets()).anyMatch(t -> t.hint() != null && t.hint().contains(world));
        steps.hit("restore-");
        var confirm = pages.current(viewer).orElseThrow();
        String body = String.join(" ", confirm.body());
        assertThat(body).contains(viewer.getName(), viewer.getWorld().getName(), saved.getFormattedTime(),
            language.equals("en") ? "Warning: Backup Corrupted" : "警告：备份已损坏",
            language.equals("en") ? "item loss" : "物品丢失");
        assertThat(body).contains(language.equals("en") ? "inventory.\nArmor" : "背包。\n护甲");
        assertThat(confirm.buttons()).contains(language.equals("en") ? "Restore across worlds" : "跨世界恢复");
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void fullPageAndReturn(String language, ServerMock server, TestDialogs pages) {
        var viewer = server.addPlayer("WWWWWWWWWWWWWWWW");
        viewer.setOp(true);
        viewer.setLocale(Locale.forLanguageTag(language));
        var steps = new DialogSteps(pages, new TestTime(server), viewer);
        for (int i = 0; i < 9; i++) assertThat(backups.createBackup(viewer, "MANUAL")).isNotNull();
        var rows = backups.getBackups(viewer.getUniqueId());
        browser.open(viewer, viewer.getUniqueId(), viewer.getName());
        steps.settle();
        assertThat(steps.keys()).filteredOn(k -> k.startsWith("row-")).hasSize(8);
        assertThat(pages.current(viewer).orElseThrow().title()).contains(viewer.getName());
        assertThat(steps.keys()).contains("row-" + rows.getFirst().getId());
        steps.hit("pager.NEXT");
        String last = "row-" + rows.get(8).getId();
        assertThat(steps.keys()).filteredOn(k -> k.startsWith("row-")).containsExactly(last);
        steps.hit(last);
        assertThat(steps.keys()).startsWith("back");
        steps.hit("back");
        assertThat(steps.keys()).contains(last);
        steps.hit("pager.PREVIOUS");
        assertThat(steps.keys()).contains("row-" + rows.getFirst().getId());
    }
}
