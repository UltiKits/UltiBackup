package com.ultikits.plugins.backup;

import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PermissionDefaultsTest {
    @ParameterizedTest
    @ValueSource(strings = {"use", "create", "restore", "delete", "auto"})
    void readmeMatchesBukkitDefault(String action) throws IOException {
        String node = "ultibackup." + action;
        assertThat(Permission.DEFAULT_PERMISSION).isEqualTo(PermissionDefault.OP);
        assertThat(Files.readAllLines(Path.of("README.md")))
            .filteredOn(line -> line.startsWith("| `" + node + "` |"))
            .singleElement().asString().endsWith("| op |");
    }
}
