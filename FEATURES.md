# UltiBackup — Feature Inventory

This document catalogues every operator- or player-visible function, command, content item and
configuration key in this repository, as read directly from source. It is an internal reference
for UAT execution and issue reconciliation — the public description of these features lives on
<https://doc.ultikits.com/>. Update this file in the same pull request as any feature change.

## Conventions

- **ID grammar:** `<repo-slug>.<area>.<action>`, dot-separated, every segment lowercase ASCII
  drawn from `[a-z0-9-]`. `<repo-slug>` is the repository name lowercased with no separators —
  `ultibackup` here, `ultichat`, `ultitools`, `ultiessentials`, and `ultitools-example` for
  `UltiTools-External-Example`. `<area>` is the feature section's slug. `<action>` is the verb.
  A `config` row is the one shape that exceeds three segments and is exempt from the
  lowercase-ASCII rule for its key-path suffix:
  `<repo-slug>.config.<file-stem>.<yml key path>`, the key path keeping its own dots and its own
  casing verbatim from the yml file — a config ID is a citation of the key, not a re-derived slug,
  so lowercasing it would make it un-greppable against its own source line. An ID changes only
  when the feature's identity changes, never on rewording. IDs are unique within a repository.
- **Kind**, exactly these eight values: `command`, `config`, `event`, `gui`, `scheduled`,
  `placeholder`, `persistence`, `gate`. Each maps one-to-one onto a reconciliation-table line.
  This module has no `placeholder` rows (it neither consumes nor registers a PlaceholderAPI
  expansion) and no `gate` rows (its `@ConditionalOnConfig` count is 0 — every bean registers
  unconditionally) — both Kinds stay in the vocabulary for cross-repository consistency even
  though neither appears below.
- **Tier**, exactly three: `player`, `admin`, `internal`. Judged from what the feature is for,
  not from whether it carries a permission string — this module's single `@CmdExecutor`
  (`BackupCommand`) declares one class-level permission (`ultibackup.use`) shared by all nine
  `@CmdMapping` sites, so judging by the string alone would make every row identical; tier
  instead follows whether the row acts on the sender's own backups (`player`) or on another
  player's, or across every online player (`admin`).
- **Manual**, exactly three: `detailed`, `brief`, `none`.
- **Target**, exactly four: `player`, `console`, `both`, or `n/a` — the first three read straight
  off `@CmdTarget` for a `command` row; it is a property, not a tier. `n/a` is for every other
  Kind (`config`, `event`, `gate`, `gui`, `persistence`, `scheduled`, `placeholder`). This
  module's single `@CmdExecutor` class carries `@CmdTarget(CmdTargetType.PLAYER)`, so all nine
  command rows below read `player` — there is no console-usable command in this module at all.
- **Permission:** the literal node string, `none`, or `n/a`, each optionally suffixed with the
  literal text `(requireOp=true)` when the row's class-level `@CmdExecutor` carries that flag.
  `BackupCommand` does not set `requireOp`, so no row below carries the suffix. Four of the nine
  command rows (`create`, `saveall`, `admin`, `admin create`) additionally run a hand-coded
  `Player#hasPermission(...)` check inside the method body for a SECOND, finer-grained node
  (`ultibackup.create`, `ultibackup.admin` — twice, `ultibackup.auto` is checked in
  `BackupService`/`BackupListener`, not in a command body) — this is not the framework's
  declared `@CmdMapping(permission=)` mechanism (grep confirms zero uses of it in this class), so
  the Permission column below states only the one node `PermissionValidator` actually enforces
  for every row (`ultibackup.use`), and each affected row's Feature text names its own additional
  in-body check by name so a reader does not have to open the source to find it. The two restore rows
  are checked by `BackupService#checkRestore` (`ultibackup.restore` or `ultibackup.admin`), not in the command body.
- **Source:** `ClassName#member` — the class and member that actually reads or applies the
  feature — for every Kind, `config` included: all 8 `config` rows below cite the reading
  member, not `BackupConfig`'s own field declaration (which merely binds the key and does not by
  itself say what the running plugin does with the value). This module's five `config`-adjacent
  behaviours (auto-backup toggle/interval, per-death/per-quit toggles, armor/enderchest/exp
  inclusion, and the per-player cap) are read only through `BackupConfig`'s Lombok-generated
  getters, called from `BackupService`/`BackupListener` — there is no second reading site to
  choose between.
- **Row order:** by section, then by ID ascending within the section.
- **No manual prose:** no troubleshooting column, no explanatory paragraphs, no draft page text.
  A hazard noticed while reading becomes a negative checklist row, not a note here. Where a
  feature's actual runtime behaviour genuinely diverges from what its own code comment or the
  public doc page describes it as doing (a dead lang key, a lifecycle override that skips its
  parent), that fact is itself part of "what the feature does" and is stated here as a plain,
  sourced observation, with the filed issue number, never as advice on how to fix it.

### Reconciliation command family

The canonical form for counting an annotation site across this repository's real sources:

```bash
find <repo-root> -path '*/src/main/java/*' -name '*.java' -not -path '*/target/*' \
  -not -path '*/.worktrees/*' -print0 | xargs -0 grep -nE '^[[:space:]]*@AnnotationName\b' | wc -l
```

This form defeats three measured traps, each of which produces a wrong-but-plausible number
rather than an error:

1. **Multi-root repositories** — UltiBot's sources live under `ultibot-api/`, `ultibot-core/`
   and `ultibot-v1_21_R1/`, so a naive `<repo>/src/main/java` glob returns 0 for it, silently.
   This module is a single-root Maven project (`src/main/java` only), so this trap does not
   apply to it, but the robust `find` form is used regardless — the same command must work
   unmodified across all 18 repositories.
2. **Git worktrees and build output** — UltiEconomy carries
   `.worktrees/economy-v2/src/main/java`, reporting double the real `@CmdMapping` count without
   the `-not -path` exclusions above. This module carries no worktree directory.
3. **Javadoc and string literals** — requiring the annotation to start its own line (the
   `^[[:space:]]*@` anchor) is what defeats a comment mention such as this module's own
   `// Not @RunAsync: …` lines in `BackupCommand` — an unanchored grep for `@RunAsync` would count
   those three comment lines, while the real annotation count is 0 (the three annotations were
   removed by `UltiKits/UltiBackup#13`).

**GUI page classes are not found by grepping for an annotation at all** — none of this
repository's three GUI page classes carries a page-marking annotation; they are identified
structurally (using the framework's `UiService` to show a `UiPage` or `Layout`) under the module's own `gui`
package. The counting command for this Kind, applied here as `## GUI` section's own
reconciliation note:

```bash
find <repo-root>/src/main/java -path '*/gui/*' -name '*.java' ! -name 'SnowPanel.java' -not -path '*/target/*' | wc -l
```

**Positive control:** the line-start form returns `@CmdExecutor` = 1, `@CmdMapping` = 8,
`@EventListener` = 1 (class), `@EventHandler` = 2 (handler methods), `@Scheduled` = 1,
`@ConditionalOnConfig` = 0, `@ConfigEntity` = 1, `@ConfigEntry` = 9, `@Table` = 1 — confirmed by
reading `BackupCommand.java` directly (bare root, `list`, `create`, `restore <number>`,
`restore <number> force`, `saveall`, `admin <player>`, `admin create <player>`) and
`BackupConfig.java` (9 `@ConfigEntry` sites). The `find`-based GUI-class count
above skips the SnowPanel drawing helper and returns 3, matching the module's independently-derived list of GUI classes excluded
from the coverage gate (`BackupGUI`, `BackupPreviewGUI`, `ForceRestoreConfirmPage`),
confirmed by reading all three files directly. The ninth command row is the generated `help`
node, which calls `BackupCommand#handleHelp` without its own `@CmdMapping`.

**Reconciliation note — event Kind (2 handler methods, 3 rows):** `BackupListener` handles only
death and quit. The framework dispatches dialog actions and drives `ultibackup.lifecycle.reload`
through `/ul reload`; neither requires an inventory listener or reload event handler in this module.

## Backup and Restore Commands

**Normal restores.** The command and the backup menu verify the SHA-256 checksum and restore
from the same in-memory copy. If the checksum fails, the command stops and warns the player
that they can run `/backup restore <number> force`. The menu opens a confirmation dialog
directly. If the file is missing or cannot be read, both only report
`Backup file is missing or cannot be read!` and offer no forced restore (`UltiKits/UltiBackup#78`).

**Who may restore, and where.** Both restore commands, Restore on the details page and the Confirm button of the
confirmation dialog go through `BackupService#checkRestore`, and Confirm checks again at the click. Restoring one's
own backup needs `ultibackup.restore` or `ultibackup.admin`; restoring another player's needs `ultibackup.admin`.
Both are in addition to `ultibackup.use`, which every `/backup` command needs.
Without it the player is told `You need the <permission> permission to restore this backup.`
The backup's recorded world is compared with the world the restored player is in. If they differ, or the backup
records no world, a holder of `ultibackup.admin` gets the confirmation dialog, which names both worlds, and anyone
else is told which world the backup is from. Any refusal leaves the inventory, armor, off-hand, ender chest and
experience as they are.

In the restore row below, “every part” means only the parts selected for restore,
based on what the backup captured and the current settings.

`BackupCommand` — class-level `@CmdExecutor(alias = {"backup", "invbackup", "bk"}, permission =
"ultibackup.use", description = "backup.command.description")`, `@CmdTarget(PLAYER)`. Its eight
annotated mappings and the generated help command are listed below.

**Forced restores.** The force command skips the requirement for a matching checksum.
At confirmation, the server checks the content it reads for the restore. A checksum mismatch does not block
the restore. On success, chat and the audit warning report whether the checksum passed or failed.
The warning identifies the sender, backup ID and target.

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultibackup.backup.admin-create | Create a manual backup for another (online) player; additionally requires the sender hold `ultibackup.admin` (a hand-coded body check, not a declared `@CmdMapping` permission — see Conventions); reads the target's inventory on the main thread and writes asynchronously, as `.create` does (fixed, `UltiKits/UltiBackup#13`) | command | `/backup admin create <player>` | ultibackup.use | player | admin | brief | BackupCommand#adminCreateBackup |
| ultibackup.backup.admin-view | Open the backup browser GUI for another player's (online or offline) backups; additionally requires the sender hold `ultibackup.admin` (hand-coded body check). An online or cached name opens at once; any other name is looked up off the server thread and the browser opens when the lookup finishes. A player who never joined is reported as `Player not found: <player>` (`UltiKits/UltiBackup#77`) | command | `/backup admin <player>` | ultibackup.use | player | admin | brief | BackupCommand#adminBackups |
| ultibackup.backup.create | Create a manual backup of the sender's own inventory/armor/ender chest/experience (per `BackupConfig`'s three include toggles); additionally requires the sender hold `ultibackup.create` (hand-coded body check); reads the player's inventory, armor, off-hand, ender chest and experience on the main thread when the command runs, then writes the file and the database row asynchronously and replies when that is done (fixed, `UltiKits/UltiBackup#13`: the whole command used to run `@RunAsync`, reading the live inventory off the main thread) | command | `/backup create` | ultibackup.use | player | player | brief | BackupCommand#createBackup |
| ultibackup.backup.help | Print the `/backup` command usage summary. The two restore lines are shown only to a sender holding `ultibackup.restore` or `ultibackup.admin`, and three admin-only lines only to a sender holding `ultibackup.admin` | command | `/backup help` | ultibackup.use | player | player | none | BackupCommand#handleHelp |
| ultibackup.backup.list | Open the sender's own backup browser, as the bare command does (`ultibackup.gui.backup-browser`). Entries are newest first, and each entry's hint starts with the number `/backup restore <number>` takes. The console cannot run it | command | `/backup list` | ultibackup.use | player | player | brief | BackupCommand#listBackups |
| ultibackup.backup.open | Open the paginated backup browser GUI (`ultibackup.gui.backup-browser`) for the sender's own backups; this is the module's default (bare-argument) command | command | `/backup` (bare, no arguments) | ultibackup.use | player | player | brief | BackupCommand#openBackups |
| ultibackup.backup.restore | Restore one of the sender's own backups by its list position, after SHA-256 checksum verification; additionally requires `ultibackup.restore` or `ultibackup.admin`. A backup from another world, or one that records none, opens the confirmation dialog for a holder of `ultibackup.admin` and is refused for anyone else; on a checksum mismatch, reports failure and does NOT restore — the sender must separately run the `.restore-force` command below to override. Every part is read back before the inventory is touched; a part that cannot be read back refuses the restore with nothing changed (`UltiKits/UltiBackup#21`) | command | `/backup restore <number>` | ultibackup.use | player | player | brief | BackupCommand#restoreBackup |
| ultibackup.backup.restore-force | Requires `ultibackup.restore` or `ultibackup.admin`, and the backup's own world unless the sender holds `ultibackup.admin`; a refusal opens no dialogue. Check the selected backup's checksum in the background to decide whether to warn in the confirmation dialogue (`ultibackup.gui.force-restore-confirm`). Either result requires confirmation before a forced restore. If the file is missing or cannot be read, no dialogue opens and the sender is told so (`UltiKits/UltiBackup#78`) | command | `/backup restore <number> force` | ultibackup.use | player | player | brief | BackupCommand#forceRestoreBackup |
| ultibackup.backup.saveall | Create a manual backup for every currently online player who holds `ultibackup.auto`; additionally requires the sender hold `ultibackup.admin` (hand-coded body check); reads every player's inventory on the main thread when the command runs, writes the backups asynchronously, and then reports the count (fixed, `UltiKits/UltiBackup#13`, as `.create` above) | command | `/backup saveall` | ultibackup.use | player | admin | brief | BackupCommand#saveAllPlayers |

## GUI

Three GUI page classes, none carrying a page-marking annotation — identified structurally (see
Conventions' own reconciliation note for this Kind). The GUI coverage exclusion also includes SnowPanel, a drawing helper with no entry point of its own.

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultibackup.gui.backup-browser | A two-column dialog lists eight backups per page, newest first, with plain choices when the panel pack is unavailable. The panel shows the full date and time, with age beside the date or in a tooltip. An empty list displays an hourglass and a create action. Select a timestamp for reason, world (or `not recorded`), coordinates and level. Restore and delete pages show the owner, timestamp and consequences with Cancel first. Back keeps the page. Preview opens a read-only dialog. Restore appears only with restore access and requires confirmation. The outcome follows on a result page with Back; Escape closes it. Delete checks `ultibackup.delete` or `ultibackup.admin` before and after confirmation. Deletion queues behind previous writes and removes the row before its file. An absent row reports `Backup not found!`. Create New Backup shares the permission and 30 second cooldown of `/backup create` for self and requires admin for another player. The server captures the snapshot and writes asynchronously. The open list refreshes with the result, including on first creation. | gui | opened by `ultibackup.backup.open` or `ultibackup.backup.admin-view` | n/a | n/a | player | brief | BackupGUI#open |
| ultibackup.gui.backup-preview | Read-only panel or plain dialog with inventory, armor plus off-hand and ender chest tabs. The panel shows 36 inventory slots with the hotbar at the bottom. Potions and tipped arrows are drawn in their effect or custom color. Hover over an icon for item details. The plain list shows up to nine stacks per page. Tooltips preserve client translations and custom colors. Shulker boxes and bundles show up to ten stacks and the remaining count. Hints report omitted lines after twenty lore lines or forty tooltip lines. Empty, unreadable and uncaptured sections have distinct messages. Each navigation rechecks access and the backup record before showing the snapshot loaded on open. Closing ends the preview | gui | Select Preview on the details page in `ultibackup.gui.backup-browser` | n/a | n/a | player | brief | BackupPreviewGUI#open |
| ultibackup.gui.force-restore-confirm | A confirmation page follows Restore or opens from a command. It shows the backup time, player and replacement scope (inventory plus saved and enabled armor/off-hand, ender chest and experience). Only the explicit restore action proceeds. Cancel comes first in the panel and the plain dialog. Cancel sends a cancellation message. Interruption, disconnect and timeout after ten minutes leave the player unchanged. Only a failed checksum check adds a corruption warning. Cross-world restores show both worlds. The panel offers `Restore across worlds` for an intact backup and `Force restore` with a checksum warning for a damaged one. The plain dialog retains `Restore across worlds` for both. If, when Confirm is clicked, the viewer may no longer restore, or the target has changed world, left or rejoined, nothing is restored and the viewer is told why. Forced confirmation allows a checksum mismatch and still validates the data to be applied. Invalid or incomplete file structure is refused as a load failure. If a part that is not empty cannot be decoded (including out-of-range slots) or the experience values to apply are invalid, the restore fails without changing any part of the player state (`UltiKits/UltiBackup#21`). Cancel does not restore anything | gui | `/backup restore <number> force`, or select Restore in the browser. For a holder of `ultibackup.admin`, also `/backup restore <number>` for a backup from another world. In the same world, plain `/backup restore <number>` only reports that a checksum failed | n/a | n/a | player | detailed | ForceRestoreConfirmPage#open, BackupService#checkRestore, BackupContent#restoreToPlayer |

The preview has no transferable slots, restore action or delete action.

## Auto-Backup Triggers

`BackupListener` is the module's `@EventListener`; both of its `@EventHandler` methods are listed here.

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultibackup.event.auto-backup-on-death | Capture a dying player’s inventory on the server thread before drops and write the `DEATH` backup asynchronously, provided the player holds `ultibackup.auto` and `auto_backup.on_death` is enabled | event | die while holding `ultibackup.auto` and `auto_backup.on_death: true` | n/a | n/a | internal | brief | BackupListener#onPlayerDeath |
| ultibackup.event.auto-backup-on-quit | Capture the disconnecting player on the server thread and write the `QUIT` backup asynchronously, provided the player holds `ultibackup.auto` and `auto_backup.on_quit` is enabled. Nothing is written or pruned when the items and experience match the player's newest backup on this server; world and position are not compared | event | quit the server while holding `ultibackup.auto` and `auto_backup.on_quit: true` | n/a | n/a | internal | brief | BackupListener#onPlayerQuit |

## Lifecycle Hooks

As of UltiTools 6.3.0 the framework's `reloadSelf()` and `unregisterSelf()` are `final` template
methods. The log-only overrides were removed in `UltiKits/UltiBackup#14`. Reload still has no
module hook. Creation and browser deletion share one FIFO writer. On shutdown,
`UltiBackup#onUnregister` calls `BackupService#finishWrites` before the framework withdraws
translations, so pending write logs retain player names and paths. The service also closes the
writer at container destruction if it has not already drained.
`ConfigManager#reloadConfigs` re-initialises, in place,
the same `BackupConfig` instance the container injected into `BackupService`, and `BackupService`
reads its getters at call time, so `/ul reload UltiBackup` (or bare `/ul reload`, which reloads every
module) changes what the next backup does. The row is `event`-Kind because the reload is a framework
command, not one this repository maps. `ultibackup.lifecycle.reload` supersedes
`ultibackup.event.module-reload` (retired with `UltiKits/UltiBackup#14`; its earlier checklist verdict recorded
the defect, not this behaviour).

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultibackup.lifecycle.reload | `/ul reload UltiBackup` re-reads `config/backup.yml` into the running module, so an edited `max_backups_per_player` governs the pruning that follows the next backup without a restart; the framework logs its own `Module 'UltiBackup' reloaded.` line and this module adds no reload work or line of its own. Before `UltiKits/UltiBackup#14` the module's reload override replaced the framework's reload and only logged `UltiBackup configuration reloaded!`, so an edit took effect only after a restart | event | `/ul reload UltiBackup`, or bare `/ul reload` (framework calls `reloadSelf()`, which reloads configuration, refreshes language, runs the `@ConditionalOnConfig` drift check and logs its own per-module line; this module declares no `/backup reload` subcommand) | n/a | n/a | admin | brief | BackupService#cleanupOldBackups |

## Scheduled Tasks

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultibackup.task.auto-backup-all | Capture on the server thread and write a backup asynchronously (reason `AUTO`) for every online player who holds `ultibackup.auto`, every `auto_backup.interval_seconds` seconds (default 1800, the old 30 minutes), provided `auto_backup.enabled` is true and the prior scheduled round has finished. A player whose items and experience match their newest backup on this server is skipped and not counted, and nothing is pruned. An overlapping round skips capture and logs one warning with the unfinished scheduled write count. Death, quit, manual and admin backups still queue in FIFO order; the first automatic backup comes one interval after the module loads, not at load. `/ul reload` applies a changed interval keeping the task's place in its cycle (never earlier, never postponed); an out-of-range value at reload is refused by the framework, which keeps the running interval and reports the reload as partial. The old minutes key `auto_backup.interval` no longer drives it (UltiTools 6.3.0 release preparation; before, a one-minute tick counted toward that key, `UltiKits/UltiBackup#24`) | scheduled | the framework's config-bound `@Scheduled` on `BackupService#autoBackupIfEnabled` (period and first delay both `auto_backup.interval_seconds`, sync), while the server is up | n/a | n/a | internal | brief | BackupService#autoBackupIfEnabled, BackupService#autoBackupAll |

## Data Persistence

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultibackup.storage.backup-survives-restart | A created backup has two parts that both survive a server restart: its metadata (server ID, player, time, reason, checksum, location) via `DataOperator`/`@Table` in whichever ORM backend the framework has configured, and its actual inventory content as a SHA-256-headed YAML file under `plugins/UltiTools/backups/`. The normal restore command and the backup menu check the checksum before restoring. If the checksum does not match, the command stops and warns the player that they can use a forced restore. To do that, run `/backup restore <number> force`. When restoring from the menu, a mismatch opens a confirmation dialog. The force command also opens that dialog. Confirmation checks the checksum for reporting and allows a mismatch. | persistence | create a backup via any `ultibackup.backup.*` command, then restart the server and read it back via `/backup list` or `/backup restore` | n/a | n/a | admin | detailed | BackupMetadata#BackupMetadata, BackupContent#saveToFile, BackupContent#verifyChecksum |

Sharing MySQL shares only metadata. Each server lists, restores (including forced restores), deletes and prunes its own backups. Keep `plugins/UltiTools/backup-server-id` with the backups across restarts and moves. Give independent installations distinct IDs by letting each generate its own file. Upgrade all servers together so an older instance cannot prune other servers’ rows.

Retention ignores untagged rows. Listing or looking up a legacy backup claims it only when the local file matches its stored checksum. Missing or mismatched content leaves the row hidden and unclaimed. After adoption the usual local retention limit applies.

## Configuration

Every `@ConfigEntry`-annotated field on this module's one `@ConfigEntity` class (9 keys total,
matching the reconciliation table's own `@ConfigEntry` count of 9 exactly). This module ships NO
`config/backup.yml` resource under `src/main/resources` — unlike the framework's own migrated
keys or UltiChat's five shipped config files, `BackupConfig`'s file is generated entirely from
these `@ConfigEntry` field defaults the first time the module boots, with no packaged seed
resource to diff against.

**The six `backup.reason.*` language keys are not configuration.** They label a backup's stored
reason in `/backup list`, the backup details and the backup preview's info panel, in the
configured language (`BackupMetadata#getReasonKey`). The five known English defaults match the panel
labels (On death, On exit, Manual, Admin and Auto). The `/backup saveall` reply and scheduled backup
log use `1 player` for one successful backup and `players` for larger counts. These keys are called out here
because every config row above documents inclusion toggles that feed backup CONTENT, and this is the
one place a reader might expect the reason label to be config-adjacent and find it is not. Before
`UltiKits/UltiBackup#15` the display method returned the raw constant, so these keys were never used.

| ID | Feature | Kind | How to reach | Permission | Target | Tier | Manual | Source |
|---|---|---|---|---|---|---|---|---|
| ultibackup.config.backup.auto_backup.enabled | Enable the automatic backup (every `auto_backup.interval_seconds` seconds) for online players holding `ultibackup.auto`; read at each scheduled run, so a change applies at the next run, and while it is off each scheduled run does nothing | config | `config/backup.yml: auto_backup.enabled (default: true)` | n/a | n/a | admin | brief | BackupService#autoBackupIfEnabled, BackupService#autoBackupAll |
| ultibackup.config.backup.auto_backup.interval_seconds | Seconds between automatic backups, and before the first one after the module loads (default 1800, the 30 minutes the old minutes key defaulted to). Range 1 to 107374182, enforced by the framework's binding, not by `@Range`: an invalid value (`0` does not mean off) refuses the module at load; at `/ul reload` it is ignored with a WARNING naming the key, the running interval is kept and the reload is reported as partial; a panel edit outside the range is refused. A valid change applies at `/ul reload`, keeping the task's place in its cycle. A file written before this key existed lacks it: the framework inserts it with its default at load, and the module itself never writes the file | config | `config/backup.yml: auto_backup.interval_seconds (default: 1800)` | n/a | n/a | admin | brief | BackupService#autoBackupIfEnabled |
| ultibackup.config.backup.auto_backup.interval | Deprecated, no longer used: the old automatic-backup interval in minutes (range 1-1440, enforced by `@Range`). Nothing schedules from it — the framework's binding reads seconds, so binding this key would have turned an existing `interval: 30` into a backup every 30 seconds. It stays declared with its default, is never rewritten and is never converted into `auto_backup.interval_seconds`; when it holds a value other than 30, the module logs one WARNING at load and one after each successful `/ul reload`, in the server's language, naming `auto_backup.interval_seconds` (`backup.log.legacy_interval_ignored`). Its `@Range` still applies: a value outside 1-1440 refuses the module at load and fails its reload, although the key drives nothing (a known limitation, documented in the README). History: read by nothing before `UltiKits/UltiBackup#24`, then counted by a one-minute tick until UltiTools 6.3.0 release preparation | config | `config/backup.yml: auto_backup.interval (default: 30)` | n/a | n/a | admin | brief | BackupService#init |
| ultibackup.config.backup.auto_backup.on_death | Enable auto-backup on player death (reason `DEATH`) | config | `config/backup.yml: auto_backup.on_death (default: true)` | n/a | n/a | admin | brief | BackupListener#onPlayerDeath |
| ultibackup.config.backup.auto_backup.on_quit | Enable auto-backup on player quit (reason `QUIT`) | config | `config/backup.yml: auto_backup.on_quit (default: true)` | n/a | n/a | admin | brief | BackupListener#onPlayerQuit |
| ultibackup.config.backup.backup_armor | Include the player's worn armor and off-hand item in a created backup's content, and restore them. A restore replaces the armor and off-hand only when this is `true` and the backup holds an armor part (it was taken with `true`); otherwise it replaces only the 36 storage slots and leaves the armor and off-hand the player is wearing as they are (`UltiKits/UltiBackup#25`; before, the restore cleared them and put nothing back) | config | `config/backup.yml: backup_armor (default: true)` | n/a | n/a | admin | brief | BackupContent#fromPlayer, BackupContent#restoreToPlayer |
| ultibackup.config.backup.backup_enderchest | Capture the player's ender chest and restore it through the command or menu when enabled. A captured empty chest clears later items. A missing ender chest key leaves current items alone, including for older backups | config | `config/backup.yml: backup_enderchest (default: true)` | n/a | n/a | admin | brief | BackupContent#fromPlayer, BackupContent#restoreToPlayer |
| ultibackup.config.backup.backup_exp | Include the player's experience level and progress in a created backup's content, and restore them from a backup that holds them. A backup taken while this is `false` holds no experience (its file carries no `expLevel`/`expProgress`), so restoring it never changes the player's experience, whatever this key says at restore time, and its preview shows the level as not backed up (fixed, `UltiKits/UltiBackup#27`: such a backup used to reset the player to level 0 when restored with the key on). A file from an earlier version always holds experience and restores it as before | config | `config/backup.yml: backup_exp (default: true)` | n/a | n/a | admin | brief | BackupContent#fromPlayer, BackupContent#restoreToPlayer |
| ultibackup.config.backup.max_backups_per_player | Maximum number of owned backups retained per player on each server (range 1-1000, enforced by `@Range`); the oldest backups beyond this count are deleted (metadata AND content file, via `BackupService#deleteBackup`: the row first, then the file) immediately after each new backup is created; a skipped unchanged automatic backup removes nothing | config | `config/backup.yml: max_backups_per_player (default: 10)` | n/a | n/a | admin | brief | BackupService#cleanupOldBackups |

### Reconciliation note (@ConditionalOnConfig)

The line-start form of the canonical command reports exactly 0 `@ConditionalOnConfig` sites in
this repository — every bean this module registers (`BackupCommand`, `BackupService`,
`BackupListener`) is unconditional at component-scan time. This is the 0-against-0 line the
reconciliation table states rather than omits.
