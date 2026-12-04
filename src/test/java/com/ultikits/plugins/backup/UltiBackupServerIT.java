package com.ultikits.plugins.backup;

import com.ultikits.ultitools.testkit.server.RealServer;
import com.ultikits.ultitools.testkit.server.UltiToolsServerTest;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsServerTest
class UltiBackupServerIT {
    @Test
    void packagedModuleLoadsAndCommandsRemainPlayerOnly(RealServer server) {
        server.assertModuleLoaded("UltiBackup");
        for (String alias : new String[]{"backup", "invbackup", "bk"}) {
            server.assertCommandRegistered(alias);
        }
        assertThat(server.console("backup")).contains("This command can only be performed in GAME!");
        for (String command : new String[]{"invbackup create", "bk restore 1", "backup restore 1 force", "backup saveall"}) {
            assertThat(server.console(command)).contains("Incorrect argument for command");
        }
        server.assertNoErrors();
    }
}
