package com.ultikits.plugins.backup.commands;

import com.ultikits.plugins.backup.UltiBackup;
import com.ultikits.plugins.backup.config.BackupConfig;
import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.service.StorageFault;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.command.RunAsync;
import com.ultikits.ultitools.testkit.UltiToolsTest;
import com.ultikits.ultitools.testkit.config.ConfigOverride;
import com.ultikits.ultitools.testkit.text.MessageAssertions;
import com.ultikits.ultitools.testkit.time.TestTime;
import com.ultikits.ultitools.text.Arg;
import com.ultikits.ultitools.text.Messages;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

@UltiToolsTest(value = UltiBackup.class, config = {
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.enabled", value = "false"),
    @ConfigOverride(module = UltiBackup.class, entity = BackupConfig.class, key = "auto_backup.on_quit", value = "false")
})
class BackupCommandThreadingTest {
    @Autowired private BackupService backups;
    @Autowired private Messages messages;

    @Test
    void noHandlerIsRunAsync() throws Exception {
        for (Method method : new Method[]{
            BackupCommand.class.getMethod("createBackup", Player.class),
            BackupCommand.class.getMethod("saveAllPlayers", Player.class),
            BackupCommand.class.getMethod("adminCreateBackup", Player.class, String.class)
        }) {
            assertThat(method.getAnnotation(RunAsync.class)).as(method.getName()).isNull();
        }
    }

    @ParameterizedTest
    @CsvSource({
        "backup create, MANUAL, created",
        "backup saveall, ADMIN, saveall_complete",
        "backup admin create ThreadTarget, ADMIN, admin_created"
    })
    void dispatchReadsOnTheMainThreadAndPersistsOffIt(String command, String reason, String reply,
                                                      ServerMock server) throws Exception {
        var player = new ObservedPlayer(server, "ThreadTarget");
        server.addPlayer(player);
        var framework = Bukkit.getPluginManager().getPlugin("UltiTools");
        player.addAttachment(framework, "ultibackup.auto", true);
        var sender = reason.equals("MANUAL") ? player : new ObservedPlayer(server, "ThreadAdmin");
        if (sender != player) {
            server.addPlayer(sender);
        }
        sender.addAttachment(framework, "ultibackup.use", true);
        sender.addAttachment(framework, "ultibackup.create", true);
        sender.addAttachment(framework, "ultibackup.admin", true);
        while (sender.nextComponentMessage() != null) {
            continue;
        }
        sender.messageThreads.clear();
        ItemStack captured = new ItemStack(Material.DIAMOND, 3);
        PlayerInventory inventory = player.getInventory();
        inventory.setItem(0, captured);
        player.inventoryReads.clear();
        player.enderReads.clear();
        List<Boolean> databaseWrites = new CopyOnWriteArrayList<>();
        try (var fault = new StorageFault(backups, (actual, method, args) -> {
            if (method.getName().equals("insert")) {
                databaseWrites.add(Bukkit.isPrimaryThread());
            }
            return StorageFault.run(actual, method, args);
        })) {
            assertThat(server.dispatchCommand(sender, command)).isTrue();
            assertThat(player.inventoryReads).isNotEmpty().containsOnly(true);
            assertThat(player.enderReads).isNotEmpty().containsOnly(true);
            inventory.setItem(0, new ItemStack(Material.EMERALD, 7));
            var time = new TestTime(server);
            for (int tick = 0; tick < 400 && sender.messageThreads.isEmpty(); tick++) {
                time.advanceTicks(1);
                if (sender.messageThreads.isEmpty()) {
                    Thread.sleep(25);
                }
            }

            Arg[] arguments = switch (reply) {
                case "saveall_complete" -> new Arg[]{Arg.number("count", 1)};
                case "admin_created" -> new Arg[]{Arg.string("player", player.getName())};
                default -> new Arg[0];
            };
            new MessageAssertions(messages).assertMessage(sender, messages.key("backup.message." + reply), arguments);
            assertThat(sender.messageThreads).containsExactly(true);
            assertThat(databaseWrites).containsExactly(false);
            var rows = backups.getBackups(player.getUniqueId());
            assertThat(rows).hasSize(1);
            var saved = rows.getFirst();
            assertThat(saved.getBackupReason()).isEqualTo(reason);
            assertThat(backups.verifyChecksum(saved)).isTrue();
            assertThat(backups.loadBackupContent(saved).getInventoryItems()).containsExactly(captured);
            assertThat(player.inventoryReads).containsOnly(true);
            assertThat(player.enderReads).containsOnly(true);
        } finally {
            if (sender != player) {
                sender.disconnect();
            }
            player.disconnect();
        }
    }

    private static final class ObservedPlayer extends PlayerMock {
        private final List<Boolean> inventoryReads = new CopyOnWriteArrayList<>();
        private final List<Boolean> enderReads = new CopyOnWriteArrayList<>();
        private final List<Boolean> messageThreads = new CopyOnWriteArrayList<>();

        private ObservedPlayer(ServerMock server, String name) {
            super(server, name);
        }

        @Override
        public void sendMessage(Component message) {
            super.sendMessage(message);
            messageThreads.add(Bukkit.isPrimaryThread());
        }

        @Override
        public PlayerInventory getInventory() {
            if (inventoryReads != null) {
                inventoryReads.add(Bukkit.isPrimaryThread());
            }
            return super.getInventory();
        }

        @Override
        public Inventory getEnderChest() {
            if (enderReads != null) {
                enderReads.add(Bukkit.isPrimaryThread());
            }
            return super.getEnderChest();
        }
    }
}
