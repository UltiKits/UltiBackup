package com.ultikits.plugins.backup;

import com.ultikits.plugins.backup.service.BackupService;
import com.ultikits.plugins.backup.text.ConsoleText;
import com.ultikits.ultitools.abstracts.UltiToolsPlugin;
import com.ultikits.ultitools.annotations.Autowired;
import com.ultikits.ultitools.annotations.UltiToolsModule;
import com.ultikits.ultitools.text.Messages;

/**
 * UltiBackup - Inventory backup and restore module.
 * Automatically backs up player inventories and allows restoration.
 *
 * @author wisdomme
 * @version 2.0.0
 */
@UltiToolsModule(
    scanBasePackages = {"com.ultikits.plugins.backup"}
)
public class UltiBackup extends UltiToolsPlugin {
    @Autowired
    private Messages messages;

    @Autowired
    private BackupService backups;

    @Override
    protected void onUnregister() {
        // Complete write logs while the module's message catalogue is still registered.
        backups.finishWrites();
    }

    @Override
    public boolean registerSelf() {
        getLogger().info(ConsoleText.render(messages, "backup.log.enabled"));
        return true;
    }
}
