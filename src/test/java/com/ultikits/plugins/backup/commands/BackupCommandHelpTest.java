package com.ultikits.plugins.backup.commands;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.command.CmdMapping;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.text.MessageAssertions;
import com.ultikits.ultitools.text.Messages;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config =
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false"))
class BackupCommandHelpTest {
    @Autowired private Messages messages;

    @Test
    void moduleDoesNotShadowGeneratedHelp() {
        assertThat(Arrays.stream(BackupCommand.class.getDeclaredMethods())
            .map(method -> method.getAnnotation(CmdMapping.class)).filter(Objects::nonNull)
            .map(CmdMapping::format)).doesNotContain("help");
    }

    @ParameterizedTest
    @CsvSource({
        "en, Checksum verification only controls the warning. Confirm to force restore.",
        "zh, 校验结果仅用于提示，确认后强制恢复。"
    })
    void forceRestoreHelpExplainsTheChecksumPrompt(String language, String explanation, ServerMock server) {
        var player = server.addPlayer();
        player.setLocale(Locale.forLanguageTag(language));
        var help = messages.render(messages.key("backup.help.restore_force"), player);
        assertThat(PlainTextComponentSerializer.plainText().serialize(help)).endsWith(explanation);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void generatedHelpKeepsTheModuleTextAndAdminBranch(boolean admin, ServerMock server) {
        var player = server.addPlayer("HelpViewer");
        player.setLocale(Locale.ENGLISH);
        var framework = Bukkit.getPluginManager().getPlugin("UltiTools");
        player.addAttachment(framework, "ultibackup.use", true);
        player.addAttachment(framework, "ultibackup.restore", true);
        player.addAttachment(framework, "ultibackup.admin", admin);
        while (player.nextComponentMessage() != null) {
            continue;
        }

        assertThat(server.dispatchCommand(player, "backup help")).isTrue();

        var assertions = new MessageAssertions(messages);
        assertThat(PlainTextComponentSerializer.plainText().serialize(
            messages.render(messages.key("backup.help.header"), player))).isEqualTo("=== UltiBackup Help ===");
        for (String key : new String[]{"header", "open", "list", "create", "restore", "restore_force"}) {
            assertions.assertMessage(player, messages.key("backup.help." + key));
        }
        if (admin) {
            for (String key : new String[]{"saveall", "admin", "admin_create"}) {
                assertions.assertMessage(player, messages.key("backup.help." + key));
            }
        }
        assertThat(player.nextComponentMessage()).isNull();
    }
}
