package com.ultikits.plugins.backup.i18n;

import com.ultikits.plugins.backup.gui.DialogSteps;
import com.ultikits.ultitools.testkit.ui.TestDialogs;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import com.ultikits.plugins.backup.gui.BackupGUI;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.text.MessageAssertions;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("#15: backup reasons display through the catalogue")
@UltiToolsTest(value = UltiBackup.class, config =
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false"))
class BackupReasonDisplayTest {
    @Autowired private BackupService backups;
    @Autowired private BackupGUI browser;
    @Autowired private Messages messages;

    @ParameterizedTest(name = "{0} in {1} shows {3}")
    @CsvSource({
        "DEATH, en, death, On death",
        "QUIT, en, quit, On exit",
        "AUTO, en, auto, Auto",
        "MANUAL, en, manual, Manual",
        "ADMIN, en, admin, Admin",
        "DEATH, zh, death, 死亡备份",
        "QUIT, zh, quit, 退出备份",
        "AUTO, zh, auto, 自动备份",
        "MANUAL, zh, manual, 手动备份",
        "ADMIN, zh, admin, 管理员备份",
        "SOMETHING_ELSE, en, unknown, Unknown",
        "SOMETHING_ELSE, zh, unknown, 未知",
        "death, en, death, On death"
    })
    void listShowsCatalogueLabel(String reason, String code, String key, String label, ServerMock server) {
        assertList(server, reason, code, key, label);
    }

    @ParameterizedTest
    @CsvSource({
        "backup.message.saveall_complete_one, 1, ✔ Created backup for 1 player!",
        "backup.message.saveall_complete, 2, ✔ Created backups for 2 players!",
        "backup.log.auto_completed_one, 1, Auto backup completed: 1 player",
        "backup.log.auto_completed, 2, Auto backup completed: 2 players"
    })
    void englishCompletionMessages(String key, int count, String expected, ServerMock server) {
        var text = Text.of(messages.key(key), Arg.number("count", count));
        assertThat(PlainTextComponentSerializer.plainText().serialize(messages.render(text, player(server, "en"))))
            .isEqualTo(expected);
    }

    @Test
    void nullReasonShowsUnknown(ServerMock server) {
        assertList(server, null, "en", "unknown", "Unknown");
    }

    @Test
    void mappingIsLocaleIndependent(ServerMock server) {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertList(server, "QUIT", "en", "quit", "On exit");
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    void detailShowsCatalogueLabel(ServerMock server, TestDialogs pages) {
        PlayerMock viewer = player(server, "en");
        assertThat(backups.createBackup(viewer, "DEATH")).isNotNull();
        browser.open(viewer, viewer.getUniqueId(), viewer.getName());
        var steps = new DialogSteps(pages, new TestTime(server), viewer);
        steps.settle();
        steps.hit("row-");
        var expected = messages.render(Text.of(messages.key("backup.gui.reason"),
            Arg.text("reason", Text.of(messages.key("backup.reason.death")))), viewer);
        var detail = pages.layout(viewer).orElseThrow();
        assertThat(detail.lines()).contains("On death");
        assertThat(detail.targets()).anyMatch(t -> "On death".equals(t.hint()));
        assertThat(PlainTextComponentSerializer.plainText().serialize(expected)).isEqualTo("Reason: On death");
    }

    private void assertList(ServerMock server, String reason, String code, String key, String label) {
        PlayerMock viewer = player(server, code);
        BackupMetadata saved = backups.createBackup(viewer, reason);
        assertThat(saved).isNotNull();
        assertThat(server.dispatchCommand(viewer, "backup list")).isTrue();
        var assertion = new MessageAssertions(messages);
        var reasonKey = messages.key("backup.reason." + key);
        assertion.assertMessage(viewer, messages.key("backup.message.list_header"));
        assertion.assertMessage(viewer, messages.key("backup.message.list_item"), Arg.number("number", 1),
            Arg.string("time", saved.getFormattedTime()), Arg.text("reason", Text.of(reasonKey)));
        assertThat(PlainTextComponentSerializer.plainText().serialize(messages.render(reasonKey, viewer)))
            .isEqualTo(label);
        assertThat(viewer.nextComponentMessage()).isNull();
    }

    private static PlayerMock player(ServerMock server, String code) {
        PlayerMock viewer = server.addPlayer();
        viewer.setLocale(Locale.forLanguageTag(code));
        viewer.setOp(true);
        while (viewer.nextComponentMessage() != null) {
            continue;
        }
        return viewer;
    }
}
