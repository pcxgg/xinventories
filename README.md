<p align="center">
  <img src="images/BANNER.png" alt="Ashlar Inventories" width="800">
</p>

<p align="center">
  <a href="https://github.com/pcxgg/xinventories/actions/workflows/build.yml"><img src="https://github.com/pcxgg/xinventories/actions/workflows/build.yml/badge.svg" alt="Build"></a>
  <a href="https://github.com/pcxgg/xinventories/releases/latest"><img src="https://img.shields.io/github/v/release/pcxgg/xinventories?color=blue&label=latest" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Spigot%20%7C%20Paper%20%7C%20Folia-1.20.5%2B-blue" alt="Spigot, Paper and Folia 1.20.5+">
  <img src="https://img.shields.io/badge/Java-21%2B-orange" alt="Java 21+">
</p>

Ashlar Inventories keeps a separate inventory for each world, or each group of worlds, on your server. Walk
from survival into creative and your survival items are put away and waiting when you come back:
inventory, ender chest, experience, health, hunger and potion effects.

It is built for servers with more than one kind of world: survival next to creative, a minigame lobby,
a skyblock network. You decide which worlds share an inventory and which stand alone, and Ashlar Inventories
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
  restrictions with a vault, locks, bulk operations and an audit log, with dialogs where something
  has to be typed or confirmed.
- **Storage that fits your server.** YAML, SQLite, MySQL, MariaDB or PostgreSQL, with one command to
  move between them.
- **Keeps running when the database is down.** Players keep what they carry and nothing is
  overwritten until it is back; it reconnects on its own and catches everyone up without a restart.
- **Networks.** Carries inventories safely between servers that share a database, with an optional
  Velocity companion.
- **Importers.** Move over from Multiverse-Inventories, PerWorldInventory, MyWorlds, HuskSync or
  MysqlPlayerDataBridge.
- **Integrations.** PlaceholderAPI, per-group Vault economy, LuckPerms, Discord alerts.
- **Languages and API.** Messages in each player's own language, and a documented API with events for
  other plugins.
- **Update notices.** Admins hear about new releases and known problems in the console and when they
  join, and can download translations and send an error report from the game.

Each of these is described in detail further down.

## Downloads

Every jar is attached to each [GitHub release](https://github.com/pcxgg/xinventories/releases).

| Jar | Goes on | Needed when |
|-----|---------|-------------|
| `Ashlar-Inventories-<version>-slim.jar` | Spigot, Paper or Folia server | Always (or the next one). Downloads its libraries once |
| `Ashlar-Inventories-<version>-bundled.jar` | Spigot, Paper or Folia server | The server has no internet access: everything is inside |
| `xInventories-Velocity-<version>.jar` | Velocity proxy | You run a network and want server switches handed off in order |

The SpigotMC page carries the server jar only; the Velocity jar is on GitHub.

## Requirements

| Platform | Versions |
|----------|----------|
| Paper | 1.20.5 to 26.3 |
| Folia | 1.20.6 to 26.3 (Folia has no 1.20.5) |
| Spigot | 1.20.6 to 26.3 (Spigot has no 1.20.5) |
| Velocity (optional companion) | 3.4.0 and later |

- **Java 21** or newer (Java 25 for Minecraft 26.x servers).
- No database is needed on a single server.
- Optional: PlaceholderAPI, Vault, LuckPerms, WorldGuard.
- Every release is tested by hand and by an automated end-to-end suite that boots real Paper, Folia and
  Spigot servers and plays through them with bots.

What differs by platform (also logged at startup):
- **Spigot**: chat messages are plain coloured text (no click or hover actions); importing MyWorlds player files needs Paper, and Multiverse-Inventories items stored in Paper's byte format are skipped.
- **Folia**: everything that touches a player runs on the thread of the region they are in, and teleports are asynchronous. Folia does not fire `PlayerChangedWorldEvent` (nor `PlayerTeleportEvent` for a vanilla `/tp` into another dimension), so Ashlar Inventories checks each player's world once a tick on their own thread and switches when it changed; the switch starts at most one tick after the move. Lock events (`InventoryLockEvent`) fire on the locked player's region thread as well.

Paper is recommended: Spigot has no click or hover actions in chat and lacks Paper's item format. Spigot cannot read inventories a Paper or Folia server saved, so do not mix the two on one storage.

## Installation

1. Download `Ashlar-Inventories-<version>-slim.jar` (see [Downloads](#downloads)) and put it in your server's
   `plugins/` folder.
2. Start the server once. The first start downloads the libraries into `plugins/.mortar/` and checks
   each against its SHA-256; plugins built the same way share them.
3. Edit `plugins/Ashlar-Inventories/groups.yml` to say which worlds share an inventory, and
   `plugins/Ashlar-Inventories/config.yml` for everything else.
4. Run `/ashinv reload`.
5. Coming from another inventory plugin? Run `/ashinv import detect`.

### Upgrading from xInventories

Ashlar Inventories is xInventories under a new name, and takes over everything it had:

1. Stop the server, remove the xInventories jar and put the Ashlar Inventories jar in its place. The
   two do not run beside each other.
2. Start the server. The first start copies `plugins/xInventories/` into `plugins/Ashlar-Inventories/`
   and checks every copied file. The old folder is only read, so it stays a complete backup.
3. Your settings are kept in the new config.yml layout (the file as it was stays beside it as
   `config.yml.v<number>.bak`), and the message texts you changed are kept in `lang/`.

`/xinventories`, `/xinv` and `/xi` still run the command, every `xinventories.*` permission still
grants what it did, and the `%xinventories_...%` placeholders still work, all until version 3. Database
tables, the Redis keys and the Velocity companion keep their names. In a network, change all servers
in one go.

## Commands

All commands use `/ashinv` (aliases: `/xinventories`, `/xinv`, `/xi`)

| Command | Description | Permission |
|---------|-------------|------------|
| `/ashinv` | Show help menu | `ashlar.inventories.command` |
| `/ashinv reload` | Reload configuration | `ashlar.inventories.command.reload` |
| `/ashinv save [player]` | Save player inventory | `ashlar.inventories.command.save` |
| `/ashinv load <player> [group]` | Load player inventory | `ashlar.inventories.command.load` |
| `/ashinv gui [compare\|templates\|groups\|bulk\|search\|lookup\|editor\|versions\|deaths]` | Open admin GUI | `ashlar.inventories.command.gui` (sections: `ashlar.inventories.admin.<section>`) |
| `/ashinv group <list\|info\|create\|delete> [name]` | Manage groups | `ashlar.inventories.command.group` |
| `/ashinv group confirm <file\|last>` | After Ashlar Worlds was removed: say which groups count now | `ashlar.inventories.command.group` |
| `/ashinv world <assign\|unassign\|list> [world] [group]` | Manage world assignments | `ashlar.inventories.command.world` |
| `/ashinv pattern <add\|remove\|list> <group> [pattern]` | Manage regex patterns | `ashlar.inventories.command.pattern` |
| `/ashinv cache <stats\|clear> [player]` | Manage cache | `ashlar.inventories.command.cache` |
| `/ashinv backup <create\|restore\|list\|delete> [name/id]` | Manage backups | `ashlar.inventories.command.backup` |
| `/ashinv convert <from> <to>` | Migrate storage (yaml/sqlite/mysql/mariadb/postgresql) | `ashlar.inventories.command.convert` |
| `/ashinv itemformat [status\|verify\|migrate [bukkit\|paper-bytes]]` | Show, check or convert the item format of stored inventories | `ashlar.inventories.command.itemformat` |
| `/ashinv debug [info\|player\|storage] [player]` | Debug information | `ashlar.inventories.command.debug` |
| `/ashinv status` | Whether storage can be reached, and what waits for it | `ashlar.inventories.command.status` |
| `/ashinv history <player> [group]` | Inventory version history | `ashlar.inventories.command.history` |
| `/ashinv restore <player> <version>` | Restore a version | `ashlar.inventories.command.restore` |
| `/ashinv snapshot <player>` | Create a manual snapshot | `ashlar.inventories.command.snapshot` |
| `/ashinv deaths <player> [restore\|view] [death-id]` | Death recovery | `ashlar.inventories.command.deaths` (restore: `.restore`) |
| `/ashinv template <list\|view\|create\|apply\|delete\|edit\|reload> [args]` | Inventory templates | `ashlar.inventories.command.template` |
| `/ashinv restrict <group> <list\|add\|remove\|mode\|test\|strip> [args]` | Item restrictions | `ashlar.inventories.command.restrict` |
| `/ashinv vault [player\|claim]` | View/claim confiscated items | `ashlar.inventories.command.vault` (others: `.others`) |
| `/ashinv conditions <group>` | View group conditions | `ashlar.inventories.command.group` |
| `/ashinv whoami` | Show current group and match reason | `ashlar.inventories.command` |
| `/ashinv mine` | Menu of your own stored inventories and your last death | `ashlar.inventories.command.mine` |
| `/ashinv mine view <group>` | Look at your own stored inventory in another group (read-only; `self-service.view`) | `ashlar.inventories.command.mine` |
| `/ashinv mine death` | Get back what you lost at your last death (`self-service.death-restore`) | `ashlar.inventories.command.mine` and `.mine.death` |
| `/ashinv return [group]` | Teleport back to your last location in a group (default: the group you were in before this one; needs `save-location`) | `ashlar.inventories.command.return` |
| `/ashinv lock <player> [reason] [duration]\|list\|status <player>` | Lock player inventory, list locks, show a lock | `ashlar.inventories.command.lock` |
| `/ashinv unlock <player>` | Unlock player inventory | `ashlar.inventories.command.lock` |
| `/ashinv import <detect\|plugin> [args]` | Import from other plugins | `ashlar.inventories.command.import` |
| `/ashinv sync <status\|servers\|locks\|lock\|unlock\|invalidate\|stats> [player]` | Network sync status | `ashlar.inventories.command.sync` (unlock: `.unlock`) |
| `/ashinv bulk <clear\|apply-template\|reset-stats\|export> <group>` | Bulk operations | `ashlar.inventories.admin.bulk` |
| `/ashinv audit <player\|search\|export\|stats> [args]` | View audit log | `ashlar.inventories.admin.audit` (export: `.export`) |
| `/ashinv stats [cache\|storage\|performance]` | Plugin statistics | `ashlar.inventories.admin.stats` |
| `/ashinv merge <player> <source> <target> [strategy]` | Merge inventories | `ashlar.inventories.admin.merge` |
| `/ashinv export <player> [group] [file]` | Export to JSON | `ashlar.inventories.admin.export` |
| `/ashinv importjson <player> <file> [group]` | Import from JSON | `ashlar.inventories.admin.import` |
| `/ashinv expiration <status\|preview\|run\|exclude>` | Data expiration | `ashlar.inventories.admin.expiration` |
| `/ashinv tempgroup <assign\|remove\|list\|extend> [player] [group] [duration]` | Temporary groups | `ashlar.inventories.admin.tempgroup` |
| `/ashinv reset [group]` | Reset your inventory to your current group's template (only the group you are in) | `ashlar.inventories.reset` |
| `/ashinv changelog` | The recent Ashlar Inventories releases (`service.changelog`) | `ashlar.inventories.changelog` |
| `/ashinv language download <code>` | Download a translation of the messages (`service.languages`) | `ashlar.inventories.language` |
| `/ashinv report [notes]`, `/ashinv report confirm` | Prepare an error report, then send it (`service.reports`) | `ashlar.inventories.report` |

## Permissions

### Admin Permission
| Permission | Description | Default |
|------------|-------------|---------|
| `ashlar.inventories.admin` | Full admin access: `ashlar.inventories.command.*`, `ashlar.inventories.admin.*`, `ashlar.inventories.expiration.exempt`, `ashlar.inventories.reset` and the PCX service permissions below (not bypass) | op |
| `ashlar.inventories.command.*` | Every `/ashinv` command | op |
| `ashlar.inventories.admin.*` | Every admin tool below | op |

### Command Permissions
| Permission | Description | Default |
|------------|-------------|---------|
| `ashlar.inventories.command` | Use base command | true |
| `ashlar.inventories.command.reload` | Reload configuration | op |
| `ashlar.inventories.command.save` | Save inventories | op |
| `ashlar.inventories.command.save.others` | Save other players | op |
| `ashlar.inventories.command.load` | Load inventories | op |
| `ashlar.inventories.command.group` | Manage groups | op |
| `ashlar.inventories.command.world` | Manage worlds | op |
| `ashlar.inventories.command.pattern` | Manage patterns | op |
| `ashlar.inventories.command.cache` | Manage cache | op |
| `ashlar.inventories.command.backup` | Manage backups | op |
| `ashlar.inventories.command.convert` | Migrate storage | op |
| `ashlar.inventories.command.itemformat` | Show, verify and convert the item format | op |
| `ashlar.inventories.command.debug` | Debug commands | op |
| `ashlar.inventories.command.status` | See whether storage can be reached (`/ashinv status`) | op |
| `ashlar.inventories.command.gui` | Open admin GUI (`ashlar.inventories.gui`, the old name, still grants it) | op |
| `ashlar.inventories.command.history` | Version history | op |
| `ashlar.inventories.command.restore` | Restore versions | op |
| `ashlar.inventories.command.snapshot` | Manual snapshots | op |
| `ashlar.inventories.command.deaths` | Death records | op |
| `ashlar.inventories.command.deaths.restore` | Restore death inventories | op |
| `ashlar.inventories.command.template` | Manage templates (`.create`, `.apply`, `.delete`, `.edit`, `.reload`) | op |
| `ashlar.inventories.command.restrict` | Manage restrictions | op |
| `ashlar.inventories.command.vault` | Confiscation vault | op |
| `ashlar.inventories.command.vault.others` | Other players' vaults | op |
| `ashlar.inventories.command.balance` | Balances (`.set`, `.transfer`) | op |
| `ashlar.inventories.command.lock` | Lock/unlock inventories | op |
| `ashlar.inventories.command.import` | Import from plugins | op |
| `ashlar.inventories.command.sync` | Network sync | op |
| `ashlar.inventories.command.sync.unlock` | Force-release a network lock | op |
| `ashlar.inventories.command.return` | `/ashinv return` (grant it to players who should use it) | op |
| `ashlar.inventories.command.mine` | `/ashinv mine view` (also needs `self-service.view.enabled`) | false |
| `ashlar.inventories.command.mine.death` | `/ashinv mine death` (also needs `ashlar.inventories.command.mine` and `self-service.death-restore.enabled`; only deaths while the player had it count) | false |
| `ashlar.inventories.reset` | `/ashinv reset` | true |

### Admin Tool Permissions
| Permission | Description | Default |
|------------|-------------|---------|
| `ashlar.inventories.admin.audit` | Audit log (`.export` to export it) | op |
| `ashlar.inventories.admin.bulk` | Bulk operations | op |
| `ashlar.inventories.admin.stats` | Statistics | op |
| `ashlar.inventories.admin.import` / `.export` | JSON import / export | op |
| `ashlar.inventories.admin.merge` | Merge inventories | op |
| `ashlar.inventories.admin.expiration` | Data expiration | op |
| `ashlar.inventories.admin.tempgroup` | Temporary groups | op |
| `ashlar.inventories.admin.templates`, `.groups`, `.search`, `.edit`, `.versions`, `.deaths`, `.compare` | GUI sections | op |
| `ashlar.inventories.expiration.exempt` | Stored data never expires | op |

### PCX Service Permissions
| Permission | Description | Default |
|------------|-------------|---------|
| `ashlar.inventories.notify` | Told on join about a newer release, announcements and known problems | op |
| `ashlar.inventories.changelog` | `/ashinv changelog` | op |
| `ashlar.inventories.language` | `/ashinv language download` | op |
| `ashlar.inventories.report` | `/ashinv report` | op |

### Bypass Permissions
| Permission | Description | Default |
|------------|-------------|---------|
| `ashlar.inventories.bypass` | Bypass all inventory switching | false |
| `ashlar.inventories.bypass.<group>` | Bypass switching for specific group | false |
| `ashlar.inventories.lock.bypass` | Bypass inventory locks | false |
| `ashlar.inventories.gamemode.bypass` | Keep your gamemode when entering a group with `enforce-gamemode` | false |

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
    use-ssl: false        # encrypt the connection
    ssl-verify: true      # with use-ssl: check the server's certificate and host name
    properties: ""        # extra JDBC parameters, e.g. serverSslCert=/path/to/ca.pem (MariaDB)
    pool:
      maximum-pool-size: 10
      minimum-idle: 2
      connection-timeout: 30000
      idle-timeout: 600000
      max-lifetime: 1800000

# Cache settings
cache:
  enabled: true
  max-size: 1000
  ttl-minutes: 30
  write-behind-seconds: 5

# Feature toggles
features:
  async-saving: true
  admin-notifications: true

# Performance settings
performance:
  thread-pool-size: 4

# Backup settings
backup:
  directory: "backups"
  max-backups: 7
  auto-backup: true
  interval-hours: 24

# Audit log (/ashinv audit and the audit log menu)
audit:
  enabled: true
  retention-days: 30
  # Staff views of an inventory
  log-views: false
  # Every inventory save and load (joins, quits, world and gamemode changes)
  log-saves: false

# Anti-dupe checks (on by default; they only report, freezing is off)
anti-dupe:
  enabled: true
  sensitivity: MEDIUM
  min-switch-interval-ms: 500
  freeze-on-detection: false
  notify-admins: true
  log-detections: true
```

The audit log records staff edits, version and death restores, template applications, bulk
operations, clears (clear-on-death, data expiration, the API), locks and unlocks (also a lock that
ran out) and group changes while `audit.enabled` is on. Inventory saves and loads (`log-saves`) and
staff views (`log-views`) are off by default: on a busy server they would be most of the log.

Anti-dupe reports a player whose own movement switches groups faster than `min-switch-interval-ms`,
and a group whose stored inventory holds far more items on re-entry than the player left it with.
Switches by commands, the API or plugins and staff changes to stored inventories (editor, bulk
operations, imports, merges) are not reported.

### groups.yml

```yaml
# Group for every world not assigned elsewhere
default-group: survival

groups:
  # Example: Survival worlds group
  survival:
    priority: 10
    worlds:
      - "world"
      - "world_nether"
      - "world_the_end"
    patterns: []
    settings:
      save-health: true
      save-hunger: true
      save-saturation: true
      save-exhaustion: true
      save-experience: true
      save-potion-effects: true
      save-ender-chest: true
      save-gamemode: false
      separate-gamemode-inventories: true
      clear-on-death: false
      clear-on-join: false

  # Example: Creative worlds group
  creative:
    priority: 10
    worlds:
      - "creative"
      - "plots"
    patterns:
      - "creative_.*"
    settings:
      separate-gamemode-inventories: false
      save-ender-chest: false

  # Example: Minigames using regex pattern
  minigames:
    priority: 20
    worlds: []
    patterns:
      - "game_.*"
      - "arena_.*"
    settings:
      save-health: false
      save-hunger: false
      save-experience: false
      save-potion-effects: false
      clear-on-join: true
```

### Group Settings

| Setting | Description | Default |
|---------|-------------|---------|
| `save-health` | Save/restore player health | `true` |
| `save-hunger` | Save/restore food level | `true` |
| `save-saturation` | Save/restore saturation | `true` |
| `save-exhaustion` | Save/restore exhaustion | `true` |
| `save-experience` | Save/restore XP and levels | `true` |
| `save-potion-effects` | Save/restore potion effects | `true` |
| `save-ender-chest` | Save/restore ender chest | `true` |
| `save-gamemode` | Restore gamemode on switch | `false` |
| `separate-gamemode-inventories` | Separate inventories per gamemode | `true` |
| `clear-on-death` | Clear inventory on death | `false` |
| `clear-on-join` | Clear inventory when entering a group that has nothing stored for the player | `false` |

The settings below are off by default.

| Setting (groups.yml) | Description | Default |
|---------|-------------|---------|
| `save-absorption` | Save/restore absorption hearts | `false` |
| `save-held-slot` | Save/restore the selected hotbar slot | `false` |
| `save-freeze-ticks` | Save/restore freeze ticks (powder snow) | `false` |
| `save-attributes` | Save/restore attribute base values and the attribute modifiers plugins or commands added | `false` |
| `save-persistent-data` | Save/restore the player's persistent data container, filtered by `persistent-data-namespaces` | `false` |
| `persistent-data-namespaces.allow` / `.deny` | Namespaces kept per group (empty `allow`: all) and never kept | `[]` / `[]` |
| `save-respawn-point` | Keep a respawn point (bed, anchor, `/spawnpoint`) per group, and respawn inside the group | `false` |
| `save-location` | Remember the player's last location in the group (used by `restore-location` and `/ashinv return`) | `false` |
| `restore-location` | `never`, `at-spawn` or `always`: put the player back at that location on entering the group | `never` |
| `enforce-gamemode` | Gamemode set on entering the group (`SURVIVAL`, `CREATIVE`, `ADVENTURE`, `SPECTATOR`) | none |

Fire ticks, remaining air and maximum air are kept per group too (`save-fire-ticks`,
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
- **`/ashinv return [group]`** teleports to the last location stored for that group (default: the
  group the player was in before the current one), or to the nearest safe spot when that place is
  no longer safe; the switch into the group then happens as for any world change. Ashlar Worlds, when
  it is installed, is asked first whether the player may enter that world.
- **Respawn point.** The point is stored when it lies in the group and given back on entering the
  group as a forced point (so it holds even if the bed or anchor is gone). Entering a group with no
  stored point clears a point from another group. When the player would respawn outside the group
  (no point in it), they respawn at the spawn of the world they died in, or of the group's first
  loaded world, instead. A plugin listening at `HIGHEST` on `PlayerRespawnEvent` still has the last
  word.
- **Enforced gamemode.** On join and on a switch into the group, the inventory of the enforced
  gamemode's slot is loaded and the player is put in that gamemode as it is applied; the inventory
  they leave with was saved (and, with versioning on, versioned) before. Later gamemode changes
  inside the group are not blocked. Players with `ashlar.inventories.gamemode.bypass` keep their own.
- **Attributes.** Base values of every attribute, and modifiers whose key is outside Minecraft's
  namespace and not from a worn or held item. Modifiers carry keys only from Minecraft 1.21, so on
  1.20.5/1.20.6 only base values are kept. A group entered for the first time keeps the current base
  values (there is no reliable fresh value per attribute) and drops the plugin modifiers.
- **Persistent data.** Byte, short, int, long, float, double, string, byte/int/long array and
  nested container values; list and container-array values are left on the player. Keys outside the
  allowed namespaces are never touched. A group entered for the first time starts without the kept
  keys.
- **Folia.** Teleport events do not fire there for a vanilla `/tp` into another dimension, so the
  last location left behind is the one seen on the tick before the world change.

### Messages

`lang/en.yml` holds every message in MiniMessage format, `lang/<code>.yml` a translation (see
[Languages](#languages)).

```yaml
no-permission: "<red>You don't have permission to do that."
reloaded: "<green>Configuration reloaded successfully!"
# ... more messages
```

### A file that cannot be read

A file that is not valid YAML is never read as empty or as the defaults. config.yml and groups.yml are
copied to `config.last-good.yml` and `groups.last-good.yml` each time they load.

- **At startup** a broken file is reported and its last-good copy is used instead. Without a last-good
  copy, a broken config.yml or groups.yml keeps Ashlar Inventories from starting until the file is
  fixed (the defaults would open a different storage backend or put every world in one group). A
  message that cannot be read is shown as the plugin ships it.
- **On `/ashinv reload`** a broken file cancels the reload: every setting in force is kept, the
  storage backend is not switched, and the reload command lists what could not be read.
- While config.yml cannot be read, a change the plugin writes to it (shared slots, expiration
  exemptions) first copies the broken file to `config.yml.unreadable-<time>`; groups.yml does the
  same (`groups.yml.unreadable-<time>`).

## Storage Backends

### YAML (Default)
- Stores data in `plugins/Ashlar-Inventories/data/players/`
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
  (4.0.0) and PostgreSQL (42.7.15) drivers are downloaded the first time they are needed and
  checked against their SHA-256; the bundled jar has them inside.
- `use-ssl` encrypts the connection. `ssl-verify` (on by default) also checks the database
  server's certificate against the authorities Java trusts and that it is for `host` (MySQL
  `sslMode=VERIFY_IDENTITY`, MariaDB and PostgreSQL `verify-full`). For a self-signed certificate,
  name its file in `properties`: MariaDB `serverSslCert=/path/to/ca.pem`, PostgreSQL
  `sslrootcert=/path/to/ca.pem`, MySQL `trustCertificateKeyStoreUrl=file:/path/to/trust.p12` with
  `trustCertificateKeyStoreType=PKCS12` and `trustCertificateKeyStorePassword`. `ssl-verify: false`
  encrypts without checking, so anyone between the server and the database could pose as it.
  A config.yml from before 1.3.1 with `use-ssl: true` gets `ssl-verify: false` written once, with a
  console warning, so it keeps connecting; set it to `true` to turn the check on.
- `properties` add or override JDBC parameters.

### Saves storage has not taken yet

Saves wait in memory for the write-behind flush (`cache.write-behind-seconds`), apart from the
cache, so the cache's size cap and expiry never drop one. When storage refuses a write (the
database is down), the waiting saves are also written to `plugins/Ashlar-Inventories/pending-writes.bin`
and retried until storage takes them; saves made during the outage are added to the end of the
file, every write is forced to disk, and the file is deleted once storage has taken them all. If
the server stops or crashes first, the next start writes them from that file, each only where
storage does not hold a newer version of that record (one another server saved meanwhile is kept,
and the older save skipped with a warning). A `pending-writes.bin` that cannot be
read completely is moved to `pending-writes.bin.unreadable-<time>`, never deleted, and reported in
the console; the saves that could be read from it are still written.

### When storage cannot be reached

Ashlar Inventories always finishes starting, also when its database cannot be reached, and keeps running
when the connection is lost later. Until storage is back it runs in protected mode:

- A player who joins keeps what they carry; nothing is loaded over it and nothing is saved for them.
  They are told why, and so are admins (`ashlar.inventories.admin`).
- World, gamemode, region and condition changes do not switch inventories; the player keeps the one
  they hold and is told it switches once storage is back.
- Saves of players who were loaded before the connection was lost wait in `pending-writes.bin`, as
  above.
- Inventory versions and death records taken meanwhile wait in `pending-history.yml` and are
  written once storage is back, also after a restart; they are not dropped.
- Commands, menus, the API and the version and death count placeholders that read storage say it
  cannot be reached instead of showing no data. Bulk operations, data expiry, deletes and pruning
  do not run; a scheduled expiry run is skipped.
- The connection is tried again in the background, 5 seconds after the failure, then twice as long
  each time up to once a minute. `/ashinv status` shows the state, the attempts, the next one and the
  last error. `/ashinv reload` applies corrected storage settings at once.

Once storage answers, the waiting saves are written and every online player is brought up to date
once, without a restart: held switches are made, and a player who joined during the outage keeps
what they carry now (whatever they did meanwhile included) as long as their stored inventory is
still the one they arrived with. If it changed meanwhile (another server or an admin saved it), the
stored one is loaded, as on any join. A player who left before storage came back is checked the
same way at their next join, also after a restart (`plugins/Ashlar-Inventories/outage-arrivals.yml`),
against the group whose inventory they took away: when they left from another group's world while
their switch was held, what they carry stays that group's and is not saved into the other.

### Table prefix
`storage.table-prefix` (default `xinventories_`, the names of every earlier release) is put in
front of every table name, so several servers can keep separate data in one database. Letters,
digits and `_` only; it is lower-cased. Changing it on an existing database starts with new, empty
tables; the old ones are not renamed.

### Item format
`storage.item-format` sets how items are written:

- `bukkit` (default) - Bukkit's serialization. Works everywhere.
- `paper-bytes` - Paper's `ItemStack.serializeAsBytes`, gzip-compressed. It records the data
  version, so the server upgrades stored items itself after a Minecraft update. Paper and Folia only.

Every record says which format it is in (`item-format`, and a record layout `format-version`), so
both formats are read side by side and new saves use the configured one. After the setting changes,
the stored player records are converted once at the next start (`migrate-item-format: true`), after a
copy is made: `backups/item-format-<time>/` holds the YAML files or a copy of the SQLite file; on a
database server a `<prefix>player_data_bak_<time>` table holds the old rows. A record is rewritten only
when it was read completely and was not saved meanwhile; anything else is left as it is and reported.
`/ashinv itemformat` shows the state, `/ashinv itemformat verify` reads every record and counts the
formats, and `/ashinv itemformat migrate [bukkit|paper-bytes]` converts at any time. Inventory versions
and death records are not converted; they keep the format they were written in.

On Spigot `paper-bytes` falls back to `bukkit` (with a startup warning), and records already stored in
Paper's format cannot be read there: such a player is told their inventory cannot be loaded and the
record is left untouched, not emptied. Before moving a server from Paper to Spigot, run
`/ashinv itemformat migrate bukkit` on Paper.

### Migrating Storage

```
/ashinv convert yaml sqlite         # YAML to SQLite
/ashinv convert sqlite postgresql   # SQLite to PostgreSQL
/ashinv convert mysql yaml          # MySQL to YAML
```

## Network Sync

For networks where several servers share one database. Off by default (`sync.enabled: false`); Redis is required (`sync.mode: REDIS`, the only mode).

How a player moves from server A to server B:

1. While the player is on A, A holds their lock in Redis (`xinventories:lock:<uuid>`), refreshed every third of `sync.transfer-lock.timeout-seconds`, so only A loads and saves them. A crashed server's locks expire after that timeout.
2. When they leave A, A saves them, writes every save still waiting in the write-behind cache to the database, stores a **handoff record** (`xinventories:handoff:<uuid>`, kept 30 minutes) listing the version of each record it wrote, and only then releases the lock. If the write or the record fails, A keeps the lock (and keeps refreshing it) and retries every 5 seconds.
3. B's join waits for the lock, up to `timeout-seconds`, with the player's switch guard held: they cannot move items until it is done. If A still holds it after that, nothing is loaded or saved and the player is disconnected to rejoin.
4. Once B has the lock it reads the handoff record. Every load of that player's records must then find at least the versions A wrote. A read that comes back older or missing (a stale cached copy on B, a lagging database read) is retried every 250 ms until `timeout-seconds`; if it is still older, the load fails like an unreadable record (nothing applied, nothing saved) rather than applying old data.

When Redis cannot be reached, no server can take a lock, so none can tell whether the server a player left has finished saving them: a switch to another server is refused (the player is disconnected from the server they tried, and Velocity puts them back where they were, with what they had), and players stay where they are and keep playing. Each server says once that Redis is gone and once that it is back. Sync resumes by itself when Redis answers again; each server then forgets the inventories it had cached, since the notices sent meanwhile were missed.

Every save gives a record a version above any this server has seen for it, and at least the clock in milliseconds, so versions count up across servers.

### Velocity companion (optional)

`xInventories-Velocity-<version>.jar` (built from `velocity-companion/`, Velocity 3.4.0 and later, Java 17+) goes in the proxy's `plugins` folder. It has no configuration. On the channel `xinventories:handoff` it tells the server a player is leaving that they are about to switch, and the server they arrive on where they came from; it drops any message on that channel that it did not send, so players cannot fake one.

On the backends, set `sync.proxy-companion: true` (off by default; only with the companion installed). Then:
- the server being left saves the player and writes the save to the database as the switch starts, so a crash before its quit handler runs loses less;
- a server a player switches to while sync is off logs an error once, since servers sharing a database without sync overwrite each other's saves.

The handoff above does not depend on the companion; Ashlar Inventories works the same without it.

## With Ashlar Worlds

Ashlar Worlds, a plugin of the same family, can set which worlds belong together, for every Ashlar plugin. Once it does:

- Its world groups replace the `worlds` and `patterns` of groups.yml, all of them. A group groups.yml
  does not have is added there with default settings. Settings, conditions and regions stay here.
- `/ashinv world`, `/ashinv pattern` and the world menus say so instead of changing anything.
- A gamemode, flight or respawn point it takes care of is left alone here.

When Ashlar Worlds is no longer running, nobody's inventory is switched: every player keeps what they
carry, also after a restart, and admins are told. That ends when it is back, or when you choose, with
`/ashinv group confirm` or in the world menu:

- `file`: groups.yml decides, as it is.
- `last`: the groups Ashlar Worlds set last are written into groups.yml, which then decides.

Without Ashlar Worlds, the other Ashlar plugins read the world groups from groups.yml.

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

## Player self-service

Both parts are off by default and each also needs a permission (default false).

- **`/ashinv mine view <group>`** (`self-service.view.enabled`, `ashlar.inventories.command.mine`) opens a
  read-only copy of the player's stored inventory in another group (for their current gamemode).
  Every click, drag, shift-click, number-key swap, drop, double-click and middle-click in it is
  cancelled, and it is refused in creative mode, so nothing can be taken out or copied.
- **`/ashinv mine death`** (`self-service.death-restore`, `ashlar.inventories.command.mine` and
  `.mine.death`) gives back what the player dropped at their last death and nobody picked up: items that despawned, burned or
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

## Discord webhooks

`webhooks` in config.yml (off by default) posts audit entries and anti-dupe detections to a Discord
channel. Messages are sent on a thread of their own with a bounded queue, at most `max-per-minute`
(default 20; the next message sent says how many were dropped), with one retry when Discord rate
limits. Values are escaped so a player name cannot format a message, and mentions are off.

- `webhooks.audit`: audit entries (needs `audit.enabled`); `actions` lists which (default: the
  destructive ones: clears, bulk clears and operations, stat resets).
- `webhooks.dupe`: anti-dupe detections of at least `min-severity` (default MEDIUM).

Each has a `title`, `description` and `color` with placeholders (listed in config.yml).

## Languages

`language` in config.yml picks the language of player messages: `en` or the code of a translation.
With `per-player-language: true` each player gets their own client's language (`de_de`, then `de`)
when there is a translation, otherwise `language`. A message a translation lacks is shown in English,
and console messages stay in English.

| Code | Language | Status |
|------|----------|--------|
| `en` | English | Written by hand |
| `de` | German | **Machine-drafted** (by an AI model), not yet checked by a native speaker |
| `es` | Spanish | **Machine-drafted** (by an AI model), not yet checked by a native speaker |
| `fr` | French | **Machine-drafted** (by an AI model), not yet checked by a native speaker |

The translations are in the jar. To change a text, write its key into
`plugins/Ashlar-Inventories/lang/<code>.yml`: what that file has wins, and everything else follows the
plugin. A `lang/<code>.yml` with a new code adds a language. `/ashinv language download <code>` gets
one from the PCX service when it has it (see below); it saves `pt-BR` as `lang/pt_br.yml`.

## Importing from other plugins

`/ashinv import detect` lists the sources that have data; `/ashinv import <source>` previews and runs an import.

| Source | Versions | Where the data is read from | Groups |
|---|---|---|---|
| `pwi` PerWorldInventory | 1.x, 2.x (2.3.2) | `plugins/PerWorldInventory/data` | its groups |
| `mvi` Multiverse-Inventories | 5.x | its API or files | its groups |
| `myworlds` MyWorlds | current | world player files (needs Paper) | per world inventory |
| `husksync` HuskSync | 3.0 to 4.1 (snapshot formats 4 and 5), Bukkit data | its MySQL, MariaDB or PostgreSQL database: `import-sources.husksync` in config.yml, or HuskSync's own `config.yml` when that host is empty | one group, `husksync` |
| `mpdb` MySQLPlayerDataBridge | up to 4.9.2 | its MySQL tables: `import-sources.mpdb` in config.yml | one group, `mpdb` |

HuskSync: the newest snapshot of each player is imported (inventory, armor, off-hand, ender chest, health and max health, hunger, experience, gamemode, flight, potion effects). Items are converted with Paper's `ItemStack.deserializeBytes` from the data version of the snapshot's Minecraft version, so the import needs Paper; snapshots from HuskSync 2.x (format 3 and older), from Fabric servers, or from a Minecraft version the importer has no data version for (newer than 1.21.8 unless it is this server's own version) are refused for that player. MongoDB is not supported.

MySQLPlayerDataBridge: inventory, armor, off-hand, ender chest and experience. MPDB's item encoding is its own, so it must be installed on the server running the import; without it, Bukkit's object stream format is tried, which may not match, and players whose items cannot be decoded are reported and skipped rather than imported empty.

## PlaceholderAPI Placeholders

The placeholders start with `ashinv`; `%xinventories_...%`, their name until 1.3, still works.

| Placeholder | Description |
|-------------|-------------|
| `%ashinv_group%` | Player's current inventory group |
| `%ashinv_group_display%` | Current group display name |
| `%ashinv_bypass%` | Whether player has bypass enabled |
| `%ashinv_groups_count%` | Total number of configured groups |
| `%ashinv_item_count%` | Total items in inventory |
| `%ashinv_empty_slots%` | Empty inventory slots |
| `%ashinv_armor_count%` | Equipped armor pieces |
| `%ashinv_version_count%` | Number of saved versions |
| `%ashinv_death_count%` | Number of death records |
| `%ashinv_balance%` | Per-group economy balance |
| `%ashinv_last_save%` | Last save timestamp |
| `%ashinv_locked%` | Whether inventory is locked |
| `%ashinv_lock_reason%` | Lock reason if locked |
| `%ashinv_storage_type%` | Current storage backend type |
| `%ashinv_cache_size%` | Current cache entry count |
| `%ashinv_cache_max%` | Maximum cache size |
| `%ashinv_cache_hit_rate%` | Cache hit rate percentage |
| `%ashinv_version%` | Plugin version |

## Developer API

A plain Java API for other plugins. Coming from xInventories 1.x: [MIGRATING-API.md](MIGRATING-API.md).

```groovy
repositories { maven { url = 'https://repo.pcx.sh/releases' } }
dependencies { compileOnly 'sh.pcx.ashlar:ashlar-inventories-api:2.0.0' }
```

```yaml
# plugin.yml
depend: [Ashlar-Inventories]   # or softdepend
```

```java
AshlarInventoriesApi api = AshlarInventoriesApi.get();

// Whose inventory they carry, from memory, on any thread. Held: do not touch their items now.
Optional<InventoryGroup> group = api.currentGroup(player.getUniqueId());
boolean held = api.isHeld(player.getUniqueId());

// Put them into another group: stores what they carry first. The future completes off the server threads.
api.switchInventory(this, player.getUniqueId(), "minigames").thenAccept(result -> {
    if (!result.holdsGroup()) {
        getLogger().info("Not switched: " + result.status());
    }
});

// A stored inventory. Empty: there is none. A failure: it could not be read, which is not the same.
api.snapshot(uuid, "survival").thenAccept(stored -> stored.ifPresent(s -> count(s.items())));
```

```java
@EventHandler
public void on(InventorySwitchEvent event) {
    if (inFight(event.getPlayer())) {
        event.setCancelled(true);
        event.setCancelReason("in a fight");
    }
}
```

The events are in `sh.pcx.ashlar.inventories.api.event`. Each method's documentation starts with the
threads it may be called on. `api-consumer/` is a small plugin that uses all of it.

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

## Development

### Platform layer and build layout

- `src/main/kotlin` is the code every server runs. It compiles against **spigot-api 26.1.2 and Adventure 4.17.0** (what Paper 1.20.5 ships), so a Paper-only call there does not compile. Component calls such as `sender.sendMessage(component)` or `meta.displayName(component)` resolve to extension functions in `internal/platform/PlatformText.kt` (import them) and go through `ServerPlatform.bridge`.
- `src/paper/kotlin` (the `paper` source set, compiled against paper-api 26.1.2) holds the Paper and Folia implementations (`PaperBridge`, `RegionPlatformScheduler`). Main code never names them; `ServerPlatform` and `PlatformScheduler.create` load them by class name when the server has Paper's API (Folia: its regionised server). Both source sets go into the one jar.
- `ApiCompatibilityTest` reads the compiled main classes and checks every Bukkit/Adventure member they use against Spigot 1.20.6, Paper 1.20.6 and Paper 26.3, including whether a type is an interface on that version (Sound, Attribute and InventoryView changed; see `ApiShapeCompat`).
- Threads: anything that touches a player runs on `plugin.dispatcherFor(player)` / `plugin.scheduler.runForEntity` (their region on Folia, the main thread elsewhere); server-wide work on `plugin.globalDispatcher` / `runGlobal`. See `PlatformScheduler`.

### Tests

How to run the unit tests and the end-to-end suite, the forked test tools they need, and what each
suite covers: [docs/TESTING.md](docs/TESTING.md). `./gradlew e2eClientSmoke` and `e2eClientVisual`
open every menu with the real Minecraft client (the screenshot kit, checked out next to this
repository) and compare it with the approved pictures in `src/test/e2e/client-snapshots/`; they
run locally before a release, not in CI.

## Releasing

1. Work through [docs/RELEASE-CHECKLIST.md](docs/RELEASE-CHECKLIST.md): the suites and tasks to run
   (the end-to-end suites, the GUI fuzzer, the load run, the version matrix, the proxy network)
   and what to check by hand.
2. Bump `version` in `build.gradle`, turn the `[Unreleased]` section of `CHANGELOG.md` into `[x.y.z] - YYYY-MM-DD`, and refresh `spigot-resource.bbcode`.
3. Commit, tag `vx.y.z` and push the tag. The Release workflow builds the jar and creates the GitHub release from that changelog section.
4. Upload the jar to SpigotMC and paste `spigot-update-x.y.z.bbcode` as the update post.

`spigot-resource.bbcode` is the SpigotMC resource page. SpigotMC runs XenForo 1.4, whose BBCode is limited: only `[B] [I] [U] [S] [COLOR] [SIZE] [FONT] [URL] [IMG] [LIST] [LIST=1] [*] [CODE] [QUOTE] [SPOILER] [CENTER] [LEFT] [RIGHT] [INDENT]` render. There are no tables, headings, `[ICODE]`, `[HR]` or Markdown, so section headings are centred coloured text, inline code is `[FONT=Courier New]`, and `[CODE]` blocks go inside `[SPOILER]`s rather than lists.

## FAQ

**Q: Does this work with Spigot and Folia?**
A: Yes. One jar runs on Spigot, Paper and Folia, with the differences listed under [Requirements](#requirements).

**Q: How do I share inventories between servers?**
A: Point every server at the same MySQL, MariaDB or PostgreSQL database and enable `sync` with `mode: REDIS` in config.yml; see [Network Sync](#network-sync). Without Redis sync, two servers sharing a database can overwrite each other's saves. `MYSQL_NOTIFY` and `PLUGIN_MESSAGING` are not implemented, and neither are the `MERGE`/`PROMPT_ADMIN` conflict strategies.

**Q: Can I have different inventories for Creative and Survival in the same world?**
A: Yes! Enable `separate-gamemode-inventories: true` in the group settings.

**Q: How do I exclude certain players from inventory switching?**
A: Give them the `ashlar.inventories.bypass` permission, or `ashlar.inventories.bypass.<groupname>` for specific groups.

**Q: What happens when my database goes down?**
A: Nothing is lost or overwritten: Ashlar Inventories holds inventories as they are and reconnects on its own; see [When storage cannot be reached](#when-storage-cannot-be-reached). `/ashinv status` shows what is going on.

**Q: My players lost their inventory!**
A: Check `/ashinv debug player <name>` for their data. You can also restore from backup with `/ashinv backup restore <id>`.

**Q: How do I match multiple worlds with similar names?**
A: Use regex patterns in groups.yml, e.g., `patterns: ["skyblock_.*"]` matches skyblock_1, skyblock_2, etc.

**Q: Can I edit player inventories through the GUI?**
A: Yes! Use `/ashinv gui`, navigate to Player Management, select a player, and you can view and manage their inventories for each group.

**Q: How do I recover a player's inventory after death?**
A: Use `/ashinv deaths <player>` to see recent deaths, then `/ashinv deaths <player> restore <id>` to restore.

**Q: Can I have different balances per inventory group?**
A: Yes, with Vault installed: `economy.separate-by-group` is on by default. Ashlar Inventories then registers itself as the server's Vault economy, and each group's balance starts at 0.

**Q: How do I import data from PerWorldInventory?**
A: Run `/ashinv import detect` to check for compatible plugins, then `/ashinv import pwi` to start the import.

**Q: How do I set up conditional groups?**
A: In groups.yml, add a `conditions` section with permission, schedule, cron, or placeholder requirements. Conditions are checked when a player joins and when they change worlds. A player whose conditions change while they stay in one world (a permission granted, a schedule starting) is moved on their next world change or rejoin, or within `group-checks.condition-recheck-seconds` when that is set (see [Region groups and live checks](#region-groups-and-live-checks)).

## Update notices and the PCX service

Ashlar Inventories asks the PCX service (api.pcx.sh) what is new for Ashlar Inventories once at start-up and
then every six hours. The question is a plain request for Ashlar Inventories' public record: nothing about
your server is sent, nothing is downloaded or installed on its own, and the plugin works the same
when the service is slow, down or blocked. What the answer says goes to the console, and players
with `ashlar.inventories.notify` are told when they join:

- a newer release, with its download link;
- announcements from the author, each shown once (a critical one on every start);
- a warning when this Minecraft version needs a newer Ashlar Inventories, or when the running version has
  a known problem.

Three commands use the service only when an admin runs them:

- `/ashinv changelog` lists the recent releases.
- `/ashinv language download <code>` saves a translation as `lang/<code>.yml` (the code in lower
  case with an underscore: `pt-BR` gives `lang/pt_br.yml`) after checking it against its
  checksum. Another file for the same language (`lang/pt-br.yml`) is removed, even when the
  file itself is already up to date, and the command says so. A file you edited, including one
  under another spelling of the code, is kept as a backup first. To use it, set `language` to
  that code (or turn on `per-player-language`) and run `/ashinv reload`.
- `/ashinv report [notes]` prepares an error report: the plugin's last error, config.yml with
  passwords, addresses and links stripped, and your notes. It shows a summary and writes every line
  to `report-preview.txt`; nothing is sent until you run `/ashinv report confirm` within five minutes.
  You get a private link to the report, which is kept for 30 days.

Each part has its own switch under `service:` in config.yml (`updates`, `announcements`,
`compatibility`, `changelog`, `languages`, `reports`), and `service.enabled: false` stops every
request to the service. `/ashinv reload` applies the switches at once; switching `updates`,
`announcements` or `compatibility` on asks the service right away. A command whose part is
switched off is left out of help and tab completion, and when typed it names the setting to turn
on (`service.enabled` or its own switch); a player without its permission is refused as usual.
Announcements already shown are listed in `announcements-shown.txt`.

## Metrics

Ashlar Inventories uses bStats to collect anonymous usage statistics (server count, versions and so on).
No personal or server-identifying data is collected. To opt out, set `enabled: false` in
`plugins/bStats/config.yml`.

## Support

Found a bug or want a feature? [Open an issue](https://github.com/pcxgg/xinventories/issues).

Ashlar Inventories is free and open source. If it is useful on your server, a donation helps keep it
maintained.

<p align="center">
  <a href="https://donate.pcx.sh"><img src="https://raw.githubusercontent.com/pcxgg/branding/main/xinventories/branding/DONATE.png" alt="Support development: donate with PayPal" width="300"></a>
</p>

## Also from PCX

Running a Discord for your server? [Kovu](https://kovu.gg) is our Discord bot and web dashboard for running communities.

## License

MIT; see [LICENSE](LICENSE).
