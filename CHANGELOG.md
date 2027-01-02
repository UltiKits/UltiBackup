# Changelog

All notable changes to this project are documented in this file.
Format based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

本文件记录本项目的所有重要更改，格式基于 [Keep a Changelog](https://keepachangelog.com/en/1.1.0/)。

## [Unreleased]

### Fixed

- Scheduled and quit backups are no longer saved again when the player's items and experience match their newest backup on the same server. World and position are not compared. Manual, death and administrator backups are always saved.
- The restore result now uses the same page style as the rest of the browser. Press Escape to close it or Back to return to the list.
- Potions and tipped arrows in the preview panel show their own color.
- Without the resource pack, the backup details fit a 1280x720 window at interface size 3, so Restore is visible without scrolling. List buttons show the time to the minute, and the tooltip shows the seconds.

### Changed

- `/backup list` opens the backup browser. Hover over an entry for the number used by `/backup restore <number>`. The chat list is gone, so overrides of `backup.message.no_backups`, `backup.message.list_header`, `backup.message.list_item` and `backup.message.list_more` no longer apply. To show the number with a customized `backup.panel.hint`, add `<number>`.

### 修复

- 玩家的物品和经验与其在本服最新的一份备份相同时，不再重复保存定时备份和退出备份。世界和位置不参与比较。手动、死亡和管理员备份每次都保存。
- 恢复结果改用与其他备份页面一致的样式，可按 Esc 关闭，也可返回列表。
- 预览面板中的药水和药箭按自身颜色显示。
- 未加载材质包时，备份详情在 1280×720 窗口、界面尺寸 3 下可完整显示，无需滚动就能看到“恢复”。列表按钮的时间精确到分钟，悬停可查看秒数。

### 变更

- `/backup list` 改为打开备份列表界面。悬停在条目上可查看 `/backup restore <编号>` 使用的编号。聊天列表已移除，对 `backup.message.no_backups`、`backup.message.list_header`、`backup.message.list_item` 和 `backup.message.list_more` 的自定义不再生效。如果自定义过 `backup.panel.hint`，请加入 `<number>` 以显示编号。

## [5.1.1] - 2027-01-02

Requires UltiTools-API 7.15.0 or later. To upgrade from 5.1.0, stop the server, back up your settings and data, replace the UltiBackup JAR and restart.

### Fixed

- The English `/backup saveall` reply and automatic backup log now say `1 player` when one backup succeeds.
- Backup lists and plain dialogs use the same English labels as the panel — On death, On exit, Manual, Admin and Auto. Existing message overrides stay in place. To customize singular messages, add `backup.message.saveall_complete_one` and `backup.log.auto_completed_one`.

### 修复

需要 UltiTools-API 7.15.0 或更高版本。从 5.1.0 升级时，请先停服，备份设置和数据，替换 UltiBackup JAR 后重启。

- 只有一人备份成功时，`/backup saveall` 的英文回执和自动备份英文日志改用单数 `1 player`。
- 列表和普通对话框的英文备份原因与面板一致。已有自定义消息会保留。需要自定义单数消息时，可添加 `backup.message.saveall_complete_one` 和 `backup.log.auto_completed_one`。

## [5.1.0] - 2027-01-01

Requires UltiTools-API 7.15.0 or later. To upgrade from 5.0.0, stop the server, back up your settings and data, replace the UltiBackup JAR and restart. Keep your settings and saved backups unchanged. For earlier versions, read the 5.0.0 notes first.

### Backup previews and restore warnings

- The read-only preview panel shows all 36 inventory slots with the hotbar at the bottom. The plain dialog lists up to nine stacks per page.
- Tooltips preserve translated item names and custom colors, use native potion and book details and show up to ten stacks per container and twenty lines of lore. They tell you how many lines were omitted.
- Switching tabs or pages rechecks access and the backup record while keeping the snapshot you opened. Empty sections, unreadable sections and sections that were never backed up now have distinct messages.
- The default preview title is shorter and restore warnings in plain dialogs now use white text. Your custom translations still override the defaults. Plain dialogs no longer show custom colors for backup counts, backup reasons or action results.

### Known limitations

- In preview tooltips, italic text may appear upright and bundles have no capacity bar.
- **For a same-world backup with a valid checksum, `/backup restore <number>` replaces your inventory immediately without confirmation.** Use the menu to review the backup before confirming.

### Custom translations

New keys since 5.0.0 — `backup.preview.empty`, `backup.preview.unreadable`, `backup.preview.not_saved`, `backup.preview.offhand`, `backup.preview.one_more_line`, `backup.preview.more_lines`.

### 升级说明

需要 UltiTools-API 7.15.0 或更高版本。从 5.0.0 升级时，请先停服，备份设置和数据，替换 UltiBackup JAR 后启动。原有设置和已保存的备份无需改动。从更早版本升级请先阅读 5.0.0 的说明。

### 备份预览与恢复警告

- 只读预览面板一次显示背包全部 36 格，快捷栏在底部。普通对话框每页最多列出 9 组物品。
- 悬停提示保留物品译名和自定义颜色，药水和成书使用原版提示。每个容器最多列出 10 组物品，物品描述最多显示 20 行，超出时会提示省略的行数。
- 切换页签和翻页时会重新检查权限和备份记录，继续显示打开时的备份内容。没有物品、读取失败和未备份会分别提示。
- 默认预览标题更短，普通对话框中的恢复警告改用白字。服主自定义的翻译仍然优先，不会被覆盖。普通对话框中的备份数量、备份原因和操作结果不再显示自定义颜色。

### 已知限制

- 预览的悬停提示中，斜体可能显示为正体，收纳袋不显示容量条。
- **同世界备份通过校验后，`/backup restore <编号>` 会立即替换背包，无需确认。** 如需先查看备份再确认，请从菜单恢复。

### 自定义翻译

相比 5.0.0 新增以下键：`backup.preview.empty`, `backup.preview.unreadable`, `backup.preview.not_saved`, `backup.preview.offhand`, `backup.preview.one_more_line`, `backup.preview.more_lines`。

## [5.0.0] - 2026-12-31

Requires UltiTools-API 7.15.0 or later. Stop the server, back up your settings and data, replace both the UltiTools and UltiBackup JARs, then start the server. Keep your 4.0.2 settings and existing backups as they are. If you are upgrading from before 4.0.0, start with the 4.0.0 upgrade notes. Review the 4.0.1 changes and the 4.0.2 restore permissions if you skipped those releases.

### Backup browser and confirmations

- The new dialog shows eight backups per page. In the panel, the date or its tooltip shows how long ago each backup was made. Open a backup’s details to preview its contents in a read-only chest.
- Restoring or deleting a backup from the menu always requires confirmation. Both the panel and the plain dialog identify the backup and put Cancel first.
- Forced and cross-world restore dialogs list what will be replaced and warn if the checksum fails. The inventory is replaced. Armor, off-hand items, ender chest contents and experience are replaced only if saved and enabled. Cross-world dialogs name both worlds in the body. Confirmations expire after ten minutes.

If your client cannot display dialogs, use `/backup list` to see up to five backups, `/backup create` to save one or `/backup restore <number>` for a same-world restore with a valid checksum. The full browser, preview, deletion and forced or cross-world restores require dialog support.

### Optional resource pack

The backup browser and confirmation panels share a winter landscape header. After someone first opens a panel or a non-form dialog on the server, players may be offered the pack the next time they join. Players already online need to reconnect to see the prompt. If they decline, they can still use plain dialogs. To disable the panels, set `mode` under `dialog-panel` to `"off"` in `plugins/UltiTools/config.yml`. If you upgraded from an older framework and the section is missing, add it yourself. Then run `/ul reload`.

### Custom translations

These keys are new since 4.0.2.

- Panel headings and details — `backup.panel.title`, `backup.panel.count`, `backup.panel.count_one`, `backup.panel.empty`, `backup.panel.save`, `backup.panel.detail`, `backup.panel.world`, `backup.panel.position`, `backup.panel.level`
- Backup reasons — `backup.panel.death`, `backup.panel.quit`, `backup.panel.manual`, `backup.panel.admin`, `backup.panel.auto`
- Tooltips and age — `backup.panel.hint`, `backup.panel.now`, `backup.panel.minutes`, `backup.panel.hours`, `backup.panel.days`
- Restore actions and warnings — `backup.panel.restore_title`, `backup.panel.restore`, `backup.panel.cross_title`, `backup.panel.cross`, `backup.panel.force_title`, `backup.panel.force`, `backup.panel.warning`
- Deletion — `backup.panel.delete_title`, `backup.panel.delete`, `backup.panel.delete_warning`
- Plain dialog exit — `backup.panel.leave`
- Navigation and actions — `backup.gui.back`, `backup.gui.restore`, `backup.gui.delete`, `backup.gui.preview`
- List and status — `backup.gui.empty`, `backup.gui.count`, `backup.gui.count_one`, `backup.gui.pending`, `backup.gui.list_failed`
- Delete confirmation — `backup.gui.delete_title`, `backup.gui.delete_warning`
- Restore and confirmation details — `backup.confirm.summary`, `backup.confirm.normal`, `backup.confirm.replaces`
- Player status — `backup.message.player_dead`, `backup.message.viewer_moved`

If you override these messages, update your translations.

- Remove `<world>` from `backup.confirm.title_other_world` and `backup.confirm.button_confirm_other_world`. The title and button no longer substitute this placeholder. Both world names appear in the dialog body.
- Remove overrides for these retired keys — `backup.gui.click_delete`, `backup.gui.click_preview`, `backup.gui.click_restore`, `backup.gui.create_new_lore`.

### 升级说明

需要 UltiTools-API 7.15.0 或更高版本。先停服，备份配置和数据，再替换 UltiTools 和 UltiBackup 两个 JAR，最后启动服务器。4.0.2 的配置和已有备份可原样保留。从 4.0.0 以前的版本升级，请先读 4.0.0 的升级说明。如果跳过了 4.0.1 或 4.0.2，请一并阅读对应版本的变更，尤其是 4.0.2 的恢复权限要求。

### 备份浏览与操作确认

- 新对话框每页显示八份备份，面板会在日期旁或悬停提示中显示备份距今多久。在详情页可打开只读箱子，预览备份内容。
- 从菜单恢复或删除备份都需要确认。面板和普通对话框都会标明所选备份，并把“取消”放在首位。
- 强制恢复和跨世界恢复的确认框会列出将替换的内容，校验失败时还会显示警告。恢复会替换当前背包。护甲、副手、末影箱和经验只有在备份包含相应内容且已启用对应选项时才会替换。跨世界确认框正文会列出来源和目标世界。确认框十分钟后失效。

如果客户端无法显示对话框，可用 `/backup list` 查看最多五份备份，用 `/backup create` 创建备份，或用 `/backup restore <编号>` 恢复校验通过的同世界备份。完整浏览、预览、删除、强制恢复和跨世界恢复需要客户端支持对话框。

### 可选材质包

备份浏览和确认面板共用雪景页眉。服务器上第一次有人打开面板或非表单对话框后，玩家下次进服时才可能收到材质包询问。已在线的玩家需要重新进服才能看到提示。拒绝后仍可使用普通对话框。要关闭面板，请在 `plugins/UltiTools/config.yml` 中将 `dialog-panel` 下的 `mode` 设为 `"off"`。从旧版框架升级后，如果缺少这一节，请自行添加。改完执行 `/ul reload`。

### 自定义翻译

与 4.0.2 相比，新增以下翻译键。

- 面板标题和详情 — `backup.panel.title`、`backup.panel.count`、`backup.panel.count_one`、`backup.panel.empty`、`backup.panel.save`、`backup.panel.detail`、`backup.panel.world`、`backup.panel.position`、`backup.panel.level`
- 备份原因 — `backup.panel.death`、`backup.panel.quit`、`backup.panel.manual`、`backup.panel.admin`、`backup.panel.auto`
- 悬停提示和相对时间 — `backup.panel.hint`、`backup.panel.now`、`backup.panel.minutes`、`backup.panel.hours`、`backup.panel.days`
- 恢复操作和警告 — `backup.panel.restore_title`、`backup.panel.restore`、`backup.panel.cross_title`、`backup.panel.cross`、`backup.panel.force_title`、`backup.panel.force`、`backup.panel.warning`
- 删除操作 — `backup.panel.delete_title`、`backup.panel.delete`、`backup.panel.delete_warning`
- 普通对话框退出按钮 — `backup.panel.leave`
- 导航和操作 — `backup.gui.back`、`backup.gui.restore`、`backup.gui.delete`、`backup.gui.preview`
- 列表和状态 — `backup.gui.empty`、`backup.gui.count`、`backup.gui.count_one`、`backup.gui.pending`、`backup.gui.list_failed`
- 删除确认 — `backup.gui.delete_title`、`backup.gui.delete_warning`
- 恢复和确认信息 — `backup.confirm.summary`、`backup.confirm.normal`、`backup.confirm.replaces`
- 玩家状态 — `backup.message.player_dead`、`backup.message.viewer_moved`

如果自定义了以下文案，请更新覆盖文件。

- 从 `backup.confirm.title_other_world` 和 `backup.confirm.button_confirm_other_world` 中删去 `<world>`。标题和按钮不再替换这个占位符，两个世界的名称会显示在正文中。
- 删除以下已停用键的覆盖内容 — `backup.gui.click_delete`、`backup.gui.click_preview`、`backup.gui.click_restore`、`backup.gui.create_new_lore`。

## [4.0.2] - 2026-12-26

Requires UltiTools-API 7.8.0 or later. If you are upgrading from a version before 4.0.0, read the upgrade notes of the 4.0.0 release first; from 4.0.0, also read the 4.0.1 changes.

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.0 以前的版本升级，请先读 4.0.0 版的升级说明；从 4.0.0 升级，请一并阅读 4.0.1 的变更。

### Check before upgrading

- Players who hold only `ultibackup.use` can no longer restore their own backups after this update. To keep that, also grant `ultibackup.restore`, for example `lp group <group> permission set ultibackup.restore true` with LuckPerms. `ultibackup.admin` includes restoring; every `/backup` command still needs `ultibackup.use` as well.
- A backup made in another world is no longer restored directly. Players restore it in the world it was made in; an administrator (`ultibackup.admin`) can restore it anywhere after confirming. This includes death backups: one made in the Nether is restored in the Nether.
- 只授了 `ultibackup.use` 的玩家，更新后不能再自己恢复备份。要照旧，请再授 `ultibackup.restore`，例如使用 LuckPerms 时执行 `lp group <组名> permission set ultibackup.restore true`。`ultibackup.admin` 已包含恢复；所有 `/backup` 命令仍然都需要 `ultibackup.use`。
- 来自其他世界的备份不再直接恢复。玩家要到备份所在的世界恢复；管理员（`ultibackup.admin`）确认后可在任何世界恢复。死亡备份也一样：在下界创建的，要在下界恢复。

### Changed

- Restoring your own backup, by command or in the menu, now needs `ultibackup.restore` or `ultibackup.admin` in addition to `ultibackup.use`. Restoring another player's backup needs `ultibackup.admin`. Without the permission nothing changes and the player is told which permission is missing. Listing, previewing, creating and deleting backups work as before.
- When a backup was made in a different world from the one the restored player is in, or records no world, an administrator gets a confirmation that names both worlds, and other players are told which world the backup is from. If its checksum also fails, the same confirmation says so.
- If the permission is withdrawn while a restore confirmation is open, or the restored player changes world, leaves or rejoins, nothing is restored and the reason is shown.
- The menu and `/backup help` show the restore lines only to players who may restore.
- 通过命令或菜单恢复自己的备份，除 `ultibackup.use` 外，现在还需要 `ultibackup.restore` 或 `ultibackup.admin`。恢复别人的备份需要 `ultibackup.admin`。没有权限时不做任何改动，并提示缺少哪个权限。列出、预览、创建和删除备份不变。
- 备份所在的世界与被恢复玩家当前的世界不同，或备份没有记录世界时，管理员会看到写明两个世界的确认窗口，其他玩家会被告知备份来自哪个世界。如果同时校验失败，在同一个窗口说明。
- 恢复确认窗口打开期间，如果权限被收回，或被恢复的玩家换了世界、离线或重新进服，则不恢复，并说明原因。
- 菜单和 `/backup help` 只对有恢复权限的玩家显示恢复的说明。

### Fixed

- The backup menu and the preview now open when a backup records no world; they show the world as "not recorded".
- 备份没有记录世界时，备份菜单和预览现在可以正常打开，世界显示为「未记录」。

## [4.0.1] - 2026-12-25

Requires UltiTools-API 7.8.0 or later. If you are upgrading from a version before 4.0.0, read the upgrade notes of the 4.0.0 release first.

需要 UltiTools-API 7.8.0 或更高版本。从 4.0.0 以前的版本升级，请先读 4.0.0 版的升级说明。

### Fixed

- The create button in the backup menu now needs `ultibackup.create` and has a 30 second cooldown when you back up yourself, the same as `/backup create`. The button and the command share one cooldown (#76).
- `/backup admin <player>` no longer pauses the server while it looks up a name the server has not cached; the backups open once the lookup finishes (#77).
- When a backup's file is missing or cannot be read, the restore command, the menu and `/backup restore <number> force` now say so and no longer offer a force restore that cannot work. A file that fails its checksum still offers it (#78).
- 在备份菜单中为自己创建备份时，创建按钮现在与 `/backup create` 一样需要 `ultibackup.create` 权限，并有 30 秒冷却。按钮和命令共用同一份冷却（#76）。
- `/backup admin <玩家>` 查询服务器未缓存的名字时不再卡住服务器，查到后再打开备份列表（#77）。
- 备份文件不存在或无法读取时，恢复命令、菜单和 `/backup restore <编号> force` 现在会直接说明，不再提供必然失败的强制恢复。校验失败的文件仍可强制恢复（#78）。

## [4.0.0] - 2026-12-24

### Upgrade notes

- Before upgrading, stop the server and back up `plugins/UltiTools/backups/`, the database and, if it exists, `plugins/UltiTools/backup-server-id`. Update UltiTools-API to 7.8.0, then replace the module JAR.
- Keep `plugins/UltiTools/backup-server-id`, which this version creates. Restore it together with the backups and the database when you move or restore the same server; without it, a new ID is made and earlier backups are no longer listed. Never copy it to another server.
- If several servers share MySQL, upgrade them one at a time and let each finish loading before you start the next. The first one adds a `server_id` column to `backup_metadata`. If two start together, one may refuse to load the module; restart that server, no data is affected.
- To go back to 3.0.0, restore the copy you made before upgrading, on every server that shares the database. If you change only the JAR on a shared database, 3.0.0 again lists and removes the backups of other servers.
- 升级前请停服，并备份 `plugins/UltiTools/backups/`、数据库，以及已有的 `plugins/UltiTools/backup-server-id`。先把 UltiTools-API 更新到 7.8.0，再替换模块 JAR。
- 请保留本版本新建的 `plugins/UltiTools/backup-server-id`。迁移或还原同一台服务器时，要与备份目录、数据库一起还原；缺少它会生成新标识，之前的备份不再列出。切勿复制到其他服务器。
- 多台服务器共用 MySQL 时请逐台升级，等一台加载完成再启动下一台。第一台会给 `backup_metadata` 表新增 `server_id` 列。两台同时启动时，其中一台可能拒绝加载本模块，重启那台即可，数据不受影响。
- 如需换回 3.0.0，请还原升级前的备份；共用数据库的服务器要一起换回。共用数据库时如果只换 JAR，3.0.0 又会列出并清理其他服务器的备份。

### Changed

- Servers sharing a database now list, restore, delete and prune only their own backups. A backup made before this version is listed only on the server that still has its intact file (#57).
- Backups are now written in the background, so automatic, death, quit and menu backups no longer pause the server. If an automatic round is still being written when the next one is due, that round is skipped with a warning. Stopping the server waits for backups still in the queue (#58).
- 共用数据库的服务器现在只列出、恢复、删除和清理自己的备份。本版本之前创建的备份，只在仍保有完好文件的那台服务器上列出（#57）。
- 备份改在后台写入，自动、死亡、退出和菜单触发的备份不再卡住服务器。下一轮自动备份开始时若上一轮还没写完，会跳过该轮并记录警告。停服时会等待排队中的备份写完（#58）。
- Require UltiTools-API 7.8.0 or later (`api-version: 780`, previously 7.1.0). Upgrade the framework before replacing the module JAR; an older framework refuses to load this module.
- UltiTools-API 7.8.0 changes two storage defaults. On SQLite, `sqlite.synchronous` is now `NORMAL`: a power loss or operating system crash can lose the last few commits, so a recent backup may no longer be listed although its file is still on disk. Set it to `FULL` in the framework's `config.yml` and restart to sync every commit. On MySQL, a statement that gets no reply for 30 seconds now fails (`mysql.socketTimeout`, previously unlimited).
- 最低要求提高到 UltiTools-API 7.8.0（`api-version: 780`，此前为 7.1.0）。请先升级框架，再替换模块 JAR；更早的框架会拒绝加载本模块。
- UltiTools-API 7.8.0 改了两个存储默认值。SQLite 的 `sqlite.synchronous` 现为 `NORMAL`：断电或操作系统崩溃可能丢失最后几次提交，最近的备份可能不再列出，但文件仍在磁盘上。如需每次提交都落盘，请在框架的 `config.yml` 中设为 `FULL` 并重启。MySQL 语句 30 秒内没有响应即报错（`mysql.socketTimeout`，此前不限时）。

### Fixed

- Restoring a backup whose ender chest was empty now empties the ender chest; before, items added since stayed in it. This applies when `backup_enderchest` is on (#70).
- A restore now applies exactly the contents that passed the checksum, even if the file is replaced meanwhile (#68).
- `/backup restore <number> force` now warns about a damaged backup only when the check fails, and the result message and the log say whether it passed (#64, #66).
- 恢复末影箱为空的备份时，现在会清空末影箱；此前，之后放进去的物品会留在里面。仅在 `backup_enderchest` 开启时生效（#70）。
- 恢复时应用的就是通过校验的那份内容，即使文件在此期间被替换（#68）。
- `/backup restore <编号> force` 现在只在校验失败时警告备份损坏，结果提示和日志会写明校验是否通过（#64、#66）。
- Keep the backup file when the database connection is lost while its record is being saved, for example after the MySQL timeout above. MySQL may still store the record afterwards; before, the file had already been deleted, leaving a listed backup that could not be restored. The backup is still reported as failed, and the console names the kept file.
- 保存备份记录时数据库连接中断（例如上述 MySQL 超时），现在会保留备份文件。MySQL 之后仍可能写入该记录；此前文件已被删除，列表中会留下无法恢复的备份。该次备份仍提示失败，控制台会写明保留的文件。

## [3.0.0] - 2026-12-07

### Changed

- Require UltiTools-API 7.1.0 (`api-version: 710`), Paper 26.3, and Java 25. Archive the backup directory and metadata database before upgrading: 6.x cannot restore items saved on the newer server.
- Switch to MiniMessage catalogues for English and Simplified Chinese. `language: auto` uses each player's client language; `fallback-language` controls console text. Copy customized legacy `lang/` entries to `plugins/UltiTools/pluginConfig/UltiBackup/messages/<locale>.yml` using the [key and placeholder mapping](docs/migration-6x-to-7x.md), then run `/ul reload UltiBackup`. Old overrides are not imported.
- Backup screens use the framework's Grid controls. The lower inventory can be rearranged, but backup icons and preview copies cannot be taken. On icons, double-click is ignored and a second left-click on the same slot within 250 ms is suppressed. Closing the screen before the next UI tick discards its pending click action.
- UltiTools-API 7.1.0 hides the entire player-only backup command tree from the console, including bare `/backup` and its aliases. Paper now reports `Unknown or incomplete command` instead of the 6.x in-game-only message. Players with permission can still use the commands in game.

### Fixed

- Fix a 6.x defect that let a second backup for the same player in the same millisecond overwrite the first. Colliding backups use separate files; when the retention limit is reached, the newer backup wins a timestamp tie. Existing files, backup timestamps, YAML, checksums, and database columns are unchanged.
- 修复 6.x 中同一玩家在同一毫秒创建第二份备份会覆盖第一份的问题。撞名时分别保存；达到保留上限时，同毫秒优先保留较新的一份。既有文件、备份时间、YAML、校验方式和数据库列不变。
- Force restore now checks again, when Confirm is clicked, that the target is still online on the same connection. If the target left (or left and rejoined) while the confirmation screen was open, the admin sees the existing "player is offline" message and nothing is restored or logged. Before, the restore was applied to the departed player object, had no effect, and was still reported and logged as a success.
- 强制恢复在点击确认时重新检查目标是否仍以同一连接在线。确认界面打开期间目标下线（或下线后重连）时，管理员看到原有的「玩家不在线」提示，不执行恢复、不记日志。此前恢复会写到已离开的玩家对象上，不生效，却仍提示并记录为成功。

## [2.0.0] - 2026-10-21

### Changed

- Require the released UltiTools-API 6.3.0 dependency. This is an independent MAJOR upgrade from
  the served 1.0.0 line: the module's UltiTools API level rises from 620 to 630, so operators must
  upgrade the framework before replacing the module JAR. The catalogue identity remains `ultibackup`.
- 要求使用已发布的 UltiTools-API 6.3.0 依赖。这是相对于当前提供的 1.0.0 版本线的独立主版本升级：模块的 UltiTools API
  级别从 620 升至 630，因此管理员必须先升级框架，再替换模块 JAR。模块目录中的标识仍为 `ultibackup`。
- Automatic backups now follow a new key, `auto_backup.interval_seconds` in `config/backup.yml`, in seconds
  (default 1800, the same 30 minutes as before; 1 to 107374182). The interval is scheduled by UltiTools 6.3.0's
  config-bound scheduling: a changed value applies at `/ul reload` without moving the next backup earlier or later
  than the new interval allows, and an out-of-range value is refused, keeping the running interval, with the reload
  reported as partial. The first automatic backup still comes one interval after the module starts. The old minutes
  key `auto_backup.interval` no longer takes effect; it is never rewritten or converted, because a value of `30`
  read as seconds would have meant a backup every 30 seconds. If it holds anything other than its default 30, the
  module logs one warning at load and after each `/ul reload`, in the server's language, naming
  `auto_backup.interval_seconds`. The old key is still checked against 1-1440, so a value outside that range
  still refuses the module (see the README's known limitations). A server's
  existing file gains the new key with its default at the first start. Existing values stay unchanged, and the
  old default comment above `auto_backup.interval` is replaced with a deprecation notice.
- 自动备份现在按新的键 `config/backup.yml` 中的 `auto_backup.interval_seconds` 执行，单位为秒（默认 1800，即与之前相同的
  30 分钟；范围 1 到 107374182）。间隔由 UltiTools 6.3.0 的配置绑定调度负责：修改后的值在 `/ul reload` 时生效，下一次备份
  不会因此提前或推迟到新间隔允许的范围之外；超出范围的值会被拒绝，保持当前运行的间隔，并将重载报告为部分完成。第一次自动备份
  仍在模块启动后一个间隔时执行。旧的分钟键 `auto_backup.interval` 不再生效，也从不被改写或换算，因为把 `30` 当作秒读取
  将意味着每 30 秒备份一次。若它不是默认值 30，模块会在加载时以及每次 `/ul reload` 后按服务器语言警告一次，并指出
  `auto_backup.interval_seconds`。旧键仍按 1-1440 校验，超出范围的值仍会使模块被拒绝加载（见 README 的已知限制）。
  服务器已有的配置文件会在首次启动时加入带默认值的新键。已有配置值不变，`auto_backup.interval` 上方的旧默认注释会刷新为弃用说明。

- This version requires UltiTools 6.3.0 or later and declares `api-version: 630` in `plugin.yml` (the released 1.0.0 declared `620`).
  The config-bound scheduling above exists only from UltiTools 6.3.0: an older framework would ignore it and run
  the automatic backup once at load instead of on the interval, so an older framework now refuses to load the
  module and logs a warning instead. The README's framework minimum now says UltiTools 6.3.0+
  (UltiKits/UltiTools-Reborn#544).
- 本版本需要 UltiTools 6.3.0 或更高版本，并在 `plugin.yml` 中声明 `api-version: 630`（已发布的 1.0.0 声明的是 `620`）。上述配置绑定调度
  只在 UltiTools 6.3.0 及以上存在：更早的框架会忽略它，只在加载时执行一次自动备份而不是按间隔执行，因此现在更早的框架会
  拒绝加载本模块并记录一条警告。README 中的框架最低版本已改为 UltiTools 6.3.0+（UltiKits/UltiTools-Reborn#544）。

- `plugin.yml` now declares `identify-string: ultibackup`, the key of this module's entry in the UltiCloud
  catalogue. The framework's update check and `/upm update` skip a module that does not declare it, so this module
  now takes part in both: a later published version carrying the same key is reported at startup and can be
  installed with `/upm update` (UltiKits/UltiTools-Reborn#474).
- `plugin.yml` 现在声明 `identify-string: ultibackup`，即本模块在 UltiCloud 模块目录中的条目键。框架的更新检查和
  `/upm update` 会跳过未声明该键的模块，因此本模块现在会参与两者：带有同一键的更高发布版本会在启动时提示，
  并可用 `/upm update` 安装（UltiKits/UltiTools-Reborn#474）。

### Fixed

- Deleting a backup now removes its database row first and its content file after it, so a failed database
  delete no longer leaves a row pointing at a missing file. Deleting a backup whose row is already gone (for
  example two admins deleting the same backup from open menus) now answers `Backup not found!` instead of
  `Backup deleted!`. If the file cannot be deleted after its row is gone, the console names the file.
  A database failure while saving a new backup now removes the backup file that was just written, once a lookup
  confirms no row was stored, and tells the player the backup failed, instead of leaving an orphan file and no
  reply; if the row was stored after all, or the lookup cannot tell, the file is kept and the console says so. A failure while pruning old backups
  after a new one was saved is logged and no longer reports the saved backup as failed (UltiKits/UltiBackup#29).
- 删除备份时现在先删除数据库记录、再删除内容文件，数据库删除失败不再留下指向已丢失文件的记录。删除一个记录已不存在的备份
  （例如两名管理员在各自打开的菜单中删除同一个备份）时，现在提示"找不到备份"而不是"备份已删除"；记录删除后若文件无法删除，
  控制台会写出该文件。保存新备份时数据库出错，现在会在查询确认没有写入记录后删除刚写入的备份文件并告知玩家备份失败，不再留下孤立文件且无任何回复；
  若记录其实已写入，或无法确认，则保留文件并在控制台说明；
  新备份保存后清理旧备份出错时只记录日志，不再把已保存的备份报告为失败（UltiKits/UltiBackup#29）。

- A backup taken with `backup_exp: false` no longer resets the player's experience to level 0 when it is
  restored after `backup_exp` was turned on. Such a backup now holds no experience at all, and restoring
  it leaves experience as it is; its preview shows the level as not backed up. Backup files written by
  earlier versions still load, and still restore the experience they carry (UltiKits/UltiBackup#27).
- 在 `backup_exp: false` 时创建的备份，在之后开启 `backup_exp` 再恢复时，不再把玩家经验重置为 0 级。这类备份现在完全不含经验，
  恢复时保持玩家当前经验不变；其预览中等级显示为未备份。旧版本写出的备份文件仍可加载，并照旧恢复其中的经验
  （UltiKits/UltiBackup#27）。

- The automatic-backup interval in `config/backup.yml` now takes effect. Before, automatic backups ran every
  30 minutes whatever the file said: `auto_backup.interval` was read by nothing. The interval is now set by
  `auto_backup.interval_seconds` (see "Changed" above), and the first automatic backup comes one interval after
  the module starts; it used to run as the module started (UltiKits/UltiBackup#24).
- `config/backup.yml` 中的自动备份间隔现在会生效。此前无论文件写多少，自动备份都每 30 分钟执行一次：没有任何代码读取
  `auto_backup.interval`。间隔现在由 `auto_backup.interval_seconds` 设置（见上方"Changed"），第一次自动备份在模块启动后
  一个间隔时执行；此前模块启动时就会立即执行一次（UltiKits/UltiBackup#24）。

- `/backup create`, `/backup saveall` and `/backup admin create <player>` now read the player's
  inventory, armor, off-hand, ender chest and experience on the server's main thread, at the moment the
  command runs; only writing the file and the database row happens in the background. The whole
  command used to run in the background, so a backup could capture an inventory while it was changing
  (UltiKits/UltiBackup#13).
- `/backup create`、`/backup saveall` 与 `/backup admin create <玩家>` 现在在命令执行时于服务器主线程读取玩家的背包、护甲、副手、
  末影箱与经验，只有写入文件和数据库在后台进行。此前整个命令都在后台运行，备份可能在背包变化的同时读取到不一致的内容
  （UltiKits/UltiBackup#13）。

- Restoring a backup whose items cannot be read no longer empties the player's inventory and reports
  success; the restore is refused and the inventory is left as it was. A backup file that is not
  valid YAML, that has no inventory section, that is cut off before its end, or whose entries are not
  what this module writes (a part that is not text, armor without the off-hand entry or the reverse,
  an experience value that is missing or not a number), is refused as a load
  failure, and a part holding a slot outside the inventory it is restored to cannot be read. When experience is
  restored, a negative level or a progress outside 0-1 is refused the same way, before anything changes (its
  part is named `expLevel` or `expProgress`). The console names the
  backup, the player and the part that could not be read, and the backup preview logs an unreadable
  part the same way (UltiKits/UltiBackup#21).
- 修复：恢复一个物品数据无法读取的备份时，不再清空玩家背包并报告成功；恢复被拒绝，背包保持原样。
  不是合法 YAML、缺少物品栏部分、在结尾之前被截断，或条目不是本模块写入的形式（某部分不是文本、有护甲而无副手条目或反之、经验值缺失或不是数字）的备份文件按加载失败处理；某一部分中超出其所恢复到的物品栏范围的槽位视为无法读取。恢复经验时，负的等级或 0-1 之外的经验进度同样在任何改动之前被拒绝（部分名为 `expLevel` 或 `expProgress`）。控制台会写明备份、玩家和无法读取的部分，
  备份预览遇到无法读取的部分也会同样记录（UltiKits/UltiBackup#21）。
- Restoring a backup no longer destroys the armor and off-hand item the player is wearing when there
  is no armor to put back: with `backup_armor: false`, or with a backup taken while it was `false`,
  the restore replaces only the inventory's storage slots (UltiKits/UltiBackup#25).
- 修复：没有可恢复的护甲时（`backup_armor: false`，或备份是在该设置为 `false` 时创建的），恢复备份不再销毁玩家
  正穿戴的护甲与副手物品；恢复只替换背包的存储格（UltiKits/UltiBackup#25）。

- Reloading this module (`/ul reload` or `/ul reload UltiBackup`) now re-reads `config/backup.yml` and refreshes the
  language files, so an edited value such as `max_backups_per_player` applies to the next backup
  without a restart. Previously this module's reload method replaced the framework's and only logged
  a line, so neither step ran and the reload reported success without reloading anything.
  UltiTools 6.3.0 also runs its `@ConditionalOnConfig` drift check at this point (this module has no
  conditional beans, so it reports nothing) and logs its own per-module reload line
  (UltiKits/UltiBackup#14).
- After `/upm uninstall UltiBackup`, this module's commands are now really removed and its listeners
  stop firing. Previously this module's unload method replaced the framework's and only logged a
  line, so both stayed active until the server restarted (UltiKits/UltiBackup#14).
- `/backup list`, the backup browser's item lore and the backup preview's info panel now label each
  backup's reason with the language file's text in the server's `language` (`Death Backup`,
  `Quit Backup`, `Auto Backup`, `Manual Backup`, `Admin Backup`, or `Unknown` for a missing or
  unrecognised value). Previously all three showed the stored constant (`DEATH`, `QUIT`, `AUTO`,
  `MANUAL`, `ADMIN`, or `UNKNOWN`) whatever the language, and the six `backup.reason.*` language
  keys were never used (UltiKits/UltiBackup#15).
- Nine of this module's console lines now come from the language files and follow the framework's
  `language` setting: the enable line, backup created, backup creation failed, a backup's checksum
  that could not be read, a backup's content that could not be loaded, restore done, restore failed,
  the automatic-backup summary, and the force-restore warning. Previously they were English whatever
  `language` said; the English wording is unchanged.
- 重载本模块（`/ul reload` 或 `/ul reload UltiBackup`）现在会重新读取 `config/backup.yml` 并刷新语言文件，修改后的
  `max_backups_per_player` 等配置无需重启即可对下一次备份生效。此前本模块的重载方法替换了框架的重载方法且
  只输出一行日志，这两步都不会执行，重载报告成功却什么也没有重载。UltiTools 6.3.0 还会在此时执行
  `@ConditionalOnConfig` 漂移检查（本模块没有条件注册的 Bean，因此不会报告任何内容）并输出框架自身的模块重载日志
  （UltiKits/UltiBackup#14）。
- 执行 `/upm uninstall UltiBackup` 后，本模块的命令现在会被真正移除，其监听器也不再触发。此前本模块的卸载
  方法替换了框架的卸载方法且只输出一行日志，因此两者都会一直保持生效，直到服务器重启
  （UltiKits/UltiBackup#14）。
- `/backup list`、备份浏览界面物品说明和备份预览信息面板现在按服务器的 `language` 用语言文件中的文字标注
  每个备份的原因（`死亡备份`、`退出备份`、`自动备份`、`手动备份`、`管理员备份`，缺失或无法识别时为 `未知`）。
  此前三处都显示存储的常量（`DEATH`、`QUIT`、`AUTO`、`MANUAL`、`ADMIN` 或 `UNKNOWN`），不随语言变化，
  六个 `backup.reason.*` 语言键从未被使用（UltiKits/UltiBackup#15）。
- 本模块的九条控制台日志现在取自语言文件，随框架的 `language` 设置变化：启用日志、备份已创建、备份创建失败、
  备份校验和无法读取、备份内容无法加载、恢复成功、恢复失败、自动备份汇总，以及强制恢复警告。此前无论 `language`
  如何设置都是英文；英文措辞不变。

### Removed

- The module's own console lines `UltiBackup has been disabled!` (on unload) and
  `UltiBackup configuration reloaded!` (on `/ul reload` or `/ul reload UltiBackup`). Both were English literals, not
  language keys, so no language file changes. UltiTools 6.3.0 logs one reload line per module
  (`Module 'UltiBackup' reloaded.`) (UltiKits/UltiBackup#14).
- 移除本模块自身的控制台行 `UltiBackup has been disabled!`（卸载时）和
  `UltiBackup configuration reloaded!`（`/ul reload` 或 `/ul reload UltiBackup` 时）。两者均为英文字面量而非语言键，
  因此语言文件没有变化。UltiTools 6.3.0 会为每个模块输出一行重载日志（`Module 'UltiBackup' reloaded.`）（UltiKits/UltiBackup#14）。
