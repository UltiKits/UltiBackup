# UltiBackup

[![UltiTools Module](https://img.shields.io/badge/UltiTools-Module-blue)](https://github.com/UltiKits/UltiTools-Reborn)
[![UltiTools-API](https://img.shields.io/badge/UltiTools--API-7.15.0%2B-blue)](https://github.com/UltiKits/UltiTools-Reborn)

**UltiBackup** 是 UltiTools-API 框架的一个插件模块，为 Minecraft 服务器提供玩家背包备份与恢复功能。支持自动备份、手动备份、GUI 管理和数据完整性校验。

## ✨ 功能特性

### 核心功能

- 💾 **完整备份** - 备份背包、装备、副手、末影箱、经验值和位置信息
- 🔄 **备份恢复** - 通过 GUI 或命令快速恢复任意备份
- 🔍 **备份预览** - 恢复前预览备份内容（背包/装备/末影箱分页查看）
- 🛡️ **数据校验** - SHA-256 校验和验证，检测文件损坏或篡改

### 自动备份

- ⏱️ **定时备份** - 可配置的自动备份间隔（`auto_backup.interval_seconds`，单位秒，默认 1800 秒即 30 分钟）
- 💀 **死亡备份** - 玩家死亡时自动备份（可开关）
- 🚪 **退出备份** - 玩家离线时自动备份（可开关）
- 📦 **批量备份** - 管理员一键备份所有在线玩家

### 数据管理

- 📊 **备份上限** - 每个玩家最多保留 N 个备份（自动清理旧备份）
- 🗑️ **删除备份** - 支持手动删除不需要的备份
- 🔓 **强制恢复** - 对损坏的备份提供强制恢复选项（带确认提示）

### 用户体验
- 🖥️ **交互式 GUI** - 美观的备份管理界面，支持分页浏览
- ⏳ **操作冷却** - 防止滥用的命令冷却机制
- 🌍 **多语言支持** - 内置中文和英文支持

## 📦 安装

### 依赖项
- **UltiTools-API 7.15.0 or later** - 核心框架。本模块声明 `api-version: 71500`，更早的框架会拒绝加载它

### 安装步骤
1. 确保已安装 UltiTools-API
2. 将 `UltiBackup.jar` 放入 `plugins/UltiTools/plugins/` 目录
3. 重启服务器（`/ul reload` 只重载配置，不会加载新的模块 JAR）
4. 编辑配置文件 `plugins/UltiTools/pluginConfig/UltiBackup/config/backup.yml`

## ⚙️ 配置说明

### backup.yml

```yaml
# 自动备份配置
auto_backup:
  enabled: true                # 是否启用自动备份
  interval_seconds: 1800       # 自动备份间隔（秒，1-107374182）/ automatic backup interval (seconds)
  interval: 30                 # 已弃用，不再生效 / deprecated, no longer used
  on_death: true               # 玩家死亡时备份
  on_quit: true                # 玩家退出时备份

# 备份上限
max_backups_per_player: 10     # 每个玩家最多保留的备份数量

# 备份内容配置
backup_armor: true             # 是否备份装备
backup_enderchest: true        # 是否备份末影箱
backup_exp: true               # 是否备份经验值
```

> 定时备份和退出备份会先与该玩家在本服最新的一份备份比较。物品和经验都没变时不再重复保存，也不清理旧备份。只和最新一份比较，不和更早的备份比较。世界和位置不参与比较，因此列表里最新一份备份的世界和位置可能早于玩家最后所在的地方。最新一份备份缺失或损坏时会照常保存。手动、死亡和管理员备份每次都保存。
>
> Scheduled and quit backups are first compared with the player's newest backup on this server. If the items and experience are unchanged, nothing is saved and no old backup is removed. Only the newest backup is compared, not earlier ones. World and position are not compared, so the newest backup can show an earlier world and position than the player's last one. If the newest backup is missing or damaged, a new one is saved. Manual, death and administrator backups are always saved.

> 上一轮定时备份仍有写入未完成时，跳过本轮，并记录一条包含上轮剩余写入数的警告。下一次定时检查时若已完成，则照常备份。死亡、退出、手动和管理员备份仍按提交顺序排队。
> If a scheduled round is still writing, the next round is skipped with one warning showing the number of unfinished writes from that round. The next interval checks again. Death, quit, manual and admin backups still queue in submission order.

> **自动备份间隔的键已更改 / The automatic-backup interval key changed.** 自动备份现在按
> `auto_backup.interval_seconds`（秒，默认 1800）执行，并可通过 `/ul reload` 生效。旧的分钟键
> `auto_backup.interval` 不再生效，也不会被改写或换算：若它不是默认值 30，模块会在加载时以及每次 `/ul reload` 后警告一次。请改用新键设置间隔。
> Automatic backups now follow `auto_backup.interval_seconds` (seconds, default 1800), applied by `/ul reload`.
> The old minutes key `auto_backup.interval` no longer takes effect and is never rewritten or converted; if it
> holds anything other than its default 30, the module logs one warning at load and after each `/ul reload`. Set the new key instead.

### 已知限制 / Known limitations

- 旧的分钟键 `auto_backup.interval` 虽已不再生效，仍按 1-1440 校验：超出该范围的值会使模块在启动时被拒绝加载，并使本模块的
  `/ul reload` 失败。请保持该值在 1-1440 之间，或删除这一行（下次启动时模块会以默认值 30 重新加入它）。
- The old minutes key `auto_backup.interval` drives nothing but is still checked against 1-1440: a value outside that
  range refuses the module at start and makes this module's `/ul reload` fail. Keep it within 1-1440, or delete the
  line (the module adds it back with its default 30 at the next start).
- 多台服务器共享 MySQL 且 `backup_metadata` 表还没有 `server_id` 列时，请逐台升级：等第一台加载完成后再启动下一台。同时启动时，
  其中一台可能因该列已被另一台添加而拒绝加载本模块；重启这台服务器即可，数据不受影响。
- When several servers share MySQL and `backup_metadata` has no `server_id` column yet, upgrade them one at a time: let
  the first finish loading before starting the next. If they start together, one may refuse to load this module because
  the other has just added the column. Restart that server; no data is affected.
- 保存备份时数据库连接中断，插件无法确认记录是否已写入，玩家仍会看到「创建备份失败」。备份文件会保留，控制台会写明其路径。
- If the database connection is lost while a backup is being saved, the module cannot tell whether the record was
  stored, and the player still sees that the backup failed. The backup file is kept and the console names it.
- 删除备份时数据库超时，但删除随后生效，会在 `backups/` 目录留下一个没有记录的旧文件，不影响其他备份。
- If deleting a backup times out but the database completes it afterwards, its old file stays in `backups/` without a
  record. Other backups are not affected.

## 📜 命令

### 玩家命令

| 命令 | 描述 | 权限 |
|------|------|------|
| `/backup` | 打开备份管理 GUI | `ultibackup.use` |
| `/backup list` | 打开备份管理 GUI，与 `/backup` 相同 | `ultibackup.use` |
| `/backup create` | 创建手动备份 | `ultibackup.use` 和 `ultibackup.create` |
| `/backup restore <编号>` | 恢复指定编号的备份（最新一份为 1，悬停列表中的条目可看到编号） | `ultibackup.use` 和 `ultibackup.restore` |
| `/backup restore <编号> force` | 确认后恢复，校验失败也可以 | `ultibackup.use` 和 `ultibackup.restore` |
| `/backup help` | 显示帮助信息 | `ultibackup.use` |

### 管理员命令

| 命令 | 描述 | 权限 |
|------|------|------|
| `/backup saveall` | 备份所有在线玩家 | `ultibackup.use` 和 `ultibackup.admin` |
| `/backup admin <玩家>` | 查看指定玩家的备份 | `ultibackup.use` 和 `ultibackup.admin` |
| `/backup admin create <玩家>` | 为指定玩家创建备份 | `ultibackup.use` 和 `ultibackup.admin` |

### 命令别名

- `/backup`, `/invbackup`, `/bk`

## 🔑 权限节点

### 玩家权限

| 权限 | 描述 | 默认 |
|------|------|------|
| `ultibackup.use` | 打开备份菜单，查看、列出和预览自己的备份 | op |
| `ultibackup.restore` | 恢复自己的备份（命令和菜单）。备份须来自当前所在的世界 | op |
| `ultibackup.create` | 创建手动备份（命令和菜单按钮，共用 30 秒冷却） | op |
| `ultibackup.delete` | 删除备份 | op |
| `ultibackup.auto` | 享受自动备份 | op |

默认仅 OP 拥有以上权限。启用定时、死亡或退出备份不会自动授予玩家权限。普通玩家需要单独获得 `ultibackup.auto`。例如，使用 LuckPerms 时，在控制台执行 `lp group default permission set ultibackup.auto true`，即可让默认组享受已启用的自动备份，无需授予查看、手动创建或删除权限。

### 管理员权限

| 权限 | 描述 | 默认 |
|------|------|------|
| `ultibackup.admin` | 管理员权限（查看、创建、恢复和删除他人备份；包含恢复自己的备份；确认后可跨世界恢复） | op |

### 恢复权限 / Restore permission

- 所有 `/backup` 命令和菜单都需要 `ultibackup.use`。在此之外，恢复自己的备份需要 `ultibackup.restore` 或 `ultibackup.admin`，恢复别人的备份只认 `ultibackup.admin`。没有恢复权限的玩家仍可查看、列出和预览备份，菜单和 `/backup help` 不显示恢复的说明。
- **从 4.0.1 或更早版本更新**：只授了 `ultibackup.use` 的玩家更新后不能再自己恢复备份。要照旧，请再授 `ultibackup.restore`。
- 使用 LuckPerms 时，在控制台执行 `lp group <组名> permission set ultibackup.restore true` 即可授给一个组；管理组请执行 `lp group admin permission set ultibackup.use true` 和 `lp group admin permission set ultibackup.admin true`；`ultibackup.admin` 已包含恢复，但不包含 `ultibackup.use`。
- 恢复是整份替换：背包、护甲、副手、末影箱和经验会换成备份里的内容（按备份内容和当前配置），现有内容不保留。
- Every `/backup` command and the menu need `ultibackup.use`. On top of that, restoring your own backups needs `ultibackup.restore` or `ultibackup.admin`, and restoring another player's backup needs `ultibackup.admin`. Without a restore permission, players can still open the menu and list and preview backups; the restore lines are hidden in the menu and in `/backup help`.
- **Updating from 4.0.1 or earlier:** players who hold only `ultibackup.use` can no longer restore their own backups. To keep that, also grant `ultibackup.restore`.
- With LuckPerms, run `lp group <group> permission set ultibackup.restore true` in the console to grant it to a group. For an administrator group, run `lp group admin permission set ultibackup.use true` and `lp group admin permission set ultibackup.admin true`; `ultibackup.admin` includes restoring but not `ultibackup.use`.
- A restore replaces the inventory, armor, off-hand, ender chest and experience with the backup's contents, as far as the backup holds them and the configuration restores them. What the player has now is not kept.

### 来自其他世界的备份 / Backups from another world

- 备份会记录创建时所在的世界，并与被恢复玩家当前所在的世界比较。相同时普通恢复命令可直接恢复，菜单恢复仍需确认。
- 不同，或备份没有记录世界时：有 `ultibackup.admin` 的人会看到确认窗口，正文写明来源世界和目标世界，确认后才恢复；其他玩家会被告知备份来自哪个世界，可以到那个世界恢复，或联系管理员。例如在下界死亡时的备份，玩家要回到下界恢复。
- 确认窗口打开期间，如果权限被收回，或被恢复的玩家换了世界、离线或重新进服，则不恢复。如果对话框仍在，点击确认会显示原因。
- A backup records the world it was made in, which is compared with the world the restored player is in now. If they match, the ordinary command restores directly. The menu still asks for confirmation.
- If they differ, or the backup records no world, someone with `ultibackup.admin` gets a confirmation: the body names both worlds. Everyone else is told which world the backup is from and can restore it there or ask an administrator. A backup made on death in the Nether, for example, is restored by going back to the Nether.
- If the permission is withdrawn while the confirmation is open, or the restored player changes world, leaves or rejoins, nothing is restored. If the dialog is still open, pressing Confirm shows the reason.

## 🏗️ 架构设计

### 项目结构

```
com.ultikits.plugins.backup/
├── UltiBackup.java             # 插件主类
├── commands/
│   └── BackupCommand.java      # 命令执行器
├── config/
│   └── BackupConfig.java       # 配置类
├── entity/
│   ├── BackupMetadata.java     # 备份元数据（数据库）
│   └── BackupContent.java      # 备份内容（文件）
├── gui/
│   ├── BackupGUI.java          # 备份列表 GUI
│   ├── BackupPreviewGUI.java   # 备份预览 GUI
│   └── ForceRestoreConfirmPage.java  # 强制恢复确认页
├── listener/
│   └── BackupListener.java     # 事件监听器
└── service/
    └── BackupService.java      # 备份服务
```

### 冷热数据分离

UltiBackup 采用冷热数据分离架构，优化存储性能：

```
┌─────────────────────────────────────────────────────────────┐
│                     备份数据存储架构                          │
├─────────────────────────────────────────────────────────────┤
│                                                             │
│  热数据 (HOT) - 数据库存储                                   │
│  ┌─────────────────────────────────────────┐               │
│  │ BackupMetadata                          │               │
│  │ - UUID、玩家名、时间戳                    │               │
│  │ - 文件路径、SHA-256 校验和                │               │
│  │ - 位置信息、经验等级                      │               │
│  └─────────────────────────────────────────┘               │
│                                                             │
│  冷数据 (COLD) - 文件存储                                    │
│  ┌─────────────────────────────────────────┐               │
│  │ YAML 文件 (backups/{uuid}_{time}.yml)   │               │
│  │ - 序列化的物品数组                        │               │
│  │ - 装备、副手、末影箱内容                  │               │
│  │ - 经验数据                               │               │
│  └─────────────────────────────────────────┘               │
│                                                             │
└─────────────────────────────────────────────────────────────┘
```

### 数据完整性校验

每个备份文件包含 SHA-256 校验和：

```yaml
# !!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!
# DO NOT MODIFY THIS FILE! 请勿修改此文件！
# Checksum: abc123def456...
#
format: 2
inventory: ...
armor: ...
offhand: ...
enderchest: ...
expLevel: 30
expProgress: 0.85
complete: true
```

`expLevel`/`expProgress` are written only when `backup_exp` was on for that backup; `format` is always the first key and `complete` always the last, so a file with `format` that does not end with `complete` is refused as incomplete. A file without `format` was written by an earlier version and still loads. /
仅当备份时开启了 `backup_exp` 才写入 `expLevel`/`expProgress`；`format` 始终是第一个键，`complete` 始终是最后一个键，因此带有 `format` 却不以 `complete` 结尾的文件会被视为不完整而拒绝。不带 `format` 的文件由早期版本写入，仍可加载。

普通恢复命令和备份菜单都会在恢复前验证校验和。校验和不匹配时，普通命令会停止恢复并发出警告，建议使用强制恢复。要强制恢复，请另行执行 `/backup restore <编号> force`。如果是在备份菜单中恢复，校验和不匹配时会打开确认窗口。强制恢复命令也会打开该窗口。确认强制恢复时，系统会校验实际读取的备份内容。校验和不匹配不会阻止强制恢复。恢复成功后，聊天消息和审计日志都会显示校验结果。备份文件不存在或无法读取时，只会提示原因，不提供强制恢复。

## 🖼️ GUI 预览

### 备份列表

- 分页显示所有备份（每页 8 个，未加载材质包时使用普通对话框）
- 选择备份查看详情，返回时保留页码。预览使用只读面板，无材质包时使用普通对话框。恢复（需要恢复权限）和删除都要再次确认。删除与备份写入按提交顺序在后台执行。等待结果时可以继续游戏。界面仍打开时会显示删除结果并刷新，已被清理的备份会提示不存在。
- 显示备份时间、原因、位置信息
- 恢复后显示结果页，可返回列表，也可按 Esc 关闭

### 备份预览

- 三个标签页：背包 / 护甲与副手 / 末影箱
- 只读模式，不可修改
- 药水和药箭按自身颜色显示
- 面板按背包位置显示 9×4 格，最下方是快捷栏。普通对话框每页最多列出九组物品，保留原格号和数量。悬停在物品图标上可查看真实类型、名称、耐久、附魔、药水效果和描述。描述最多显示 20 行，超出时提示剩余行数。类型和附魔随客户端语言显示，物品名和描述保留颜色。潜影盒和收纳袋最多列出 10 样物品，并提示剩余数量。空页会显示“没有物品”，未备份和读取失败会分别提示。切页时复用本次打开的内容，并重新检查权限和备份记录。关闭后直接回到游戏。

### 恢复确认

- 校验失败时显示警告
- 跨世界恢复时写明来源世界和目标世界；两种情况同时出现时在同一个窗口说明
- 对话框显示备份时间和玩家。确认后会替换当前背包，护甲、副手、末影箱和经验仅在已备份且启用相应选项时替换。
- 选择“取消”会收到取消提示。对话框被打断或等待 10 分钟超时都不会恢复。

## 📊 备份原因

| 原因 | 触发条件 |
|------|---------|
| `MANUAL` | 玩家手动创建 |
| `AUTO` | 定时自动备份 |
| `DEATH` | 玩家死亡触发 |
| `QUIT` | 玩家退出触发 |
| `ADMIN` | 管理员创建 |

## 🌍 多语言

支持的语言：

- 🇨🇳 简体中文 (zh)
- 🇺🇸 English (en)

在框架配置中使用 `language: auto` 时，玩家收到其客户端语言的消息；控制台使用 `fallback-language`。
要覆盖内置文案，请在 `plugins/UltiTools/pluginConfig/UltiBackup/messages/<locale>.yml` 中写入要替换的键，再执行 `/ul reload UltiBackup`。
只有一人备份成功时，`/backup saveall` 回执和自动备份日志分别使用 `backup.message.saveall_complete_one` 和 `backup.log.auto_completed_one`。旧文件缺少这些键时会使用内置文案。
升级不会自动导入 `lang/` 中的自定义内容；按[旧文案对照表](docs/migration-6x-to-7x.md)迁移键名、MiniMessage 颜色和命名参数。

升级前请停服，并另存 `plugins/UltiTools/backups/`、数据库和已有的 `plugins/UltiTools/backup-server-id` 文件。从 4.0.0 或更高版本换回 3.0.0 时请还原这份副本；
共用数据库时如果只换 JAR，3.0.0 会列出并清理其他服务器的备份。
Before upgrading, stop the server and keep a copy of `plugins/UltiTools/backups/`, the database and, if it exists,
`plugins/UltiTools/backup-server-id`. To go from 4.0.0 or later back to 3.0.0, restore that copy: on a shared database, changing only
the JAR lets 3.0.0 list and remove the backups of other servers.

7.x 写出的物品数据不能用 6.x 恢复；回退时请使用升级前另存的副本。

## 📝 更新日志

### v2.0.0

- Declared API level `630` for the config-bound scheduler in this historical release.
  此历史版本为配置绑定调度声明 `api-version: 630`。
- Automatic backups use `auto_backup.interval_seconds` (default 1800 seconds), with interval changes applied by `/ul reload`. The old `auto_backup.interval` key is deprecated and is not converted.
  自动备份改用 `auto_backup.interval_seconds`（默认 1800 秒），修改间隔后执行 `/ul reload` 即生效；旧的 `auto_backup.interval` 键已弃用，不会自动转换。
- Backup-creating commands capture player state on the main thread and write asynchronously; module reload now applies configuration changes.
  创建备份的命令在主线程采集玩家状态、异步写入；模块重载现在会应用配置改动。
- Restore refuses unreadable item data before changing player state, preserves armor/off-hand when armor was not backed up, and leaves experience unchanged when it was not captured. See [CHANGELOG.md](CHANGELOG.md) for the full 2.0.0 history.
  恢复时会先拒绝无法读取的物品数据，再改动玩家状态；未备份盔甲时保留现有盔甲与副手，未采集经验时不改动经验。完整的 2.0.0 变更见 [CHANGELOG.md](CHANGELOG.md)。

### v1.0.0

- 🎉 初始版本发布
- ✨ 完整的背包备份功能
- ✨ 自动备份（定时/死亡/退出）
- ✨ GUI 管理界面
- ✨ SHA-256 数据校验
- ✨ 备份预览功能
- ✨ 管理员命令

## ❓ FAQ

**Q: 备份文件存储在哪里？**
> 备份文件存储在 `plugins/UltiTools/backups/` 目录，元数据存储在数据库中。

**Q: 如何手动备份数据？**
> - 备份 `backups/` 目录下的所有 YAML 文件
> - 同时备份数据库中的 `backup_metadata` 表和 `plugins/UltiTools/backup-server-id` 文件。
> - 迁移或还原同一台服务器时，请在首次启动前一起还原这三项。缺少 ID 文件时，插件会生成新 ID，原 ID 名下的备份将不再显示。
> - 独立服务器应各自生成 ID，切勿复制另一台服务器的 ID 文件。共享 MySQL 只共享元数据，备份文件仍保存在本地。

**Q: 为什么恢复时提示校验失败？**
> 备份文件被手动修改或损坏。如果确认内容无误，可以使用 `force` 参数强制恢复。

**Q: 为什么恢复时提示备份文件不存在或无法读取？**
> `backups/` 目录下对应的文件被删除、移动或无法读取，强制恢复也无法使用。放回原文件或修复读取权限后再试。

**Q: 如何增加每个玩家的备份上限？**
> 修改配置文件中的 `max_backups_per_player` 值。

**Q: 自动备份会影响服务器性能吗？**
> 定时、死亡、退出、命令和背包界面创建备份时，服务器主线程读取并序列化玩家状态。在线玩家较多时，采集快照仍会占用主线程时间。文件写入、数据库写入和旧备份清理由一个后台线程按提交顺序执行。界面在写入成功后刷新，正常停服会等待排队的写入完成。

## 🤝 贡献

欢迎提交 Issue 和 Pull Request！

- GitHub: [UltiKits/UltiTools-Reborn](https://github.com/UltiKits/UltiTools-Reborn)
- 问题反馈: [Issues](https://github.com/UltiKits/UltiTools-Reborn/issues)

## 📄 许可证

本项目采用 [MIT License](LICENSE) 开源协议。

---

## Made with Love by UltiKits Team
