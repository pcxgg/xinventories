<p align="center">
  <img src="images/BANNER.png" alt="xInventories" width="800">
</p>

<p align="center">
  <a href="https://github.com/pcxgg/xinventories/actions/workflows/build.yml"><img src="https://github.com/pcxgg/xinventories/actions/workflows/build.yml/badge.svg" alt="Build"></a>
  <a href="https://github.com/pcxgg/xinventories/releases/latest"><img src="https://img.shields.io/github/v/release/pcxgg/xinventories?color=blue&label=latest" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Spigot%20%7C%20Paper%20%7C%20Folia-1.20.5%2B-blue" alt="Spigot, Paper and Folia 1.20.5+">
  <img src="https://img.shields.io/badge/Java-21%2B-orange" alt="Java 21+">
</p>

xInventories keeps a separate inventory for each world, or each group of worlds, on your server. Walk
from survival into creative and your survival items are put away and waiting when you come back:
inventory, ender chest, experience, health, hunger and potion effects.

It is built for servers with more than one kind of world: survival next to creative, a minigame lobby,
a skyblock network. You decide which worlds share an inventory and which stand alone, and xInventories
handles every switch without losing or duplicating anything.

## Features

- **World groups.** Group worlds by name or pattern so they share an inventory; everything else stays
  separate. Groups can also follow permissions, schedules or placeholders.
- **Per-gamemode inventories.** Keep survival and creative apart inside the same group, if you want.
- **Everything that belongs to the player.** Items, ender chest, experience, health and effects, and
  optionally last location, respawn point, statistics, advancements and more.
- **Safe switches.** Players cannot drop or move items while a switch is in progress, and a record that
  cannot be read is set aside instead of being replaced with an empty inventory.
- **Region groups.** Give a WorldGuard region, such as an arena, its own inventory.
- **History and death recovery.** Roll a player back to an earlier inventory or restore what they died
  with; players can be allowed to do the latter themselves.
- **Staff tools.** Menus to view and edit any player's inventory in any group, templates, item
  restrictions, locks, bulk operations and an audit log.
- **Storage that fits your server.** YAML, SQLite, MySQL, MariaDB or PostgreSQL, with one command to
  move between them.
- **Networks.** Carries inventories safely between servers that share a database, with an optional
  Velocity companion.
- **Importers.** Move over from Multiverse-Inventories, PerWorldInventory, MyWorlds, HuskSync or
  MysqlPlayerDataBridge.
- **Integrations.** PlaceholderAPI, per-group Vault economy, LuckPerms, Discord alerts.
- **Languages and API.** Messages in each player's own language, and a documented API with events for
  other plugins.

Each of these is described in detail further down.

## Downloads

Every jar is attached to each [GitHub release](https://github.com/pcxgg/xinventories/releases).

| Jar | Goes on | Needed when |
|-----|---------|-------------|
| `xInventories-<version>.jar` | Spigot, Paper or Folia server | Always |
| `xInventories-Velocity-<version>.jar` | Velocity proxy | You run a network and want server switches handed off in order |

The SpigotMC page carries the server jar only; the Velocity jar is on GitHub.

## Requirements

| Platform | Versions |
|----------|----------|
| Paper | 1.20.5 to 26.3 |
| Folia | 1.20.5 to 26.3 |
| Spigot | 1.20.5 to 26.3 |
| Velocity (optional companion) | 3.4.0 and later |

- **Java 21** or newer (Java 25 for Minecraft 26.x servers).
- No database is needed on a single server.
- Optional: PlaceholderAPI, Vault, LuckPerms, WorldGuard.
- Every release is tested by hand and by an automated end-to-end suite that boots real Paper, Folia and
  Spigot servers and plays through them with bots.

What differs by platform (also logged at startup):
- **Spigot**: chat messages are plain coloured text (no click or hover actions); importing MyWorlds player files needs Paper, and Multiverse-Inventories items stored in Paper's byte format are skipped.
- **Folia**: everything that touches a player runs on the thread of the region they are in, and teleports are asynchronous. Folia does not fire `PlayerChangedWorldEvent` (nor `PlayerTeleportEvent` for a vanilla `/tp` into another dimension), so xInventories checks each player's world once a tick on their own thread and switches when it changed; the switch starts at most one tick after the move. Lock events (`InventoryLockEvent`) fire on the locked player's region thread as well.

Paper is recommended: Spigot has no click or hover actions in chat and lacks Paper's item format.

## Installation

1. Download `xInventories-<version>.jar` (see [Downloads](#downloads)) and put it in your server's
   `plugins/` folder.
2. Start the server once. On first start xInventories downloads the libraries the server does not
   already provide from Maven Central and checks each against its SHA-256.
3. Edit `plugins/xInventories/groups.yml` to say which worlds share an inventory, and
   `plugins/xInventories/config.yml` for everything else.
4. Run `/xinv reload`.
5. Coming from another inventory plugin? Run `/xinv import detect`.

## Commands

All commands use `/xinventories` (aliases: `/xinv`, `/xi`)

| Command | Description | Permission |
|---------|-------------|------------|
| `/xinv` | Show help menu | `xinventories.command` |
| `/xinv reload` | Reload configuration | `xinventories.command.reload` |
| `/xinv save [player]` | Save player inventory | `xinventories.command.save` |
| `/xinv load <player> [group]` | Load player inventory | `xinventories.command.load` |
| `/xinv gui [compare\|templates\|groups\|bulk\|search\|lookup\|editor\|versions\|deaths]` | Open admin GUI | `xinventories.command.gui` (sections: `xinventories.admin.<section>`) |
| `/xinv group <list\|info\|create\|delete\|setdefault> [name]` | Manage groups | `xinventories.command.group` |
| `/xinv world <assign\|unassign\|list> [world] [group]` | Manage world assignments | `xinventories.command.world` |
| `/xinv pattern <add\|remove\|list> <group> [pattern]` | Manage regex patterns | `xinventories.command.pattern` |
| `/xinv cache <stats\|clear> [player]` | Manage cache | `xinventories.command.cache` |
| `/xinv backup <create\|restore\|list\|delete> [name/id]` | Manage backups | `xinventories.command.backup` |
| `/xinv convert <from> <to>` | Migrate storage (yaml/sqlite/mysql/mariadb/postgresql) | `xinventories.command.convert` |
| `/xinv itemformat [status\|verify\|migrate [bukkit\|paper-bytes]]` | Show, check or convert the item format of stored inventories | `xinventories.command.itemformat` |
| `/xinv debug [info\|player\|storage] [player]` | Debug information | `xinventories.command.debug` |
| `/xinv history <player> [group]` | Inventory version history | `xinventories.command.history` |
| `/xinv restore <player> <version>` | Restore a version | `xinventories.command.restore` |
| `/xinv snapshot <player>` | Create a manual snapshot | `xinventories.command.snapshot` |
| `/xinv deaths <player> [restore\|view] [death-id]` | Death recovery | `xinventories.command.deaths` (restore: `.restore`) |
| `/xinv template <list\|apply\|create> [name]` | Inventory templates | `xinventories.command.template` |
| `/xinv restrict <list\|add\|remove> [group]` | Item restrictions | `xinventories.command.restrict` |
| `/xinv vault [player\|claim]` | View/claim confiscated items | `xinventories.command.vault` (others: `.others`) |
| `/xinv conditions <group>` | View group conditions | `xinventories.command.group` |
| `/xinv whoami` | Show current group and match reason | `xinventories.command` |
| `/xinv mine view <group>` | Look at your own stored inventory in another group (read-only; `self-service.view`) | `xinventories.command.mine` |
| `/xinv mine death` | Get back what you lost at your last death (`self-service.death-restore`) | `xinventories.command.mine.death` |
| `/xinv return [group]` | Teleport back to your last location in a group (default: the group you were in before this one; needs `save-location`) | `xinventories.command.return` |
| `/xinv lock <player> [reason] [duration]` | Lock player inventory | `xinventories.command.lock` |
| `/xinv unlock <player>` | Unlock player inventory | `xinventories.command.lock` |
| `/xinv import <detect\|plugin> [args]` | Import from other plugins | `xinventories.command.import` |
| `/xinv sync <status\|servers\|locks\|lock\|unlock\|invalidate\|stats> [player]` | Network sync status | `xinventories.command.sync` (unlock: `.unlock`) |
| `/xinv bulk <clear\|apply-template\|reset-stats\|export> <group>` | Bulk operations | `xinventories.admin.bulk` |
| `/xinv audit <player\|search\|export\|stats> [args]` | View audit log | `xinventories.admin.audit` (export: `.export`) |
| `/xinv stats [cache\|storage\|performance]` | Plugin statistics | `xinventories.admin.stats` |
| `/xinv merge <player> <source> <target> [strategy]` | Merge inventories | `xinventories.admin.merge` |
| `/xinv export <player> [group] [file]` | Export to JSON | `xinventories.admin.export` |
| `/xinv importjson <player> <file> [group]` | Import from JSON | `xinventories.admin.import` |
| `/xinv expiration <status\|preview\|run\|exclude>` | Data expiration | `xinventories.admin.expiration` |
| `/xinv tempgroup <assign\|remove\|list\|extend> [player] [group] [duration]` | Temporary groups | `xinventories.admin.tempgroup` |
| `/xinv reset [group]` | Reset your inventory to your current group's template (only the group you are in) | `xinventories.reset` |

## Permissions

### Admin Permission
| Permission | Description | Default |
|------------|-------------|---------|
| `xinventories.admin` | Full admin access: `xinventories.command.*` and `xinventories.admin.*` (not bypass) | op |
| `xinventories.command.*` | Every `/xinv` command | op |
| `xinventories.admin.*` | Every admin tool below | op |

### Command Permissions
| Permission | Description | Default |
|------------|-------------|---------|
| `xinventories.command` | Use base command | true |
| `xinventories.command.reload` | Reload configuration | op |
| `xinventories.command.save` | Save inventories | op |
| `xinventories.command.save.others` | Save other players | op |
| `xinventories.command.load` | Load inventories | op |
| `xinventories.command.group` | Manage groups | op |
| `xinventories.command.world` | Manage worlds | op |
| `xinventories.command.pattern` | Manage patterns | op |
| `xinventories.command.cache` | Manage cache | op |
| `xinventories.command.backup` | Manage backups | op |
| `xinventories.command.convert` | Migrate storage | op |
| `xinventories.command.itemformat` | Show, verify and convert the item format | op |
| `xinventories.command.debug` | Debug commands | op |
| `xinventories.command.gui` | Open admin GUI (`xinventories.gui`, the old name, still grants it) | op |
| `xinventories.command.history` | Version history | op |
| `xinventories.command.restore` | Restore versions | op |
| `xinventories.command.snapshot` | Manual snapshots | op |
| `xinventories.command.deaths` | Death records | op |
| `xinventories.command.deaths.restore` | Restore death inventories | op |
| `xinventories.command.template` | Manage templates (`.create`, `.apply`, `.delete`, `.edit`, `.reload`) | op |
| `xinventories.command.restrict` | Manage restrictions | op |
| `xinventories.command.vault` | Confiscation vault | op |
| `xinventories.command.vault.others` | Other players' vaults | op |
| `xinventories.command.balance` | Balances (`.set`, `.transfer`) | op |
| `xinventories.command.lock` | Lock/unlock inventories | op |
| `xinventories.command.import` | Import from plugins | op |
| `xinventories.command.sync` | Network sync | op |
| `xinventories.command.sync.unlock` | Force-release a network lock | op |
| `xinventories.command.return` | `/xinv return` (grant it to players who should use it) | op |
| `xinventories.command.mine` | `/xinv mine view` (also needs `self-service.view.enabled`) | false |
| `xinventories.command.mine.death` | `/xinv mine death` (also needs `self-service.death-restore.enabled`; only deaths while the player had it count) | false |
| `xinventories.reset` | `/xinv reset` | true |

### Admin Tool Permissions
| Permission | Description | Default |
|------------|-------------|---------|
| `xinventories.admin.audit` | Audit log (`.export` to export it) | op |
| `xinventories.admin.bulk` | Bulk operations | op |
| `xinventories.admin.stats` | Statistics | op |
| `xinventories.admin.import` / `.export` | JSON import / export | op |
| `xinventories.admin.merge` | Merge inventories | op |
| `xinventories.admin.expiration` | Data expiration | op |
| `xinventories.admin.tempgroup` | Temporary groups | op |
| `xinventories.admin.templates`, `.groups`, `.search`, `.edit`, `.versions`, `.deaths`, `.compare` | GUI sections | op |
| `xinventories.expiration.exempt` | Stored data never expires | op |

### Bypass Permissions
| Permission | Description | Default |
|------------|-------------|---------|
| `xinventories.bypass` | Bypass all inventory switching | false |
| `xinventories.bypass.<group>` | Bypass switching for specific group | false |
| `xinventories.lock.bypass` | Bypass inventory locks | op |
| `xinventories.gamemode.bypass` | Keep your gamemode when entering a group with `enforce-gamemode` | false |

## Configuration

### config.yml

```yaml
# Storage settings
storage:
  # Storage type: yaml, sqlite, mysql, mariadb or postgresql
  type: yaml

  # Prefix of every SQL table name (sqlite, mysql, mariadb, postgresql)
  table-prefix: "xinventories_"

  # Item format: bukkit (default, every server) or paper-bytes (Paper and Folia)
  item-format: bukkit
  # Convert stored records once at the next start after item-format changed (after a backup)
  migrate-item-format: true

  # SQLite settings (if type is sqlite)
  sqlite:
    file: "data/inventories.db"

  # MySQL settings (type mysql, and mariadb)
  mysql:
    host: "localhost"
    port: 3306
    database: "xinventories"
    username: "root"
    password: ""
    pool:
      maximumPoolSize: 10
      minimumIdle: 2
      connectionTimeout: 30000
      idleTimeout: 600000
      maxLifetime: 1800000

# Cache settings
cache:
  enabled: true
  maxSize: 1000
  expireAfterAccessMinutes: 30
  expireAfterWriteMinutes: 60
  writeBehindSeconds: 30

# Feature toggles
features:
  asyncSaving: true
  asyncLoading: true
  logInventorySwitches: false
  adminNotifications: true

# Performance settings
performance:
  threadPoolSize: 4

# Backup settings
backup:
  directory: "backups"
  maxBackups: 10
  autoBackup: false
  autoBackupIntervalHours: 24

# Anti-dupe checks (on by default; they only report, freezing is off)
anti-dupe:
  enabled: true
  sensitivity: MEDIUM
  min-switch-interval-ms: 500
  freeze-on-detection: false
  notify-admins: true
  log-detections: true
```

Anti-dupe reports a player whose own movement switches groups faster than `min-switch-interval-ms`,
and a group whose stored inventory holds far more items on re-entry than the player left it with.
Switches by commands, the API or plugins and staff changes to stored inventories (editor, bulk
operations, imports, merges) are not reported.

### groups.yml

```yaml
# Default group - catches all worlds not assigned elsewhere
default:
  default: true
  priority: 0
  worlds: []
  patterns: []
  settings:
    saveHealth: true
    saveHunger: true
    saveSaturation: true
    saveExhaustion: true
    saveExperience: true
    savePotionEffects: true
    saveEnderChest: true
    saveGameMode: false
    separateGameModeInventories: true
    clearOnDeath: false
    clearOnJoin: false

# Example: Survival worlds group
survival:
  priority: 10
  worlds:
    - "world"
    - "world_nether"
    - "world_the_end"
  patterns: []
  settings:
    separateGameModeInventories: true
    saveEnderChest: true

# Example: Creative worlds group
creative:
  priority: 10
  worlds:
    - "creative"
    - "plots"
  patterns:
    - "creative_.*"
  settings:
    separateGameModeInventories: false
    saveEnderChest: false

# Example: Minigames using regex pattern
minigames:
  priority: 20
  worlds: []
  patterns:
    - "game_.*"
    - "arena_.*"
  settings:
    saveHealth: false
    saveHunger: false
    saveExperience: false
    savePotionEffects: false
    clearOnJoin: true
```

### Group Settings

| Setting | Description | Default |
|---------|-------------|---------|
| `saveHealth` | Save/restore player health | `true` |
| `saveHunger` | Save/restore food level | `true` |
| `saveSaturation` | Save/restore saturation | `true` |
| `saveExhaustion` | Save/restore exhaustion | `true` |
| `saveExperience` | Save/restore XP and levels | `true` |
| `savePotionEffects` | Save/restore potion effects | `true` |
| `saveEnderChest` | Save/restore ender chest | `true` |
| `saveGameMode` | Restore gamemode on switch | `false` |
| `separateGameModeInventories` | Separate inventories per gamemode | `true` |
| `clearOnDeath` | Clear inventory on death | `false` |
| `clearOnJoin` | Clear inventory when entering group | `false` |

The settings below (1.3.0) are written in `groups.yml` in their kebab-case form (`save-location`,
`enforce-gamemode`, ...). All are off by default.

| Setting (groups.yml) | Description | Default |
|---------|-------------|---------|
| `save-absorption` | Save/restore absorption hearts | `false` |
| `save-held-slot` | Save/restore the selected hotbar slot | `false` |
| `save-freeze-ticks` | Save/restore freeze ticks (powder snow) | `false` |
| `save-attributes` | Save/restore attribute base values and the attribute modifiers plugins or commands added | `false` |
| `save-persistent-data` | Save/restore the player's persistent data container, filtered by `persistent-data-namespaces` | `false` |
| `persistent-data-namespaces.allow` / `.deny` | Namespaces kept per group (empty `allow`: all) and never kept | `[]` / `[]` |
| `save-respawn-point` | Keep a respawn point (bed, anchor, `/spawnpoint`) per group, and respawn inside the group | `false` |
| `save-location` | Remember the player's last location in the group (used by `restore-location` and `/xinv return`) | `false` |
| `restore-location` | `never`, `at-spawn` or `always`: put the player back at that location on entering the group | `never` |
| `enforce-gamemode` | Gamemode set on entering the group (`SURVIVAL`, `CREATIVE`, `ADVENTURE`, `SPECTATOR`) | none |

Fire ticks, remaining air and maximum air were already kept per group (`save-fire-ticks`,
`save-remaining-air`, `save-maximum-air`).

What these do exactly:

- **Where it is stored.** Everything above is stored with the group's inventory record (in its
  `extra` state), so in a group with `separate-gamemode-inventories` each gamemode's record carries
  its own copy. Saves keep what the player cannot supply at that moment (a location in a world they
  have left) and state written by newer versions.
- **Last location.** Stored on saves and quit (where the player stands, when that is in the group)
  and on leaving the group (where they were just before the teleport or portal that took them out).
  A respawn into another group's world does not update it.
- **Restore rule.** A restore never fights the teleport that caused the switch: it happens only on a
  world change into the group, never on join, a gamemode change or a respawn. With `at-spawn` it
  only replaces an arrival at the destination world's spawn point (within 3 blocks across: a plain
  "go to that world" such as a world-spawn teleport); a teleport to coordinates, a portal or a
  player teleport is left alone. `always` replaces every arrival. A location whose world is not
  loaded or no longer in the group is ignored, and an unsafe one (no solid ground, a block or lava
  where the player would stand) is not used; the player is told and stays where they arrived.
- **`/xinv return [group]`** teleports to the last location stored for that group (default: the
  group the player was in before the current one), after the same safety check; the switch into
  the group then happens as for any world change.
- **Respawn point.** The point is stored when it lies in the group and given back on entering the
  group as a forced point (so it holds even if the bed or anchor is gone). Entering a group with no
  stored point clears a point from another group. When the player would respawn outside the group
  (no point in it), they respawn at the spawn of the world they died in, or of the group's first
  loaded world, instead. A plugin listening at `HIGHEST` on `PlayerRespawnEvent` still has the last
  word.
- **Enforced gamemode.** On join and on a switch into the group, the inventory of the enforced
  gamemode's slot is loaded and the player is put in that gamemode as it is applied; the inventory
  they leave with was saved (and, with versioning on, versioned) before. Later gamemode changes
  inside the group are not blocked. Players with `xinventories.gamemode.bypass` keep their own.
- **Attributes.** Base values of every attribute, and modifiers whose key is outside Minecraft's
  namespace and not from a worn or held item. Modifiers carry keys only from Minecraft 1.21, so on
  1.20.5/1.20.6 only base values are kept. A group entered for the first time keeps the current base
  values (there is no reliable fresh value per attribute) and drops the plugin modifiers.
- **Persistent data.** Byte, short, int, long, float, double, string, byte/int/long array and
  nested container values; list and container-array values are left on the player. Keys outside the
  allowed namespaces are never touched. A group entered for the first time starts without the kept
  keys.
- **Testing.** These settings are unit-tested against MockBukkit (over YAML and SQLite storage); they
  have not been run on a real Paper, Spigot or Folia server yet. On Folia, where teleport events do
  not fire for a vanilla `/tp` into another dimension, the last location left behind is the one seen
  on the tick before the world change.

### messages.yml

Customize all plugin messages using MiniMessage format for colors and formatting. messages.yml is
English; translations live next to it (see [Languages](#languages)).

```yaml
prefix: "<gray>[<aqua>xInventories</aqua>]</gray> "

messages:
  no-permission: "<red>You don't have permission to do that."
  player-not-found: "<red>Player <yellow>{player}</yellow> not found."
  reload-success: "<green>Configuration reloaded successfully."
  # ... more messages
```

## Storage Backends

### YAML (Default)
- Stores data in `plugins/xInventories/data/players/`
- One file per player UUID
- Human-readable, easy to edit manually
- Best for small to medium servers

### SQLite
- Single database file
- No external dependencies
- Better performance than YAML for larger datasets
- Good for medium servers

### MySQL, MariaDB and PostgreSQL
- External database server, through a HikariCP connection pool
- Best performance at scale
- Required for multi-server setups (BungeeCord/Velocity networks)
- `type: mysql` uses the MySQL driver the server ships. `type: mariadb` uses the `mysql` settings
  with MariaDB's own driver; `type: postgresql` has a `postgresql` section of its own. The MariaDB
  (3.5.11) and PostgreSQL (42.7.14) drivers are downloaded from Maven Central into
  `plugins/xInventories/libraries/` the first time they are needed and checked against a SHA-256
  checksum before use, so the server needs internet access once.
- `use-ssl` encrypts the connection without checking the certificate (MySQL `sslMode=REQUIRED`,
  MariaDB `sslMode=trust`, PostgreSQL `sslmode=require`); `properties` add or override JDBC
  parameters, e.g. to verify the certificate.

### Table prefix
`storage.table-prefix` (default `xinventories_`, the names of every earlier release) is put in
front of every table name, so several servers can keep separate data in one database. Letters,
digits and `_` only; it is lower-cased. Changing it on an existing database starts with new, empty
tables; the old ones are not renamed.

### Item format
`storage.item-format` sets how items are written:

- `bukkit` (default) - Bukkit's serialization, as every release before 1.3.0. Works everywhere.
- `paper-bytes` - Paper's `ItemStack.serializeAsBytes`, gzip-compressed. It records the data
  version, so the server upgrades stored items itself after a Minecraft update. Paper and Folia only.

Every record says which format it is in (`item-format`, and a record layout `format-version`), so
both formats are read side by side and new saves use the configured one. After the setting changes,
the stored player records are converted once at the next start (`migrate-item-format: true`), after a
copy is made: `backups/item-format-<time>/` holds the YAML files or a copy of the SQLite file; on a
database server a `<prefix>player_data_bak_<time>` table holds the old rows. A record is rewritten only
when it was read completely and was not saved meanwhile; anything else is left as it is and reported.
`/xinv itemformat` shows the state, `/xinv itemformat verify` reads every record and counts the
formats, and `/xinv itemformat migrate [bukkit|paper-bytes]` converts at any time. Inventory versions
and death records are not converted; they keep the format they were written in.

On Spigot `paper-bytes` falls back to `bukkit` (with a startup warning), and records already stored in
Paper's format cannot be read there: such a player is told their inventory cannot be loaded and the
record is left untouched, not emptied. Before moving a server from Paper to Spigot, run
`/xinv itemformat migrate bukkit` on Paper.

### Migrating Storage

```
/xinv convert yaml sqlite         # YAML to SQLite
/xinv convert sqlite postgresql   # SQLite to PostgreSQL
/xinv convert mysql yaml          # MySQL to YAML
```

## Network Sync

For networks where several servers share one database. Off by default (`sync.enabled: false`); Redis is required (`sync.mode: REDIS`, the only mode).

How a player moves from server A to server B:

1. While the player is on A, A holds their lock in Redis (`xinventories:lock:<uuid>`), refreshed every third of `sync.transfer-lock.timeout-seconds`, so only A loads and saves them. A crashed server's locks expire after that timeout.
2. When they leave A, A saves them, writes every save still waiting in the write-behind cache to the database, stores a **handoff record** (`xinventories:handoff:<uuid>`, kept 30 minutes) listing the version of each record it wrote, and only then releases the lock. If the write or the record fails, A keeps the lock (and keeps refreshing it) and retries every 5 seconds.
3. B's join waits for the lock, up to `timeout-seconds`, with the player's switch guard held: they cannot move items until it is done. If A still holds it after that, nothing is loaded or saved and the player is disconnected to rejoin.
4. Once B has the lock it reads the handoff record. Every load of that player's records must then find at least the versions A wrote. A read that comes back older or missing (a stale cached copy on B, a lagging database read) is retried every 250 ms until `timeout-seconds`; if it is still older, the load fails like an unreadable record (nothing applied, nothing saved) rather than applying old data.

Every save gives a record a version above any this server has seen for it, and at least the clock in milliseconds, so versions count up across servers. (Before 1.3.0 every save wrote version 1.)

### Velocity companion (optional)

`xInventories-Velocity-<version>.jar` (built from `velocity-companion/`, Velocity 3.3+, Java 17+) goes in the proxy's `plugins` folder. It has no configuration. On the channel `xinventories:handoff` it tells the server a player is leaving that they are about to switch, and the server they arrive on where they came from; it drops any message on that channel that it did not send, so players cannot fake one.

On the backends, set `sync.proxy-companion: true` (off by default; only with the companion installed). Then:
- the server being left saves the player and writes the save to the database as the switch starts, so a crash before its quit handler runs loses less;
- a server a player switches to while sync is off logs an error once, since servers sharing a database without sync overwrite each other's saves.

The handoff above does not depend on the companion; xInventories works the same without it. The companion and the handoff are unit-tested only; they have not been run on a real proxy with two servers.

## Region groups and live checks

With [WorldGuard](https://enginehub.org/worldguard) installed (optional; a soft dependency), a group
in groups.yml can list `regions`: a region id (any world) or `world:region_id`. A player standing in
one of them is in that group, before conditional and world groups are considered; when several
region groups match, the highest `priority` wins, and a region group with `conditions` only applies
to players who meet them. A region group normally lists no worlds.

```yaml
groups:
  arena:
    regions:
      - "world:pvp_arena"
    priority: 50
```

Crossing a region border switches the inventory through the same guarded switch a world change
uses (items cannot be moved while it runs). The group is checked once the player has stayed on the
new side for `group-checks.region-debounce-ticks` (default 10 ticks), so stepping back and forth
over a border switches nothing. Region switches do not teleport: the player stays where they are,
and `restore-location` only applies to world changes. Movement in vehicles is not followed (no
move event fires); the group is checked again on the next step on foot, teleport or world change.
`group-checks.regions: false` turns region groups off.

`group-checks.condition-recheck-seconds` (default 0, off) rechecks every online player's group on
a timer, so a conditional group takes effect when a permission is granted or a schedule starts,
without a world change. Without it, conditions are checked on join and world change only.

Region lookups use WorldGuard's region query on the player's thread (their region on Folia).
**Testing:** unit-tested with a stand-in for WorldGuard; not run with WorldGuard on a real server.

## Player self-service

Both parts are off by default and each also needs a permission (default false).

- **`/xinv mine view <group>`** (`self-service.view.enabled`, `xinventories.command.mine`) opens a
  read-only copy of the player's stored inventory in another group (for their current gamemode).
  Every click, drag, shift-click, number-key swap, drop, double-click and middle-click in it is
  cancelled, and it is refused in creative mode, so nothing can be taken out or copied.
- **`/xinv mine death`** (`self-service.death-restore`, `xinventories.command.mine.death`) gives back
  what the player dropped at their last death and nobody picked up: items that despawned, burned or
  fell out of the world. At the death, each dropped stack is marked; a stack picked up by anyone
  (a player, a mob, a hopper; a pickup another plugin cancels does not count) is left out of the
  restore, and once a death is restored its marked stacks still on the ground vanish when something
  tries to pick them up, so nothing is duplicated. The mark comes off as soon as a player, mob or
  hopper holds the stack. Rules: only the player's last death
  since the server started, only within `max-age-seconds` (default 600), only in the group they
  died in, enough free slots, `cooldown-seconds` (default 600) between restores, and an optional
  `cost` taken through Vault (refused when no economy plugin is installed). Which deaths were
  restored is kept in `data/restored-deaths.txt` for 30 days, so their marked stacks stay blocked
  across restarts; a marked stack lying in an unloaded chunk for longer than that becomes an
  ordinary item again.

**Testing:** unit-tested with MockBukkit (marking, pickups, restores, cooldown, cost, menu clicks);
not run on a real server.

## Discord webhooks

`webhooks` in config.yml (off by default) posts audit entries and anti-dupe detections to a Discord
channel. Messages are sent on a thread of their own with a bounded queue, at most `max-per-minute`
(default 20; the next message sent says how many were dropped), with one retry when Discord rate
limits. Values are escaped so a player name cannot format a message, and mentions are off.

- `webhooks.audit`: audit entries (needs `audit.enabled`); `actions` lists which (default: the
  destructive ones: clears, bulk clears and operations, stat resets).
- `webhooks.dupe`: anti-dupe detections of at least `min-severity` (default MEDIUM).

Each has a `title`, `description` and `color` with placeholders (listed in config.yml).
**Testing:** unit-tested with a stand-in HTTP transport; not sent to a real Discord channel.

## Languages

`language` in config.yml picks the language of player messages: `en` (messages.yml) or the code of
a `messages_<code>.yml` in the plugin folder. With `per-player-language: true` each player gets the
file for their own client language (`de_de`, then `de`) when there is one, otherwise `language`.
A key a translation lacks is taken from messages.yml, and console messages stay in English. Add a
language by copying messages.yml to `messages_<code>.yml` and translating the values.

| File | Language | Status |
|------|----------|--------|
| `messages.yml` | English | Written by hand |
| `messages_de.yml` | German | **Machine-drafted** (by an AI model), not yet checked by a native speaker |
| `messages_es.yml` | Spanish | **Machine-drafted** (by an AI model), not yet checked by a native speaker |
| `messages_fr.yml` | French | **Machine-drafted** (by an AI model), not yet checked by a native speaker |

The bundled files are written to the plugin folder when missing and never over an edited copy;
delete one to get the version of a newer release. Some text is not in messages.yml yet and stays
English in every language: menu item names and lore, and some command output written directly in
the code.

## Importing from other plugins

`/xinv import detect` lists the sources that have data; `/xinv import <source>` previews and runs an import (or use the import wizard in `/xinv gui`).

| Source | Versions | Where the data is read from | Groups |
|---|---|---|---|
| `pwi` PerWorldInventory | 1.x, 2.x (2.3.2) | `plugins/PerWorldInventory/data` | its groups |
| `mvi` Multiverse-Inventories | 5.x | its API or files | its groups |
| `myworlds` MyWorlds | current | world player files (needs Paper) | per world inventory |
| `husksync` HuskSync | 3.0 to 4.1 (snapshot formats 4 and 5), Bukkit data | its MySQL, MariaDB or PostgreSQL database: `import-sources.husksync` in config.yml, or HuskSync's own `config.yml` when that host is empty | one group, `husksync` |
| `mpdb` MySQLPlayerDataBridge | up to 4.9.2 | its MySQL tables: `import-sources.mpdb` in config.yml | one group, `mpdb` |

HuskSync: the newest snapshot of each player is imported (inventory, armor, off-hand, ender chest, health and max health, hunger, experience, gamemode, flight, potion effects). Items are converted with Paper's `ItemStack.deserializeBytes` from the data version of the snapshot's Minecraft version, so the import needs Paper; snapshots from HuskSync 2.x (format 3 and older), from Fabric servers, or from a Minecraft version the importer has no data version for (newer than 1.21.8 unless it is this server's own version) are refused for that player. MongoDB is not supported.

MySQLPlayerDataBridge: inventory, armor, off-hand, ender chest and experience. MPDB's item encoding is its own, so it must be installed on the server running the import; without it, Bukkit's object stream format is tried, which may not match, and players whose items cannot be decoded are reported and skipped rather than imported empty.

Neither importer has been run against real HuskSync or MPDB data: they were written from HuskSync's published storage layout and the MPDB table layout HuskSync's migration guide documents, and are tested against databases built to those layouts.

## PlaceholderAPI Placeholders

| Placeholder | Description |
|-------------|-------------|
| `%xinventories_group%` | Player's current inventory group |
| `%xinventories_group_display%` | Current group display name |
| `%xinventories_bypass%` | Whether player has bypass enabled |
| `%xinventories_groups_count%` | Total number of configured groups |
| `%xinventories_item_count%` | Total items in inventory |
| `%xinventories_empty_slots%` | Empty inventory slots |
| `%xinventories_armor_count%` | Equipped armor pieces |
| `%xinventories_version_count%` | Number of saved versions |
| `%xinventories_death_count%` | Number of death records |
| `%xinventories_balance%` | Per-group economy balance |
| `%xinventories_last_save%` | Last save timestamp |
| `%xinventories_locked%` | Whether inventory is locked |
| `%xinventories_lock_reason%` | Lock reason if locked |
| `%xinventories_storage_type%` | Current storage backend type |
| `%xinventories_cache_size%` | Current cache entry count |
| `%xinventories_cache_max%` | Maximum cache size |
| `%xinventories_cache_hit_rate%` | Cache hit rate percentage |
| `%xinventories_version%` | Plugin version |

## Developer API

### Getting the API

```kotlin
// Kotlin
val api = XInventoriesProvider.get()

// Java
XInventoriesAPI api = XInventoriesProvider.get();
```

### Example: Get Player's Current Group

```kotlin
val group = api.getGroupForWorld(player.world)
println("Player is in group: ${group.name}")
```

### Example: Save/Load Inventory

```kotlin
// Save current inventory
api.savePlayerData(player).thenAccept { result ->
    result.onSuccess { println("Saved!") }
    result.onFailure { println("Failed: ${it.message}") }
}

// Load from specific group
api.loadPlayerData(player, "creative").thenAccept { result ->
    result.onSuccess { println("Loaded!") }
}
```

### Example: Subscribe to Events

```kotlin
val subscription = api.onInventorySwitch { context ->
    println("${context.player.name} switched from ${context.fromGroup} to ${context.toGroup}")
}

// Later, unsubscribe
subscription.unsubscribe()
```

### Dependency

```kotlin
// build.gradle.kts
compileOnly(files("libs/xInventories-1.1.0.jar"))
```

```xml
<!-- pom.xml -->
<dependency>
    <groupId>sh.pcx</groupId>
    <artifactId>xInventories</artifactId>
    <version>1.1.0</version>
    <scope>provided</scope>
</dependency>
```

Make sure to add `xInventories` as a dependency or soft-dependency in your `plugin.yml`:

```yaml
depend: [xInventories]
# or
softdepend: [xInventories]
```

## Screenshots

<details>
<summary>Click to view screenshots</summary>

### Main Admin GUI
![Main GUI](images/GUI_MAIN.png)

### Group Management
![Groups GUI](images/GUI_GROUPS.png)

### Player Inventory Viewer
![Player GUI](images/GUI_PLAYER.png)

</details>

## Testing

xInventories includes a comprehensive test suite to ensure reliability and prevent regressions.

### Test Coverage

| Category | Tests | Description |
|----------|-------|-------------|
| **Unit Tests** | 2800+ | Serializers, models, cache, configuration, GUI logic, services, commands, hooks |
| **Integration Tests** | 950+ | Storage backends, services, API, economy, templates |
| **Total** | **3880 passing** | 40 skipped (MockBukkit limitations) |

### Platform layer and build layout

- `src/main/kotlin` is the code every server runs. It compiles against **spigot-api 26.1.2 and Adventure 4.17.0** (what Paper 1.20.5 ships), so a Paper-only call there does not compile. Component calls such as `sender.sendMessage(component)` or `meta.displayName(component)` resolve to extension functions in `internal/platform/PlatformText.kt` (import them) and go through `ServerPlatform.bridge`.
- `src/paper/kotlin` (the `paper` source set, compiled against paper-api 26.1.2) holds the Paper and Folia implementations (`PaperBridge`, `RegionPlatformScheduler`). Main code never names them; `ServerPlatform` and `PlatformScheduler.create` load them by class name when the server has Paper's API (Folia: its regionised server). Both source sets go into the one jar.
- `ApiCompatibilityTest` reads the compiled main classes and checks every Bukkit/Adventure member they use against Spigot 1.20.6, Paper 1.20.6 and Paper 26.3, including whether a type is an interface on that version (Sound, Attribute and InventoryView changed; see `ApiShapeCompat`).
- Threads: anything that touches a player runs on `plugin.dispatcherFor(player)` / `plugin.scheduler.runForEntity` (their region on Folia, the main thread elsewhere); server-wide work on `plugin.globalDispatcher` / `runGlobal`. See `PlatformScheduler`.

### Running Tests

> **Note:** Building/testing from source requires **JDK 25** (paper-api 26.1.2 is compiled against Java 25). The produced jar is Java 21 bytecode and still runs on Java 21 servers.

The unit tests run on the Paper 26.3 API with **MockBukkit for 26.3 from the pcxgg fork** (`org.mockbukkit.mockbukkit:mockbukkit-v26.3:4.118.0-pcx.1`; upstream MockBukkit has no 26.3 release yet). It resolves from `mavenLocal()`, so install it once before the first build:

```bash
git clone -b minecraft/v26.3 https://github.com/pcxgg/MockBukkit.git
(cd MockBukkit && ./gradlew publishToMavenLocal)
```

Once the fork is pushed and tagged, JitPack serves it as `com.github.pcxgg.MockBukkit:mockbukkit-v26.3:<tag>` (see the comment in `build.gradle`).

```bash
# Run all tests
./gradlew test

# Run with detailed output
./gradlew test --info

# View HTML report
# build/reports/tests/test/index.html
```

### End-to-end tests

`src/test/e2e` holds a [plugwright](https://github.com/Drownek/plugwright) suite that starts real Paper 26.3 servers (newest build) with the plugin, connects mineflayer bots and checks per-world inventory separation, commands, permissions, the admin GUI, storage conversion and the importers. Needs JDK 25 and Node 22 + npm on `PATH` (the convert spec reads the SQLite file with Node's built-in `node:sqlite`).

`build.gradle` declares five LocalMode environments. `./gradlew plugwrightTest` runs the first three one after the other; the Folia and Spigot smoke environments run only on request. Each has its own run directory (`src/test/e2e/generated/<env>/run`, wiped on every run):

| Environment | Ports (game / RCON) | Server | Specs |
|---|---|---|---|
| `local` | 25568 / 25578 | xInventories with `server-files/groups.yml` (survival = world + the end, nether = world_nether) and `server-files/config.yml` (YAML storage) | everything that is not an import, plus `convert.spec.ts` (YAML -> SQLite -> YAML, backend switched by editing `config.yml` and `/xinv reload`) and `import-detect-plain.spec.ts` (nothing to import on a plain server) |
| `imports` | 25600 / 25610 | + Multiverse-Core 5.8.1 and Multiverse-Inventories 5.3.6 (downloaded; `server-files/imports/mvi-groups.yml`), and a PerWorldInventory data folder written by hand in the PerWorldInventory-kt 2.3.2 format (`server-files/imports/PerWorldInventory`) | `import-mvi.spec.ts`, `import-pwi.spec.ts`, `import-myworlds-files.spec.ts` |
| `myworlds` | 25601 / 25611 | + BKCommonLib 2.0.5 build 2073 and MyWorlds 2.0.1 build 370 from ci.mg-dev.eu (`useWorldInventories: true`), and a Multiverse-Inventories data folder without the plugin (`server-files/myworlds`, files written by MVI 5.3.6) | `import-myworlds.spec.ts`, `import-mvi-files.spec.ts` |
| `folia` | 25571 / 25581 | The `local` setup on Folia 26.3 (newest build from the PaperMC downloads API, staged by `e2eServerJarFolia`) | the `SMOKE` specs: plugin enables (`lifecycle.spec.ts`), per-world separation (`separation.spec.ts`), group inventories survive a reconnect (`persistence.spec.ts`) |
| `spigot` | 25572 / 25582 | The `local` setup on Spigot 26.3 built by BuildTools (`e2eServerJarSpigot`; the first run takes a few minutes, the jar is cached in `~/.gradle/caches/xinventories-e2e-servers`; `-Pe2eSpigotJar=<path>` uses a jar you built) | the `SMOKE` specs |

Specs pin themselves to their environment (`LOCAL_ONLY` or `SMOKE` from `tests/support/environments.ts`, or `{ environments: [...] }` on the `describe.serial` block); everything else shows up as skipped in the other environments' reports. In the import environments xInventories starts with a single group (`server-files/imports/xinv-groups-single.yml`) so it never swaps inventories while the source plugin does; each import spec switches to the survival + nether groups before importing and checks the result by loading the imported inventories into the players (`/xinv load <player> <group>`, or by joining). Spec files run in no fixed order within an environment, so every spec sets up the group layout it needs.

```bash
./gradlew plugwrightTest                               # all environments
./gradlew plugwrightTest -Pplugwright.env=imports      # one environment
./gradlew plugwrightTest -PtestFiles=convert           # one spec file (in every environment)
./gradlew plugwrightTestFolia                          # Folia smoke run
./gradlew plugwrightTestSpigot                         # Spigot smoke run (BuildTools on first use)
```

Reports: `build/reports/plugwright/<env>.json`; server log: `src/test/e2e/generated/<env>/run/logs/latest.log`.

The published plugwright 3.0.0 bots only join servers up to Minecraft 26.1, so the suite uses the **pcxgg plugwright fork** (`3.1.0-pcx.1`, branch `pcx/26.3`), whose runner is built on the pcxgg forks of mineflayer, minecraft-protocol and minecraft-data (protocol 777). Neither part is published:

- the Gradle plugin comes from `mavenLocal()` (listed in `settings.gradle`);
- `src/test/e2e/package.json` links the runner by path: `file:../../../../plugwright/runner-package`, i.e. a `plugwright` checkout next to this repository.

```bash
# once, next to this repository (see the fork's README, "pcxgg fork")
git clone -b pcx/26.3 https://github.com/pcxgg/plugwright.git
cd plugwright
npm run install:packages && npm run build:packages
(cd gradle-plugin && ./gradlew publishToMavenLocal)
cd ../xInventories

./gradlew plugwrightTest            # reports: build/reports/plugwright/<env>.json
```

In CI, every job runs `.github/actions/bootstrap-forks` before its first Gradle step: it clones `pcxgg/plugwright` (and, for jobs that run the unit tests, `pcxgg/MockBukkit`) at pinned commits, publishes them to Maven local and caches the result per commit. Bump the `plugwright-ref` / `mockbukkit-ref` defaults in that action after changing a fork. CI cannot use the `file:` link for the runner: before an e2e job is added there, publish the fork's runner (`@plugwright/runner` 3.1.0-pcx.1) to an npm registry or vendor it into this repository, and point `package.json` at that.

### Test Framework

- **JUnit 5** - Test framework
- **MockK** - Kotlin mocking library
- **MockBukkit** - Bukkit API mocking for Paper (26.3, pcxgg fork)
- **plugwright** - End-to-end tests with mineflayer bots on a real Paper 26.3 server (pcxgg fork)
- **kotlinx-coroutines-test** - Coroutine testing utilities

### Test Categories

- **Serializers** - ItemStack, PlayerData, PotionEffect serialization/deserialization
- **Models** - Group, WorldPattern, PlayerData data classes
- **Cache** - Caffeine cache operations, dirty tracking, eviction
- **Configuration** - Config loading, validation, defaults
- **Storage** - YAML, SQLite storage operations and roundtrips
- **Services** - GroupService, StorageService, InventoryService, BackupService, MigrationService
- **API** - Public API methods, event handling, subscriptions

## Releasing

1. Bump `version` in `build.gradle`, turn the `[Unreleased]` section of `CHANGELOG.md` into `[x.y.z] - YYYY-MM-DD`, and refresh `spigot-resource.bbcode`.
2. Commit, tag `vx.y.z` and push the tag. The Release workflow builds the jar and creates the GitHub release from that changelog section.
3. Upload the jar to SpigotMC and paste `spigot-update-x.y.z.bbcode` as the update post.

`spigot-resource.bbcode` is the SpigotMC resource page. SpigotMC runs XenForo 1.4, whose BBCode is limited: only `[B] [I] [U] [S] [COLOR] [SIZE] [FONT] [URL] [IMG] [LIST] [LIST=1] [*] [CODE] [QUOTE] [SPOILER] [CENTER] [LEFT] [RIGHT] [INDENT]` render. There are no tables, headings, `[ICODE]`, `[HR]` or Markdown, so section headings are centred coloured text, inline code is `[FONT=Courier New]`, and `[CODE]` blocks go inside `[SPOILER]`s rather than lists.

## FAQ

**Q: Does this work with Spigot and Folia?**
A: Yes. One jar runs on Spigot, Paper and Folia, with the differences listed under [Requirements](#requirements).

**Q: How do I share inventories between servers?**
A: Point every server at the same MySQL, MariaDB or PostgreSQL database and enable `sync` with `mode: REDIS` in config.yml; see [Network Sync](#network-sync). Without Redis sync, two servers sharing a database can overwrite each other's saves. `MYSQL_NOTIFY` is not implemented, `PLUGIN_MESSAGING` was removed in 1.3.0, and neither are the `MERGE`/`PROMPT_ADMIN` conflict strategies implemented. The sync code is unit-tested but has not been run across two real servers.

**Q: Can I have different inventories for Creative and Survival in the same world?**
A: Yes! Enable `separateGameModeInventories: true` in the group settings.

**Q: How do I exclude certain players from inventory switching?**
A: Give them the `xinventories.bypass` permission, or `xinventories.bypass.<groupname>` for specific groups.

**Q: My players lost their inventory!**
A: Check `/xinv debug player <name>` for their data. You can also restore from backup with `/xinv backup restore <id>`.

**Q: How do I match multiple worlds with similar names?**
A: Use regex patterns in groups.yml, e.g., `patterns: ["skyblock_.*"]` matches skyblock_1, skyblock_2, etc.

**Q: Can I edit player inventories through the GUI?**
A: Yes! Use `/xinv gui`, navigate to Player Management, select a player, and you can view and manage their inventories for each group.

**Q: How do I recover a player's inventory after death?**
A: Use `/xinv death list <player>` to see recent deaths, then `/xinv death restore <player> <id>` to restore.

**Q: Can I have different balances per inventory group?**
A: Yes! Enable Vault economy integration in config.yml with `economy.separateByGroup: true`.

**Q: How do I import data from PerWorldInventory?**
A: Run `/xinv import detect` to check for compatible plugins, then `/xinv import pwi` to start the import.

**Q: How do I set up conditional groups?**
A: In groups.yml, add a `conditions` section with permission, schedule, cron, or placeholder requirements. Conditions are checked when a player joins and when they change worlds. A player whose conditions change while they stay in one world (a permission granted, a schedule starting) is moved on their next world change or rejoin, or within `group-checks.condition-recheck-seconds` when that is set (see [Region groups and live checks](#region-groups-and-live-checks)).

## Metrics

xInventories uses bStats to collect anonymous usage statistics (server count, versions and so on).
No personal or server-identifying data is collected. To opt out, set `enabled: false` in
`plugins/bStats/config.yml`.

## Support

Found a bug or want a feature? [Open an issue](https://github.com/pcxgg/xinventories/issues).

xInventories is free and open source. If it is useful on your server, a donation helps keep it
maintained.

<p align="center">
  <a href="https://www.paypal.com/donate/?hosted_button_id=LU5GCGRG985YY"><img src="https://raw.githubusercontent.com/pcxgg/branding/main/xinventories/branding/DONATE.png" alt="Support development: donate with PayPal" width="300"></a>
</p>

## License

MIT; see [LICENSE](LICENSE).
