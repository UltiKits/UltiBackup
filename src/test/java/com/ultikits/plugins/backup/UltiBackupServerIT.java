package com.ultikits.plugins.backup;

import com.ultikits.plugins.backup.paper.BackupPaperProbe;
import com.ultikits.ultitools.testkit.server.RealServer;
import com.ultikits.ultitools.testkit.server.UltiToolsServerTest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

@UltiToolsServerTest(alsoInstall = "target/paper-plugins/UltiBackupPaperProbe.jar")
class UltiBackupServerIT {
    @Test
    void packagedModuleLoadsAndCommandsRemainPlayerOnly(RealServer server) throws IOException {
        server.assertModuleLoaded("UltiBackup");
        for (String alias : new String[]{"backup", "invbackup", "bk"}) {
            server.assertCommandRegistered(alias);
        }
        assertThat(server.console("backuppaperprobe")).isEqualTo("BackupProbe completed");
        server.assertNoErrors();
        String log = Files.readString(server.consoleLog());
        assertSoftly(softly -> {
            softly.assertThat(reply(log, "backup")).contains("This command can only be performed in GAME!");
            for (String command : BackupPaperProbe.COMMANDS.subList(1, BackupPaperProbe.COMMANDS.size())) {
                softly.assertThat(reply(log, command)).as("reply to %s", command).contains("Incorrect argument for command");
            }
        });
    }

    private static String reply(String log, String command) {
        String start = "[UltiBackupPaperProbe] BackupProbe start " + command + "\n";
        String end = "[UltiBackupPaperProbe] BackupProbe end " + command + "\n";
        int from = log.indexOf(start);
        int to = log.indexOf(end);
        assertThat(from).as("start marker for %s", command).isNotNegative();
        assertThat(to).as("end marker for %s", command).isGreaterThan(from);
        return log.substring(from + start.length(), to);
    }
}
