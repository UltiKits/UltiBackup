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
import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(UltiBackup.class)
class BackupGUITest {
    @Autowired private BackupGUI browser;
    @Autowired private BackupService backups;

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
