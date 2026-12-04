package com.ultikits.plugins.backup;

import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;

import org.junit.jupiter.api.*;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.logging.Level;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

@DisplayName("UltiBackup Main Class Tests")
@UltiToolsTest(UltiBackup.class)
class UltiBackupTest {
    @Autowired private UltiBackup module;

    @Test
    @DisplayName("registerSelf should return true")
    void registerSelf() {
        try (var log = new BackupTestLog()) {
            assertThat(module.registerSelf()).isTrue();
            assertThat(log.messages(Level.INFO)).singleElement().asString().contains("UltiBackup");
        }
    }

    @Test
    @DisplayName("declares no override of the framework's final unregisterSelf() (UltiKits/UltiBackup#14)")
    void declaresNoUnregisterSelfOverride() {
        assertThat(declaredMethodNames()).doesNotContain("unregisterSelf");
    }

    @Test
    @DisplayName("declares no override of the framework's final reloadSelf() (UltiKits/UltiBackup#14)")
    void declaresNoReloadSelfOverride() {
        assertThat(declaredMethodNames()).doesNotContain("reloadSelf");
    }

    @Test
    @DisplayName("declares no onUnregister()/onReload() hook: the log-only overrides are deleted, not renamed")
    void declaresNoLifecycleHooks() {
        assertThat(declaredMethodNames()).doesNotContain("onUnregister", "onReload");
    }

    @Test
    @DisplayName("Module ships both message catalogues")
    void supported() {
        for (Locale locale : List.of(Locale.ENGLISH, Locale.CHINESE)) {
            assertThat(UltiBackup.class.getResource("/messages/" + locale.getLanguage() + ".yml")).isNotNull();
        }
    }

    private static List<String> declaredMethodNames() {
        List<String> names = new ArrayList<>();
        for (Method method : UltiBackup.class.getDeclaredMethods()) {
            names.add(method.getName());
        }
        return names;
    }
}
