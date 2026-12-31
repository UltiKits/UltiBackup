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
        assertThat(steps.keys()).containsExactly("cancel-" + saved.getId(), "force-" + saved.getId());
        var confirm = pages.current(viewer).orElseThrow();
        String body = String.join(" ", confirm.body());
        assertThat(body).contains(viewer.getName(), viewer.getWorld().getName(), saved.getFormattedTime(),
            language.equals("en") ? "Corrupt backup. Checksum failed." : "备份已损坏，校验失败",
            language.equals("en") ? "lose items" : "丢失物品");
        assertThat(body).contains(language.equals("en") ? "inventory. Armor" : "背包。 护甲");
        assertThat(confirm.body()).containsSubsequence(language.equals("en") ? "Cross-world" : "跨世界恢复",
            "OldWorld East", viewer.getWorld().getName());
        assertThat(body).contains("OldWorld East").doesNotContain("⚠", "§");
        assertThat(confirm.body()).endsWith(language.equals("en") ? "Cancel" : "取消",
            language.equals("en") ? "Force restore" : "强制恢复");
        steps.hit("cancel-");
        assertThat(steps.keys()).startsWith("back");
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void relativeTimeKeepsTheFullTimestamp(String language, ServerMock server, TestDialogs pages) throws Exception {
        var viewer = server.addPlayer("Tester1");
        viewer.setOp(true);
        viewer.setLocale(Locale.forLanguageTag(language));
        var saved = backups.createBackup(viewer, "DEATH");
        saved.setBackupTime(System.currentTimeMillis() - 3 * 3600000L);
        module.getDataOperator(BackupMetadata.class).update(saved);
        browser.open(viewer, viewer.getUniqueId(), viewer.getName());
        new DialogSteps(pages, new TestTime(server), viewer).settle();
        var panel = pages.layout(viewer).orElseThrow();
        String age = language.equals("en") ? "3h ago" : "3 小时前";
        String[] stamp = saved.getFormattedTime().split(" ");
        assertThat(panel.lines()).contains(stamp[0], stamp[1], age);
        assertThat(panel.targets()).anyMatch(target -> saved.getFormattedTime().equals(target.name())
            && target.hint().contains(age));
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void fullPageAndReturn(String language, ServerMock server, TestDialogs pages) {
        var viewer = server.addPlayer("WWWWWWWWWWWWWWWW");
        viewer.setOp(true);
        viewer.setLocale(Locale.forLanguageTag(language));
        var steps = new DialogSteps(pages, new TestTime(server), viewer);
        for (int i = 0; i < 9; i++) assertThat(backups.createBackup(viewer, i % 2 == 0 ? "ADMIN" : "DEATH")).isNotNull();
        var rows = backups.getBackups(viewer.getUniqueId());
        browser.open(viewer, viewer.getUniqueId(), viewer.getName());
        steps.settle();
        assertThat(steps.keys()).filteredOn(k -> k.startsWith("row-")).hasSize(8);
        assertThat(pages.layout(viewer).orElseThrow().lines()).contains(language.equals("en") ? "Backups" : "背包备份");
        var lines = pages.layout(viewer).orElseThrow().lines();
        String[] stamp = rows.getFirst().getFormattedTime().split(" ");
        String age = language.equals("en") ? "Just now" : "刚刚";
        assertThat(lines).doesNotContain(age);
        assertThat(pages.layout(viewer).orElseThrow().targets())
            .filteredOn(t -> t.key() != null && t.key().startsWith("row-"))
            .hasSize(8).allMatch(t -> t.hint().contains(age));
        assertThat(lines).contains(stamp[0], stamp[1],
            language.equals("en") ? "On death" : "死亡备份", language.equals("en") ? "Admin" : "管理员备份");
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
