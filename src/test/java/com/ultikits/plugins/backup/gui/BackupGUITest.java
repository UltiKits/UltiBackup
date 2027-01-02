package com.ultikits.plugins.backup.gui;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.testkit.ui.TestDialogs;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.ServerMock;
import java.util.Locale;
import java.util.List;
import com.google.gson.Gson;
import com.ultikits.ultitools.ui.layout.BuildScope;
import com.ultikits.ultitools.ui.*;
import com.ultikits.ultitools.ui.layout.Node;
import com.ultikits.ultitools.ui.layout.UiComponent;
import com.ultikits.ultitools.testkit.ui.TestLayout;
import com.ultikits.ultitools.text.Messages;
import com.ultikits.ultitools.text.Text;
import com.ultikits.ultitools.text.Arg;
import org.junit.jupiter.api.BeforeEach;
import org.bukkit.entity.Player;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import com.ultikits.plugins.backup.entity.BackupMetadata;
import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(UltiBackup.class)
class BackupGUITest {
    @Autowired private BackupGUI browser;
    @Autowired private BackupService backups;
    @Autowired private UltiBackup module;

    @Autowired private UiService ui;
    @Autowired private Messages messages;

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh-CN"})
    void resultsAreReadableWithoutHover(String language) {
        var locale = Locale.forLanguageTag(language);
        var title = Text.plain("Backups");
        for (String key : List.of("created", "create_failed", "deleted", "not_found", "no_permission",
                "player_dead", "player_offline", "pending", "restored", "force_restored", "force_restored_verified",
                "restore_failed", "file_unavailable", "load_failed", "checksum_failed", "custom")) {
            var result = key.equals("custom") ? Text.plain("Check the server console for details. ".repeat(7).strip())
                : Text.of(messages.key(key.equals("pending") ? "backup.gui.pending" : "backup.message." + key),
                    Arg.string("player", "WWWWWWWWWWWWWWWW"));
            var plain = Choice.<Boolean>builder(title).option(false, title).build();
            var page = SnowPanel.page(title, plain, scope -> {
                var p = new SnowPanel<Boolean>(scope, 288, 162);
                p.result(result);
                return p.canvas.build();
            });
            var scope = TestLayout.scope(page, locale, text -> messages.render(text, locale));
            String expected = scope.plain(result).replaceAll("[✔✖⚠]", "").strip();
            assertThat(String.join("", TestLayout.record(page, scope).lines())).as(key).isEqualTo(expected);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh-CN"})
    void receiptsShowTheWholeResult(String language) {
        var locale = Locale.forLanguageTag(language);
        var row = BackupMetadata.builder().playerUuid(java.util.UUID.randomUUID().toString())
            .playerName("WWWWWWWWWWWWWWWW").backupReason("DEATH").build();
        var title = Text.of(messages.key("backup.panel.result"));
        for (String key : List.of("restored", "force_restored", "force_restored_verified", "restore_failed",
                "file_unavailable", "load_failed", "checksum_failed", "custom")) {
            var status = key.equals("custom") ? Text.plain("Check the server console for details. ".repeat(6).strip())
                : Text.of(messages.key("backup.message." + key));
            var plain = Choice.<Boolean>builder(title).option(false, title).build();
            var page = SnowPanel.page(title, plain, scope -> SnowPanel.receipt(scope, title, row,
                Text.of(messages.key("backup.panel.death")), status, SnowPanel.GREEN, Text.plain("Back"), false));
            var scope = TestLayout.scope(page, locale, text -> messages.render(text, locale));
            String expected = scope.plain(status).replaceAll("[✔✖⚠]", "").strip();
            var lines = TestLayout.record(page, scope).lines();
            assertThat(String.join("", lines)).as(key).contains(expected, scope.plain(title), row.getPlayerName());
        }
    }

    private String plainCount;

    @ParameterizedTest
    @CsvSource({"0,0 saves,0 backups", "1,1 save,1 backup", "2,2 saves,2 backups"})
    void englishBackupCounts(int count, String panel, String plain, ServerMock server, TestDialogs pages) {
        var viewer = server.addPlayer("Tester1");
        viewer.setOp(true);
        viewer.setLocale(Locale.ENGLISH);
        for (int i = 0; i < count; i++) assertThat(backups.createBackup(viewer, "MANUAL")).isNotNull();
        browser.open(viewer, viewer.getUniqueId(), viewer.getName());
        new DialogSteps(pages, new TestTime(server), viewer).settle();
        org.junit.jupiter.api.Assertions.assertAll(
            () -> assertThat(pages.layout(viewer).orElseThrow().lines()).contains("Tester1   /   " + panel),
            () -> assertThat(plainCount).isEqualTo(plain));
    }

    @BeforeEach
    void inspectDrawings() throws Exception {
        var field = BackupGUI.class.getDeclaredField("ui");
        field.setAccessible(true);
        field.set(browser, java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{UiService.class},
            (proxy, method, args) -> {
                if (args[1] instanceof UiPage<?, ?> page) args[1] = measured(page, (Player) args[0]);
                return method.invoke(ui, args);
            }));
    }

    private <S, A> UiPage<S, A> measured(UiPage<S, A> page, Player viewer) {
        return UiPage.of(page.initial()).<A>view(state -> {
            var layout = (Layout<? extends A>) page.view(state);
            var scope = TestLayout.scope(layout, viewer.locale(), text -> messages.render(text, viewer));
            if (layout.fallback() instanceof Choice<?> choice && !choice.body().isEmpty()) {
                plainCount = scope.plain(choice.body().getFirst());
            }
            var root = (Node.Stack<?>) ((UiComponent<?>) layout.root()).build(scope);
            assertThat(root.width()).isEqualTo(288);
            assertThat(root.height()).isLessThanOrEqualTo(162);
            String json = new Gson().toJson(tree(root, scope, 288, 162));
            assertThat(json).contains("EXPERIENCE_BOTTLE", "layers", "action", "fill");
            int bytes = json.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            System.out.println("Layout JSON " + bytes + " " + viewer.locale() + " " + scope.plain(layout.title()));
            assertThat(bytes).isLessThan(120 * 1024);
            var longText = TestLayout.scope(layout, viewer.locale(), text ->
                text instanceof com.ultikits.ultitools.text.Text.Translated
                    ? net.kyori.adventure.text.Component.text("&n&o&mLong label ".repeat(20) + "\nmore")
                        .decorate(net.kyori.adventure.text.format.TextDecoration.UNDERLINED)
                    : messages.render(text, viewer));
            var custom = TestLayout.record(layout, longText);
            assertThat(custom.targets().stream().filter(t -> t.clickable()).map(t -> t.key()).toList())
                .isEqualTo(TestLayout.record(layout, scope).targets().stream().filter(t -> t.clickable()).map(t -> t.key()).toList());
            assertThat(custom.lines()).allSatisfy(line -> assertThat(line).doesNotContain("&n", "\n"));
            return layout;
        }).onAsync(page::on);
    }

    // Expand every canvas layer and resolve labels for the player. This measures the layout, not the wire packet.
    static Object tree(Node<?> node, BuildScope scope, int width, int height) {
        return switch (node) {
            case UiComponent<?> component -> tree(component.build(scope), scope, width, height);
            case Node.Stack<?> stack -> {
                assertThat(stack.width()).isLessThanOrEqualTo(width);
                assertThat(stack.height()).isLessThanOrEqualTo(height);
                yield java.util.Map.of("width", stack.width(), "height", stack.height(), "layers",
                    stack.layers().stream().map(at -> List.of(at.x(), at.y(),
                        tree(at.child(), scope, stack.width() - at.x(), stack.height() - at.y()))).toList());
            }
            case Node.Target<?> t -> java.util.Map.of("name", scope.plain(t.name()), "action", String.valueOf(t.key()),
                "hint", t.hint() == null ? "" : scope.plain(t.hint()), "child", tree(t.child(), scope, width, height));
            case Node.Label<?> label -> {
                boolean bold = Boolean.TRUE.equals(label.bold());
                if (label.overflow() != Node.Overflow.ELLIPSIS) {
                    assertThat(scope.width(label.text(), label.size(), bold)).as(scope.plain(label.text())).isLessThanOrEqualTo(width);
                }
                yield List.of(scope.plain(label.text()), label.size(), label.color(), bold, label.overflow());
            }
            case Node.Box<?> box -> {
                assertThat(box.style().width()).isLessThanOrEqualTo(width);
                assertThat(box.style().height()).isLessThanOrEqualTo(height);
                yield List.of(box.style(), tree(box.child(), scope, width, height));
            }
            case Node.Icon<?> icon -> List.of(icon.icon(), icon.size());
            case Node.Space<?> space -> List.of(space.width(), space.height());
            default -> throw new AssertionError(node);
        };
    }

    @ParameterizedTest
    @CsvSource({"en,Tester1", "zh,Tester1", "en,WWWWWWWWWWWWWWWW", "zh,WWWWWWWWWWWWWWWW"})
    void emptyDetailAndConfirmationPanels(String language, String name, ServerMock server, TestDialogs pages) {
        var viewer = server.addPlayer(name);
        viewer.setOp(true);
        viewer.setLocale(Locale.forLanguageTag(language));
        var steps = new DialogSteps(pages, new TestTime(server), viewer);
        boolean en = language.equals("en");
        browser.open(viewer, viewer.getUniqueId(), viewer.getName());
        steps.settle();
        assertThat(steps.keys()).containsExactly("create");
        assertThat(pages.layout(viewer).orElseThrow().lines()).contains(en ? "Save your inventory now." : "先保存一份当前背包吧。");
        steps.hit("create");
        steps.hit("row-");
        var saved = backups.getBackups(viewer.getUniqueId()).getFirst();
        assertThat(pages.layout(viewer).orElseThrow().lines()).contains(en ? "Backup details" : "备份详情",
            viewer.getName(), saved.getFormattedTime(), viewer.getWorld().getName(), en ? "Position" : "位置");
        for (String action : new String[]{"delete-", "restore-"}) {
            steps.hit(action);
            assertThat(steps.keys()).containsExactly("cancel-" + saved.getId(), "confirm-" + saved.getId());
            var lines = pages.layout(viewer).orElseThrow().lines();
            assertThat(lines).contains(viewer.getName(), saved.getFormattedTime());
            if (action.equals("delete-")) {
                assertThat(lines).contains(en ? "Items in this backup cannot be recovered after deletion." : "删除后无法找回这份备份中的物品。");
            } else {
                assertThat(lines).contains(en ? "This replaces the current inventory." : "恢复将替换当前背包。");
            }
            steps.answer(false);
            assertThat(steps.keys()).startsWith("back");
            assertThat(saved.getBackupFile()).isFile();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"en", "zh"})
    void decoratedWorldAndDamagedCrossWorldPrompt(String language, ServerMock server, TestDialogs pages) throws Exception {
        var viewer = server.addPlayer("WWWWWWWWWWWWWWWW");
        viewer.setOp(true);
        viewer.setLocale(Locale.forLanguageTag(language));
        var steps = new DialogSteps(pages, new TestTime(server), viewer);
        var saved = backups.createBackup(viewer, "MANUAL");
        String world = "Old&bWorld\nEast";
        saved.setWorldName(world);
        module.getDataOperator(BackupMetadata.class).update(saved);
        browser.open(viewer, viewer.getUniqueId(), viewer.getName());
        steps.settle();
        assertThat(steps.keys()).noneMatch(k -> k.startsWith("pager"));
        assertThat(pages.layout(viewer).orElseThrow().lines()).allSatisfy(line ->
            assertThat(line).doesNotContain("item.minecraft.", "block.minecraft.", "§"));
        steps.hit("row-");
        var detail = pages.layout(viewer).orElseThrow();
        assertThat(detail.lines()).anyMatch(line -> line.contains("Old&bWorld East"));
        assertThat(detail.targets()).anyMatch(t -> t.hint() != null && t.hint().contains(world));
        steps.hit("restore-");
        assertThat(steps.keys()).containsExactly("cancel-" + saved.getId(), "force-" + saved.getId());
        assertThat(pages.layout(viewer).orElseThrow().lines()).containsSubsequence(
            language.equals("en") ? "Cross-world restore?" : "跨世界恢复？", viewer.getName(), saved.getFormattedTime(),
            "Old&bWorld East", viewer.getWorld().getName(), language.equals("en") ? "Cancel" : "取消",
            language.equals("en") ? "Restore across worlds" : "跨世界恢复");
        steps.answer(false);
        Files.writeString(saved.getBackupFile().toPath(), "# changed\n", StandardOpenOption.APPEND);
        steps.hit("restore-");
        assertThat(steps.keys()).containsExactly("cancel-" + saved.getId(), "force-" + saved.getId());
        var confirm = pages.current(viewer).orElseThrow();
        String body = String.join(" ", confirm.body());
        assertThat(body).contains(viewer.getName(), viewer.getWorld().getName(), saved.getFormattedTime(),
            language.equals("en") ? "Corrupt backup. Checksum failed." : "备份已损坏，校验失败",
            language.equals("en") ? "lose items" : "丢失物品");
        assertThat(body).contains(language.equals("en") ? "inventory. Armor" : "背包。 护甲");
        assertThat(confirm.body()).containsSubsequence(language.equals("en") ? "Cross-world" : "跨世界恢复",
            "Old&bWorld East", viewer.getWorld().getName());
        assertThat(body).contains("Old&bWorld East").doesNotContain("⚠", "§");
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
    @CsvSource({"en,Tester1", "zh,Tester1", "en,WWWWWWWWWWWWWWWW", "zh,WWWWWWWWWWWWWWWW"})
    void fullPageAndReturn(String language, String name, ServerMock server, TestDialogs pages) {
        var viewer = server.addPlayer(name);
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
