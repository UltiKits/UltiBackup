# Migrating message overrides from UltiTools 6.x

Old `lang/` overrides are not imported. Copy only your customized values into
`plugins/UltiTools/pluginConfig/UltiBackup/messages/<locale>.yml` (for example, `messages/en.yml`).
Use the message key in the first column. Replace formatting codes such as `§a` with MiniMessage
`<green>`, and placeholders such as `{PLAYER}` with lowercase `<player>`. Escape a literal `<`
in MiniMessage with a backslash (double it inside a double-quoted YAML string).
Apply the overrides with `/ul reload UltiBackup` after upgrading and restarting the server.

| New key | Previous Chinese | Previous English |
| --- | --- | --- |
| `backup.command.description` | `§6背包备份系统` | `§6Inventory Backup System` |
| `backup.reason.death` | `§c死亡备份` | `§cDeath Backup` |
| `backup.reason.quit` | `§e退出备份` | `§eQuit Backup` |
| `backup.reason.auto` | `§a自动备份` | `§aAuto Backup` |
| `backup.reason.manual` | `§b手动备份` | `§bManual Backup` |
| `backup.reason.admin` | `§d管理员备份` | `§dAdmin Backup` |
| `backup.reason.unknown` | `§7未知` | `§7Unknown` |
| `backup.message.created` | `§a✔ 已成功创建背包备份！` | `§a✔ Backup created successfully!` |
| `backup.message.create_failed` | `§c✖ 创建备份失败，请查看控制台日志。` | `§c✖ Failed to create backup. Check console for details.` |
| `backup.message.restored` | `§a✔ 已成功恢复背包备份！` | `§a✔ Backup restored successfully!` |
| `backup.message.force_restored` | `§e⚠ 已强制恢复损坏的备份！` | `§e⚠ Corrupted backup force-restored!` |
| `backup.message.restored_by_admin` | `§e管理员 {ADMIN} 已恢复你的背包备份。` | `§eAdmin {ADMIN} has restored your inventory backup.` |
| `backup.message.restore_failed` | `§c✖ 恢复备份失败！` | `§c✖ Failed to restore backup!` |
| `backup.message.restore_cancelled` | `§7已取消恢复操作。` | `§7Restore operation cancelled.` |
| `backup.message.deleted` | `§a✔ 备份已删除！` | `§a✔ Backup deleted!` |
| `backup.message.no_backups` | `§e你没有任何备份。` | `§eYou have no backups.` |
| `backup.message.invalid_number` | `§c无效的备份编号！` | `§cInvalid backup number!` |
| `backup.message.not_found` | `§c找不到指定的备份！` | `§cBackup not found!` |
| `backup.message.load_failed` | `§c无法加载备份文件！` | `§cFailed to load backup file!` |
| `backup.message.no_permission` | `§c你没有权限执行此操作！` | `§cYou don't have permission to do this!` |
| `backup.message.player_not_found` | `§c找不到玩家: {PLAYER}` | `§cPlayer not found: {PLAYER}` |
| `backup.message.player_offline` | `§c玩家 {PLAYER} 不在线！` | `§cPlayer {PLAYER} is offline!` |
| `backup.message.admin_created` | `§a已为玩家 {PLAYER} 创建备份！` | `§aCreated backup for player {PLAYER}!` |
| `backup.message.saveall_complete` | `§a✔ 已为 {COUNT} 名玩家创建备份！` | `§a✔ Created backups for {COUNT} players!` |
| `backup.message.checksum_failed` | `§c⚠ 警告：备份文件校验失败！` | `§c⚠ Warning: Backup file checksum verification failed!` |
| `backup.message.checksum_hint` | `§e文件可能已被修改或损坏。如果仍要恢复，请使用强制恢复功能。` | `§eThe file may have been modified or corrupted. Use force restore if you still want to proceed.` |
| `backup.message.list_header` | `§6=== 你的备份 ===` | `§6=== Your Backups ===` |
| `backup.message.list_item` | `§e{NUMBER}. §f{TIME} {REASON}` | `§e{NUMBER}. §f{TIME} {REASON}` |
| `backup.message.list_more` | `§7... 还有 {COUNT} 个备份` | `§7... and {COUNT} more backups` |
| `backup.gui.title` | `§6背包备份 §7- {PLAYER}` | `§6Inventory Backup §7- {PLAYER}` |
| `backup.gui.reason` | `§7原因: {REASON}` | `§7Reason: {REASON}` |
| `backup.gui.world` | `§7世界: §f{WORLD}` | `§7World: §f{WORLD}` |
| `backup.gui.location` | `§7位置: §f{LOCATION}` | `§7Location: §f{LOCATION}` |
| `backup.gui.level` | `§7等级: §b{LEVEL}` | `§7Level: §b{LEVEL}` |
| `backup.gui.click_restore` | `§a左键点击: 恢复此备份` | `§aLeft-click: Restore this backup` |
| `backup.gui.click_preview` | `§eShift+左键: 预览备份内容` | `§eShift+Left-click: Preview backup` |
| `backup.gui.click_delete` | `§c右键点击: 删除此备份` | `§cRight-click: Delete this backup` |
| `backup.gui.previous_page` | `§a上一页` | `§aPrevious Page` |
| `backup.gui.next_page` | `§a下一页` | `§aNext Page` |
| `backup.gui.page_indicator` | `§e第 {CURRENT} / {TOTAL} 页` | `§ePage {CURRENT} / {TOTAL}` |
| `backup.gui.create_new` | `§a创建新备份` | `§aCreate New Backup` |
| `backup.gui.create_new_lore` | `§7点击为此玩家创建新备份` | `§7Click to create a new backup for this player` |
| `backup.preview.title` | `§6预览备份 §7- {TIME}` | `§6Preview Backup §7- {TIME}` |
| `backup.preview.tab_inventory` | `§f背包` | `§fInventory` |
| `backup.preview.tab_armor` | `§f护甲` | `§fArmor` |
| `backup.preview.tab_enderchest` | `§f末影箱` | `§fEnder Chest` |
| `backup.preview.close` | `§c关闭` | `§cClose` |
| `backup.preview.info` | `备份信息` | `Backup Info` |
| `backup.preview.info_time` | `§7时间: §f{TIME}` | `§7Time: §f{TIME}` |
| `backup.preview.info_reason` | `§7原因: {REASON}` | `§7Reason: {REASON}` |
| `backup.preview.info_level` | `§7等级: §b{LEVEL}` | `§7Level: §b{LEVEL}` |
| `backup.preview.info_level_not_saved` | `§7等级: §8未备份` | `§7Level: §8not backed up` |
| `backup.preview.info_world` | `§7世界: §f{WORLD}` | `§7World: §f{WORLD}` |
| `backup.confirm.title` | `§c⚠ 确认强制恢复` | `§c⚠ Confirm Force Restore` |
| `backup.confirm.warning_title` | `警告：备份已损坏` | `Warning: Backup Corrupted` |
| `backup.confirm.warning_line1` | `此备份的校验和验证失败` | `Checksum verification failed for this backup` |
| `backup.confirm.warning_line2` | `文件可能已被修改或损坏` | `The file may have been modified or corrupted` |
| `backup.confirm.backup_info` | `备份信息:` | `Backup Info:` |
| `backup.confirm.backup_time` | `时间: {TIME}` | `Time: {TIME}` |
| `backup.confirm.backup_player` | `玩家: {PLAYER}` | `Player: {PLAYER}` |
| `backup.confirm.risk_warning` | `强制恢复可能导致物品丢失或损坏！` | `Force restore may result in item loss or corruption!` |
| `backup.confirm.button_confirm` | `§c§l确认强制恢复` | `§c§lConfirm Force Restore` |
| `backup.confirm.button_cancel` | `§a取消` | `§aCancel` |
| `backup.help.header` | `§6=== UltiBackup 帮助 ===` | `§6=== UltiBackup Help ===` |
| `backup.help.open` | `§e/backup §f- 打开备份 GUI` | `§e/backup §f- Open backup GUI` |
| `backup.help.list` | `§e/backup list §f- 列出你的备份` | `§e/backup list §f- List your backups` |
| `backup.help.create` | `§e/backup create §f- 手动创建备份` | `§e/backup create §f- Create a manual backup` |
| `backup.help.restore` | `§e/backup restore <编号> §f- 恢复指定备份` | `§e/backup restore <number> §f- Restore a backup` |
| `backup.help.restore_force` | `§e/backup restore <编号> force §f- 强制恢复（跳过校验）` | `§e/backup restore <number> force §f- Force restore (skip verification)` |
| `backup.help.saveall` | `§e/backup saveall §f- 保存所有在线玩家 (管理员)` | `§e/backup saveall §f- Save all online players (Admin)` |
| `backup.help.admin` | `§e/backup admin <玩家> §f- 查看玩家备份 (管理员)` | `§e/backup admin <player> §f- View player's backups (Admin)` |
| `backup.help.admin_create` | `§e/backup admin create <玩家> §f- 为玩家创建备份 (管理员)` | `§e/backup admin create <player> §f- Create backup for player (Admin)` |
| `backup.log.enabled` | `UltiBackup 已启用！` | `UltiBackup has been enabled!` |
| `backup.log.created` | `已为 {PLAYER} 创建备份：{FILE}` | `Created backup for {PLAYER}: {FILE}` |
| `backup.log.create_failed` | `为 {PLAYER} 创建备份失败` | `Failed to create backup for {PLAYER}` |
| `backup.log.verify_failed` | `无法校验备份的校验和：{ID}` | `Failed to verify checksum for backup: {ID}` |
| `backup.log.load_failed` | `无法加载备份内容：{ID}` | `Failed to load backup content: {ID}` |
| `backup.log.restored` | `已将备份 {ID} 恢复给玩家 {PLAYER}` | `Restored backup {ID} to player {PLAYER}` |
| `backup.log.restore_failed` | `将备份 {ID} 恢复给 {PLAYER} 失败` | `Failed to restore backup {ID} to {PLAYER}` |
| `backup.log.auto_completed` | `自动备份完成：{COUNT} 名玩家` | `Auto backup completed: {COUNT} players` |
| `backup.log.force_restored` | `玩家 {ADMIN} 将已损坏的备份 {ID} 强制恢复给 {PLAYER}` | `Player {ADMIN} force-restored corrupted backup {ID} to {PLAYER}` |
| `backup.log.restore_unreadable` | `备份 {ID} 未恢复给 {PLAYER}：其 {PART} 数据无法读取，未做任何改动` | `Backup {ID} was not restored to {PLAYER}: its {PART} data cannot be read, so nothing was changed` |
| `backup.log.preview_unreadable` | `备份 {ID}：其 {PART} 数据无法读取，预览中显示为空` | `Backup {ID}: its {PART} data cannot be read, so the preview shows it as empty` |
| `backup.log.file_delete_failed` | `备份 {ID} 没有数据库记录，但其文件无法删除：{FILE}` | `Backup {ID} has no database row, but its file could not be deleted: {FILE}` |
| `backup.log.cleanup_failed` | `为 {PLAYER} 清理旧备份失败；新备份已保存` | `Pruning old backups for {PLAYER} failed; the new backup was saved` |
| `backup.log.insert_unconfirmed` | `为 {PLAYER} 保存备份时数据库出错，且无法确认其记录是否已写入；已保留备份文件：{FILE}` | `Saving a backup for {PLAYER} failed with a database error and whether its row was written could not be checked; the backup file was kept: {FILE}` |
| `backup.log.insert_error_but_stored` | `为 {PLAYER} 保存备份时数据库报错，但其记录已写入；备份已保留：{FILE}` | `Saving a backup for {PLAYER} reported a database error, but its row was written; the backup was kept: {FILE}` |
| `backup.log.legacy_interval_ignored` | `config/backup.yml 中的 auto_backup.interval 为 {VALUE}（分钟），但该键已不再生效：自动备份按 auto_backup.interval_seconds（秒，默认 1800）执行。文件未被修改；请设置 auto_backup.interval_seconds 来选择间隔。` | `auto_backup.interval in config/backup.yml is {VALUE} (minutes), but that key no longer takes effect: automatic backups follow auto_backup.interval_seconds (seconds, default 1800). The file was not changed; set auto_backup.interval_seconds to choose the interval.` |
