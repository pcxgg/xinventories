# Changelog

All notable changes to Ashlar Inventories (xInventories until 1.3) will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [2.0.0] - Unreleased

### Changed
- **xInventories is now Ashlar Inventories** - The jar and folder are `Ashlar-Inventories`, the command is `/ashinv`, permissions are `ashlar.inventories.*` and placeholders `%ashinv_...%`. `/xinventories`, `/xinv`, `/xi`, every `xinventories.*` permission, the `%xinventories_...%` placeholders and the LuckPerms context `xinventories:group` keep working until version 3. Database tables, Redis keys and the Velocity companion keep their names.
- **The xInventories folder is taken over** - The first start copies `plugins/xInventories/` to `plugins/Ashlar-Inventories/` and compares every file; the old folder is only read. An interrupted copy is made again, and a copy that cannot be completed stops the plugin instead of starting with empty inventories. The plugin does not start beside the old jar.
- **config.yml layout 5** - One connection pool, `ssl` for `use-ssl`, and settings that did nothing are gone. Every earlier layout is migrated with the owner's values and comments; the old file stays as a `.bak`.
- **Messages in `lang/`** - Texts an owner changed in `messages.yml` and `messages_<code>.yml` are taken over into `lang/<code>.yml`; everything else follows the plugin's own wording from now on.
- **`/ashinv help`** - Help lists the subcommands the reader may run, by page. `/ashinv mortar` has the pages about the plugin itself.
- **A config.yml that cannot be read and has no last-good copy** - The plugin stays enabled without running, and its command says why, instead of disabling itself.

### Fixed
- **Saving to a database on Spigot 26.3** - Failed because that server's SnakeYAML no longer has the Base64 class the item text used. The text is written with Java's own Base64 now and is the same, letter by letter.

## [1.3.1] - Unreleased

### Security
- **The database server's certificate was not checked** - `use-ssl: true` encrypted the connection to MySQL, MariaDB or PostgreSQL but did not check the server's certificate (MySQL `sslMode=REQUIRED`, MariaDB `sslMode=trust`, PostgreSQL `sslmode=require`), so a machine able to intercept traffic between the game server and a remote database could pose as the database and read the password and the data. New `ssl-verify` beside every `use-ssl` (`storage.mysql`, `storage.postgresql`, `import-sources.husksync`, `import-sources.mpdb`), on by default: the certificate is checked against the authorities Java trusts and its name against `host` (MySQL `sslMode=VERIFY_IDENTITY`, MariaDB and PostgreSQL `verify-full`). A self-signed certificate is trusted by naming its file in `properties`: MariaDB `serverSslCert=/path/to/ca.pem`, PostgreSQL `sslrootcert=/path/to/ca.pem`, MySQL `trustCertificateKeyStoreUrl=file:/path/to/trust.p12` with `trustCertificateKeyStoreType` and `trustCertificateKeyStorePassword`. `ssl-verify: false` encrypts without checking, as before. Config version 4 keeps existing servers connecting: a section with `use-ssl: true` gets `ssl-verify: false` written, with a one-time console warning that explains the risk and how to turn the check on; a section with TLS off gets `ssl-verify: true`. An upgrade never switches the check on for a server that had TLS on, whatever its config looks like: `use-ssl` is read with the same parser as the storage settings (so `yes`, `on`, `True` count, a quoted `"true"` is TLS off for both), flow-style sections are migrated too, and a config.yml that cannot be rewritten, or a start from `config.last-good.yml` (still the old version), reads a missing `ssl-verify` as `false` where `use-ssl` is on, with a console warning. A connection refused because the certificate does not verify says so in the console in plain words (what failed, `ssl-verify`, the trust-store property for the driver, the docs), followed by the driver's own text. Tested with a self-signed certificate against MariaDB 10.11 and MySQL 8.4 (MariaDB's driver and MySQL's) and PostgreSQL 17 (`verify-full` with Java's authorities, and with `sslrootcert`): refused when verifying without the authority, and under another name for the server; accepted with the authority in `properties`; accepted with `ssl-verify: false`.

### Changed
- **Inventory saves and loads are not audited by default** - `audit.log-saves` is now off by default: on a busy server every join, quit and world or gamemode change would be an entry, most of the log. Staff edits, restores, bulk operations, clears, locks and unlocks, template applications and group changes are logged as before while `audit.enabled` is on. Config version 3 writes `log-saves: false` into a config.yml that does not have the key. A config.yml from an earlier version usually has `log-saves: true`, the old default, which did nothing until now; it is kept, so such a server now logs every save and load. Set it to `false` to log staff actions only.

### Fixed
- **Balances were never written to storage** - A balance set or changed (`/xinv balance set`, Vault deposits and withdrawals, transfers) lived in memory only: nothing wrote the changed balances, and the shutdown that would have written them was never called, so they were gone after a restart, for offline and online players alike. Changes are now written a second after they are made (several changes in that second in one write), and what is still waiting is written at shutdown, before storage closes. An online player's inventory saves also wrote their record without its balance; a save now carries the group's balance (the one in memory, else the one the record had). Tested with a restart on YAML and SQLite storage. On a network a server kept a balance in memory after the player left, so after they changed it on another server it answered (Vault, `/xinv balance`) and would have saved the older one: a balance another server wrote is now read again (when network sync reports the other server's save, after a Redis outage, and when the player joins), a change made here and not written yet is kept, and an inventory save writes the balance as it is in storage then. Tested with two servers over one database (NetworkBalanceTest) and in the proxy specs.
- **Saves, loads, clears, locks and more were not in the audit log** - `audit.log-saves` and `audit.log-views` had no effect, and only staff edits, death and version restores from the menus and bulk operations were logged. Now also logged: inventory saves and loads (`audit.log-saves`, off by default, see Changed), group changes, clears (clear-on-death, data expiration, a plugin through the API), locks and unlocks (also a lock that ran out), template applications (commands, menus, group entry), version and death restores by command, and staff views of an inventory (`audit.log-views`, off by default).
- **Menu buttons showed the game's own tooltip lines** - A button made from a tool, weapon, armor or potion showed lines such as "When in Main Hand: 2 Attack Damage" under its text (the audit log entries). Every menu button now hides what the game adds by itself (attributes, enchantments, potion effects, dye and the like) on every supported version; a player's own items in inventory views keep their real tooltip.
- **Internal names in menus** - Menus showed code names: audit actions ("ADMIN_EDIT"), "SYSTEM" and "CONSOLE" as actor, gamemodes ("SURVIVAL"), lock scopes ("ALL"), shared slot modes ("SHARED (LOCK)"), restriction modes and actions ("BLACKLIST", "MOVE_TO_VAULT"), the merge strategy, materials ("STONE_BRICKS x64", "ELYTRA", "Restricted item: ENDER_PEARL") and potion effects. They now show words from the messages files in all four languages, and Minecraft's own names for items and effects (in the viewer's language on Paper). A lock from the console reads "Locked by: Console or a plugin".
- **Dates without a time zone or in one fixed order** - Menus wrote dates as "12/09 22:33:37" (audit log) or "2026-12-09 22:37" without a zone. Every menu date is now written in the order of the messages' language (`history-date-time`: "2026-12-09 22:33:37 CET" in English, "09.12.2026 22:33:37 CET" in German) with the server's time zone named. A schedule condition shows its own zone.
- **Titles cut off or running past the menu** - "Death Preview: 2026-12-09 22:28:3" was cut off and "Import Wizard - Step 1: Detect Sources" ran past the menu's edge, and several German, Spanish and French titles were too long. Titles were shortened to fit ("Death: ...", "Version: ...", "Import 1/6: ..."); the audit log's title no longer grows with its filters (the filter buttons show them).
- **Menus looked different from each other** - Titles were in seven colours (light green and light purple hard to read on the grey background); they are all dark aqua now, dark red for a confirmation that deletes or clears. Filler panes were grey, black, white, blue or purple; the frame of every menu is now the same grey and an empty slot of an inventory light grey. Page indicators read "Page 1/3" in some menus and "Page 1 of 3" in others, in four colours; all read "Page 1 of 3" in white. Shouted words in item text ("CONFLICT", "* CHANGED *", "BLOCKED", "ON"/"OFF", "ENABLED") are written normally. Tooltip headings drawn with ASCII rules ("------- Search Result -------", "--- Confiscation Info ---", "--- Comparison ---") are plain headings.
- **Empty lists without an explanation** - The audit log, the lock manager and the confiscation vault showed an empty grid when there was nothing to list. They now say so and how to get entries (for the audit log, also when audit logging is off).
- **Buttons that looked like the close button** - The group editor's Item Restrictions button, the statistics' sync status when sync is off and the import wizard's "No Sources Found" used the barrier, the close button's icon; they use other items now. The vault's Back button only closed the menu next to its Close button; it is gone. The audit log's Back button did nothing; it goes back to the statistics dashboard. The backup manager's Cleanup button only said that cleanup is automatic; it is an information item now and says how many backups are kept.
- **Tooltip layout** - Blank lines doubled or at the top of a tooltip (inventory editor "View only", search results, the template list, a player's group without data), "Default group" run into the click hints (group list and browser), slots counted from 0 ("Slot 0", "Inventory slot 5" for the sixth slot; now from 1), the template list repeating the name as "ID", a "Players: Unknown" line on every backup (backups now record how many players they hold; older ones leave the line out), the import wizard's spyglass saying "Detecting..." after detection and listing three of the five supported plugins. Long tooltip lines in German, Spanish and French are wrapped.

## [1.3.0] - 2026-12-09

### Added
- **Folia support** - `folia-supported: true`. A platform scheduler (global, region by location, per entity, async) uses Folia's region schedulers on Folia and the Bukkit scheduler on Paper and Spigot. Everything that reads or changes a player runs on the thread that owns them: inventory loads, switches and saves and their events, listener work, `/xinv` subcommands (on the sender's thread), menu actions (on the viewer's thread), template, version and death-inventory restores. Teleports to a death location are asynchronous. The plugin coroutine scope runs on the global region. Folia never fires `PlayerChangedWorldEvent`, so there a per-player task checks the player's world every tick and starts the switch itself. The expiry job's exemption check, the admin menus that load from storage, player details' Force Load and Force Save, and inventory locks also read and fire on the owning thread. On Folia 26.3 build 30 the smoke specs (the plugin enables, a world change separates inventories both ways, a relog restores them), the menu map, the inventory editor, the GUI fuzzer and a 25-bot load run have run, and the smoke specs on Folia 1.20.6 to 26.2; nothing else has run on Folia.
- **Startup platform report** - The log names the platform (Spigot, Paper or Folia) and warns about what works differently there.
- **MariaDB and PostgreSQL storage** - `storage.type: mariadb` (with the `mysql` settings) and `postgresql` (new `storage.postgresql` section). Their drivers (MariaDB Connector/J 4.0.0, PostgreSQL JDBC 42.7.15) are downloaded on first use into `plugins/xInventories/libraries/`, checked against SHA-256 checksums, and loaded in a class loader of their own. `/xinv convert` takes both. Tested against MariaDB 10.11 (and MySQL's driver against MariaDB 10.11), and against PostgreSQL 17 with the PostgreSQL JDBC 42.7.14 these drivers replaced; not against a MySQL server.
- **Table prefix** - `storage.table-prefix` (default `xinventories_`, the existing names) for every SQL backend, so several servers can share a database.
- **Paper's byte item format** - `storage.item-format: paper-bytes` stores items with `ItemStack.serializeAsBytes`, gzip-compressed; the server upgrades them itself after Minecraft updates. Off by default (`bukkit`). Every record now carries its item format and a record layout version (`format-version: 2`); both formats are read side by side. After the setting changes, stored player records are converted once at the next start after a backup (`storage.migrate-item-format`), each only if it was read completely and not saved meanwhile. `/xinv itemformat [status|verify|migrate [format]]` (permission `xinventories.command.itemformat`) shows, checks and converts. On Spigot the setting falls back to `bukkit`; records in Paper's format fail to load there and are left untouched.
- **Per-group last location** - `save-location` remembers where a player was in a group (on saves, quit, and where they left it by teleport or portal); `restore-location: never|at-spawn|always` puts them back on a world change into the group. It never undoes the teleport that caused the switch: `at-spawn` only replaces an arrival at the world's spawn, and nothing is restored on join, gamemode change or respawn. Unsafe locations are skipped. `/xinv return [group]` (permission `xinventories.command.return`, op by default) teleports back to a group's last location. The last location is the one saved most recently in the group, whichever gamemode slot holds it, so it is found after another group enforced a different gamemode.
- **Per-group respawn point** - `save-respawn-point` keeps a bed/anchor point per group (restored as a forced point) and keeps respawns inside the player's group.
- **Enforced gamemode on entry** - `enforce-gamemode` loads that gamemode's slot on join and on switching into the group and sets the gamemode, after the inventory being left was saved; `xinventories.gamemode.bypass` exempts a player.
- **Network handoff with record versions** - Network sync (Redis) now hands a player over with the version of every record the previous server wrote: after writing their pending saves and before releasing the lock, a server stores a handoff record in Redis (`xinventories:handoff:<uuid>`, 30 minutes), and the next server makes its loads wait for those versions, re-reading a record that comes back older (a stale cache entry, a lagging read) for up to `transfer-lock.timeout-seconds` and failing the load rather than applying older data. A handoff record that cannot be stored keeps the lock and is retried. Run across two real servers once (a Paper and a Folia backend behind Velocity, MariaDB and Redis: a player switching servers keeps their inventory both ways); nothing more.
- **Velocity companion** - An optional proxy plugin (`xInventories-Velocity.jar`, `velocity-companion/`) announces server switches on channel `xinventories:handoff`. With `sync.proxy-companion: true` the server a player leaves saves and writes them as the switch starts, and a server warns when players switch to it while sync is off. The plugin works the same without it. Run on Velocity 4.3.1 and 3.4.0 in front of a Paper and a Folia backend.
- **HuskSync and MySQLPlayerDataBridge importers** - `husksync` reads HuskSync 3.0-4.1 snapshots (formats 4 and 5) from its MySQL, MariaDB or PostgreSQL database (`import-sources.husksync`, or HuskSync's own config), including Snappy-compressed ones, and converts their SNBT items through Paper. `mpdb` reads MySQLPlayerDataBridge (up to 4.9.2) tables (`import-sources.mpdb`) and decodes items through MPDB itself when it is installed. Neither was run against real data; both are tested against databases built to the documented layouts.
- **WorldGuard region groups** - A group can list WorldGuard `regions` (`id` or `world:id`); a player standing in one is in that group before conditional and world groups. Crossing a border switches through the guarded switch once the new side has held for `group-checks.region-debounce-ticks`. WorldGuard is a soft dependency. Unit-tested with a stand-in, not run with WorldGuard.
- **Live condition checks** - `group-checks.condition-recheck-seconds` (off by default) rechecks every online player's conditional groups on a timer and switches them when the result changed.
- **Player self-service** - `/xinv mine view <group>` shows a player's own stored inventory in another group in a read-only menu; `/xinv mine death` gives back what they dropped at their last death and nobody picked up, in the group they died in, with a time limit, cooldown and optional Vault cost. Dropped stacks are marked so a restore never duplicates what was picked up. A pickup counts only when no plugin cancelled it, and the mark comes off a stack held by a player, a mob or a hopper, so a stack a mob picked up is not deleted after the restore. Off by default (`self-service`), permissions `xinventories.command.mine` and `.mine.death` (default false).
- **Discord webhooks** - `webhooks` (off by default) posts audit entries (by action; destructive ones by default) and anti-dupe detections (by minimum severity) with templates, on a background thread, rate-limited to `max-per-minute`.
- **Per-player language** - `language` picks messages.yml or a `messages_<code>.yml` (one file per language: when `messages_pt-br.yml` and `messages_pt_br.yml` both exist, `messages_pt_br.yml` is read, and of two other spellings the first by name; the console names the file not read); `per-player-language` (off by default) uses each player's client language, falling back to `language` and then English. German, Spanish and French ship with the plugin; they are machine-drafted (marked in their header and the README).
- **More saved state** - `save-absorption`, `save-held-slot`, `save-freeze-ticks`, `save-attributes` (base values, plus plugin-added modifiers on 1.21+) and `save-persistent-data` with `persistent-data-namespaces` allow/deny lists, each per group and off by default. Fire ticks and air were already saved.
- **Update notices and the PCX service** - xInventories now asks the PCX service (api.pcx.sh) what is new at start-up and every six hours, off the main thread, without sending anything about the server. Admins see a newer release, the author's announcements and warnings about an unsupported Minecraft version or a known problem with the running version, in the console and on join (permission `xinventories.notify`). New commands: `/xinv changelog` (`xinventories.changelog`), `/xinv language download <code>` (`xinventories.language`; saves a checksum-checked `messages_<code>.yml` with the code in lower case and an underscore (`pt-BR` gives `messages_pt_br.yml`), removing another file for the same language even when the file is already up to date, and keeping an edited copy, also one under another spelling of the code, as a backup) and `/xinv report [notes]` / `/xinv report confirm` (`xinventories.report`; the last error and config.yml with passwords, addresses and links stripped, shown first and sent only on confirm). Each part has a switch under `service:` in config.yml, applied at once by `/xinv reload` (a check switched on asks right away); a command whose switch is off is left out of help and tab completion and names the switch to turn on when typed; a config without the section has everything on. The plugin behaves the same when the service cannot be reached.
- **Keeps running when the database is down** - xInventories always finishes starting, also when storage cannot be reached, and keeps running when the connection is lost later. Until it is back, players keep what they carry: nothing is loaded over it, a player who joins meanwhile has nothing saved for them, and world, gamemode, region and condition changes do not switch inventories. Players are told why, and so are admins. Saves of players who were loaded wait in `pending-writes.bin`. The connection is tried again in the background, 5 seconds after the failure and then twice as long each time up to once a minute, and `/xinv reload` applies corrected storage settings at once. Once storage answers, the waiting saves are written and every online player is brought up to date once, without a restart: held switches are made, and a player who joined during the outage keeps what they carry now (their changes meanwhile included) when their stored inventory is still the one they arrived with, or gets the stored one, as on any join, when it changed meanwhile. A player who left before storage came back is checked the same way at their next join, also after a restart (`outage-arrivals.yml`). Tested on Paper 26.3 with MySQL settings pointing at a closed port and a reload to SQLite, and with a real MariaDB going away while a player was online and coming back (the switch held, then made, nothing lost or doubled).
- **`/xinv status`** - Whether storage can be reached; while it cannot, since when, how many attempts, when the next one is due and the last error, plus the saves waiting for storage and the online players not loaded yet. Permission `xinventories.command.status` (op).

### Fixed
- **A Redis outage cut a server off from network sync until it restarted** - When Redis went away, the subscription to the sync channel ended with an error and was never made again: after Redis was back the server heard nothing from the others (no cache invalidations, heartbeats or lock hand-overs). Meanwhile every Redis call logged an error with a stack trace, and the lock refresh took the failed calls for another server having taken a player's lock (a false "saves from both servers may now overwrite each other" and the lock forgotten). The subscription is now made again by itself (after 1 s, doubling up to 10 s); the outage and the recovery are each reported once; on recovery a server drops its cached inventories that are already written (the invalidations sent meanwhile were missed, unwritten saves stay); a lock refresh without an answer keeps the lock. Players are still only loaded under their network lock, so during the outage a switch to another server is refused (the player stays where they were, with what they had) and the console says Redis is the reason. Found and checked on the e2e network: Velocity, a Paper and a Folia backend, MariaDB, and a Redis stopped and started again.
- **A server stopping while a player switched away could strand them** - The disable closed Redis while that player's quit was still writing their save: the quit could not store its handoff record ("not connected to Redis"), kept their network lock for a retry, and the disable cancelled the retry, so the server they switched to waited for the lock and could turn them away. The disable could also hang (over 40 s once on the e2e network) when a switch in flight waited for a task on the main thread, which a stopping server never runs. The disable now first waits, up to 10 s, for every join, switch and quit in flight, running the tasks still queued for the main thread while it waits; then saves the players still online; then, for every player whose lock the server holds, writes their saves, stores the handoff record and releases the lock; and only then closes Redis and storage. A lock is released even when the saves cannot be written (they are kept for the next start) or the record cannot be stored while Redis answers; only while Redis cannot be reached is it left to expire, and the console says so. A wait that runs out names the players and logs where the plugin's threads stand. The server taking a player over takes a lock at once from a server that announced its stop after taking it, and a join waits for a lock two seconds longer than the lock lives, so the lock of a server that crashed has always expired by then.
- **Version and death previews changed their title while open** - A preview was titled with the age of the version or death ("Preview: just now"), which became "1 minute ago" while it was open, and every version of the same minute had the same title. It now shows when the version or death was taken ("Preview: 2026-12-09 10:15:00"), as the entry's lore does. Found by the GUI fuzzer, which could not reopen a preview by its title after a minute.
- **A failure while network sync started disabled the whole plugin** - A `LinkageError` (a missing or mismatched Redis class) or any other error from the sync start-up reached the plugin's enable. Now only sync is off, with a console message saying why and that the rest runs normally.
- **The first world change of a database outage waited 30 seconds** - A load waiting for a pool connection after the database went away held the player for the pool's `connection-timeout` (30 s in the bundled config) before protected mode took over. A load that has not answered within a second now has storage checked (the MySQL, MariaDB and PostgreSQL health check waits at most 5 s for a connection), and gives up as soon as storage is marked lost: the switch is held within seconds (5 to 7 s on the e2e MariaDB). A read given up on that fails later is no longer reported as an unreadable record.
- **Menu filler panes showed their item name on Spigot** - An empty item name was written as `""`, which Spigot takes as no name, so every filler pane showed "Gray Stained Glass Pane" (and the other colours) where Paper and Folia show nothing. Found by comparing the menu crawler's maps of the three platforms.
- **`storage.type: mysql` never connected on a real server** - Spigot, Paper and Folia ship MySQL's driver, but it was looked up through `DriverManager`, which does not hand it to the plugin ("Failed to get driver instance" on Paper, Folia and Spigot 26.3 and 1.21.4). The driver class is now named explicitly (`com.mysql.cj.jdbc.Driver`, then MariaDB's, then Connector/J 5's) and loaded through the plugin's class loader; a server with none of them gets one message saying to use `storage.type: mariadb`, and the plugin stays in protected mode. Checked against MariaDB 10.11 on Paper 26.3, Folia 26.3, Spigot 26.3, Paper 1.21.4 and Spigot 1.21.4.
- **`XInventoriesBootstrap.getInstance()` always threw** - It is now set while the plugin is enabled.
- **Commands stopped answering after the plugin was disabled and enabled again** - The coroutine scope cancelled on disable was never replaced.
- **Parent groups were ignored at runtime** - A group's `parent` only showed up in the group menus: switching, loading, saving, death, templates, restores and the economy read the group's own settings, so a child group never inherited anything (including the new player state settings). A group with a `parent` now runs with every setting it does not set itself taken from its parent chain; groups without a parent are unchanged. Writing groups.yml keeps only the settings a group sets itself, a settings change made through the API or a menu becomes the group's own, and `/xinv reload` re-reads inherited settings.
- **Saves dropped state they could not capture** - A save started from a fresh capture of the player, so per-record extra state (and keys written by newer versions) was lost. Saves now start from the record the player holds.
- **Spigot support did not work** - Messages, menu titles and item names went through Paper-only Adventure methods, Adventure itself is not on Spigot, and `InventorySaveEvent` used a constructor Spigot does not allow, so commands, menus and saves failed on Spigot. Shared code now compiles against spigot-api and reaches Paper-only API through a platform bridge (legacy colour text on Spigot, so chat loses click and hover actions); the loader downloads Adventure 4.17.0 (SHA-256 checked) when the server has none. Importing MyWorlds player files needs Paper and is refused with that reason on Spigot; Multiverse-Inventories items in Paper's byte format are skipped there with a warning. On Spigot 26.3 (BuildTools build 4665) the same as on Folia, without the inventory search's material menu, which the test bots cannot read on Spigot; the smoke specs on Spigot 1.20.6 to 26.2 (there is no Spigot 1.20.5).
- **Menus and some features failed on 1.20.5/1.20.6** - Code compiled against the 26.x API called `InventoryView`, `Sound` and `Attribute` as interfaces, which they are not on 1.20.x (IncompatibleClassChangeError): every menu click, the switch sound, menu sounds, max-health detection, the attribute NBT filter and the shared-slot drag check. These now work on both shapes, and a unit test checks the compiled classes against the 1.20.6 and 26.3 APIs.
- **Network sync never worked on a real server** - With `sync.enabled: true` the plugin disabled itself at start: Jedis 8 needs `redis-authx-core`, which the loader did not download (`NoClassDefFoundError: redis/clients/authentication/core/Token`). It is now downloaded (0.2.0, SHA-256 checked) with the other libraries, and a unit test fails when a library the loader downloads needs another one it does not. Behind that, the subscriber of the sync channel called itself instead of its handler, so the first sync message overflowed the stack and ended the subscription: no lock hand-over, cache invalidation or other sync message ever arrived. Both found by the new end-to-end network (Velocity with the companion, a Paper and a Folia backend, MariaDB and Redis).
- **A world change in the first seconds of a database outage could report the inventory as unreadable** - A load that waited for a pool connection (up to `connection-timeout`, 30 s by default) after the database went away failed after the health check had already noticed the loss; that failure was then treated as an unreadable record ("could not be read ... Staff have been notified", and an admin alert naming the record) instead of holding the switch until storage is back. It is now treated as the outage it is.
- **"SLF4J(W): No SLF4J providers were found" at ERROR on every server using a database or Redis** - HikariCP and Jedis log through SLF4J, which had no provider in the plugin's own class loader: SLF4J printed three warnings on standard error (the server logs those at ERROR) the first time a connection was made, and everything the libraries logged was dropped. xInventories now provides one: the libraries' warnings and errors go to the console as warnings under `[xInventories]` (without a stack trace; the plugin reports a failed connection itself), the rest only with `debug: true`.
- **"Initializing Legacy Material Support ... this is a bug!" in the console** - The inventory search's material menu, the tab completion of `/xinv gui search material` and `/xinv restrict`, the statistics save and restore and the statistics reset asked every material, the pre-1.13 `LEGACY_` ones included, whether it is an item or a block, and the search menu offered legacy materials as items; that made the server load its legacy material support and print the warning. The legacy materials are now left out everywhere materials are listed.
- **A misleading console line on world changes into gamemode-separated groups** - Looking up a player's last location in a group that keeps one inventory per gamemode went through the fallback for old data of groups that keep one inventory, so the console said "Group '<group>' keeps one inventory for all gamemodes but <uuid> only has data saved per gamemode" about a group that does the opposite, and the record found was marked as a combined one. The newest record of such a group is now read as what it is, without that line, and keeps the slot it was saved in; the line remains for the old data it describes.
- **Death-inventory and version restores reported success for players who had left** - They now apply on the player's thread, wait for it, and fail when the player is gone. Template application no longer blocks a worker thread waiting for the main thread.
- **Flight state was never restored from MySQL** - `is_flying` and `allow_flight` came back from the MySQL driver as booleans and were then compared with `1`, so they always read as false.
- **Groups with `separate-gamemode-inventories: false` never loaded their data** - Saves went to `<group>_SURVIVAL.yml` (a `SURVIVAL` row on SQL) while loads read the combined slot `<group>_DEFAULT.yml` (an unordered `SELECT` on SQL), and the cache keys differed the same way, so a player entering such a group always started empty and the next save replaced what they had. Saves, loads, deletes and the cache now use one slot per (group, gamemode): the gamemode for gamemode-separated groups, `DEFAULT` otherwise (the global `features.separate-gamemode-inventories` switch included). SQL keeps the real gamemode in a new `actual_gamemode` column, added by migration. Data written by older versions is found: when the combined slot is empty, the most recently saved per-gamemode entry of the group is used (ties: SURVIVAL, CREATIVE, ADVENTURE, SPECTATOR) and the next save writes the combined slot; the old entries are left in place. YAML deletes and existence checks no longer hit groups whose names merely start with the same text (`creative` vs `creative_plots`).
- **Unreadable data was treated as "no data" and then overwritten** - A record that could not be read (corrupt or truncated YAML, an inventory column that is not valid Base64, a database error) came back as "no data": the player got an empty inventory and the next save replaced the record. Loads now tell "missing" from "unreadable". When a player's inventory cannot be read, nothing is applied to them and nothing is saved over the record: on join they keep what they have and nothing is saved for them until they rejoin; a world switch does not happen (they keep the current group's inventory and stay in that group); a gamemode switch keeps the current inventory. The player is told, admins are notified, the console logs it at SEVERE, and a corrupt record is copied to `data/quarantine/<uuid>/`. A switch also stops when the current inventory could not be saved.
- **Other writers saved over unreadable records** - Vault balances per group, bulk template apply and stat reset, JSON import (even with `--overwrite`) and inventory merges read a record that could not be read as "no record" and wrote a new or merged one over it. They now skip that record and report it (a balance stays pending and is retried at the next save). Storage conversion (`/xinv convert`), backups and the item format scan read every record strictly and name the records they could not read instead of leaving them out silently (YAML read a corrupt file as empty; SQL skipped unreadable rows).
- **One unreadable item dropped its whole section** - YAML inventories are read item by item, and the binary (SQL) format no longer stops at an entry that is not an item. An unreadable item (an unknown material, broken meta) is left out and the rest is loaded; the player and admins are told how many items were left out, and the original record is copied to `data/quarantine/` before the next save can drop those items for good. When that copy cannot be written, the record is treated as unreadable instead. Saves fail instead of storing an empty inventory when an item cannot be serialized, and YAML files are written through a temporary file and an atomic rename, so a crash mid-write cannot truncate them.
- **Switches were not ordered, and items could move mid-switch** - A world change started a tick after the event and the switch suspended on storage before applying, so a quick there-and-back trip (or a gamemode change) could run in between and save one group's inventory as another's, and the player could drop, click, pick up or use items in that window. Each player's join load, world and gamemode switches, loads and saves now run one at a time in the order they started, and while one is running or queued the player cannot drop, pick up, click or drag items, swap hands, interact, eat, place blocks or use buckets. World and gamemode switches start inside their events; `performance.save-delay-ticks` is no longer used. A switch starts from the group whose inventory the player actually holds. A quit before the join load finished saves nothing, and a join load that finishes after the player left no longer re-adds them. A death while a switch or join load is in flight keeps the inventory and experience and drops nothing (no death-recovery record, no clear-on-death): the switch had already captured those items for the group being left, so drops would have duplicated them.
- **Shared slots and enforced items were wiped on a switch** - The loaded inventory was applied by a task that ran after the shared slots had been restored (and, on join, after the enforced shared-slot items and templates were applied), and its `clear()` removed them again. Inventories are now applied on the player's thread before anything is put on top. Gamemode switches keep shared slots out of the per-gamemode inventories as well.
- **Inventories saved under the wrong gamemode** - A save was tagged with the player's gamemode at the moment of saving. When the gamemode changed while a switch was in flight, the old inventory was saved into the new gamemode's slot and overwrote it. Each save now goes to the slot the inventory was loaded from.
- **Anti-dupe detection was never called** - The `anti-dupe` settings had no effect. Every group switch is now checked for rapid switching and for a group's stored inventory holding far more items on re-entry than the player left it with; detections are logged, sent to admins and fired as `DupeDetectionEvent`, and `freeze-on-detection` blocks the player's item moves until they log out. Anti-dupe is on by default (`anti-dupe.enabled: true`, `sensitivity: MEDIUM`, `min-switch-interval-ms: 500`, `notify-admins: true`, `log-detections: true`, `freeze-on-detection: false`), so these notices now appear on existing servers. Only switches caused by the player's own movement (world changes, region borders) count as rapid; switches by commands, the API or plugins do not, and a stored inventory changed by staff (editor, bulk operations, imports, merges) is not compared on the player's return.
- **Network sync (Redis) could let two servers save the same player** - The per-player Redis lock lived 10 s (`transfer-lock.timeout-seconds`) and was never refreshed, so it expired under every player online longer than that. It is now refreshed at a third of its lifetime for as long as the player is on the server. A join whose lock another server still held went ahead anyway; now nothing is loaded or saved and the player is disconnected with a message to rejoin. The lock was released on quit while the quit save could still be waiting in the write-behind cache, so the next server could load the older copy; the player's pending saves are now written first, and if that fails the lock is kept and the write retried. Shutdown writes pending saves before releasing all locks. A data update from another server dropped the wrong cache key for gamemode-separated groups (stale entries stayed) and could drop saves not written yet; it now drops every slot of the group and keeps unwritten saves. A save made while the write-behind flush was writing could be marked written without being written.
- **Redis calls on the main thread** - Lock acquire/release (including the up-to-10 s wait on join), broadcasts and `/xinv sync` lock lookups ran Jedis on the server thread. They run on an IO thread now.
- **Unimplemented sync options looked active** - `sync.mode: PLUGIN_MESSAGING` and `MYSQL_NOTIFY` only logged "not yet implemented" and left sync half-configured; they now log an error and sync stays off. `sync.conflicts.strategy` values other than `LAST_WRITE_WINS` (and `merge-rules`) were parsed and ignored; they now log a warning. `config.yml` and the README say what is implemented.
- **SQLite: concurrent access to one connection** - All SQLite storage calls shared one JDBC connection from any IO thread, and a batch save (the write-behind flush) turned autocommit off for its transaction, so a save running at the same time could land inside that transaction, or fail. Calls now run one at a time on that connection. The database also uses WAL journaling and a 5 s busy timeout.
- **Max health crept up** - The saved max health was the attribute's current value, modifiers included (Health Boost, armor, other plugins), and was restored as the base value, so each save and restore added the modifiers again. The base value is saved now.
- **Conditional groups were never used for switching** - Joins and world changes picked the group by world alone, so groups with `conditions` (permission, schedule, cron, placeholder) only showed up in `/xinv` lookups and GUIs. Joins and world changes now resolve the group with the player's conditions. Conditions are not re-checked while a player stays in one world.
- **Global `features.clear-on-death` did nothing** - It only took effect in groups that also set `clear-on-death` themselves. It now applies to every group, and the group checked and cleared is the one whose inventory the player holds.
- **MySQL: TLS could not be turned on, and long names were rejected** - `useSSL=false` was hard-coded in the JDBC URL. New `storage.mysql.use-ssl` (off by default, as before; on means `sslMode=REQUIRED`) and `storage.mysql.properties` (extra JDBC parameters, which override the plugin's own). `player_name` was `VARCHAR(16)`, too short for Floodgate (Bedrock) names with a prefix; it is `VARCHAR(64)` now and existing tables are widened on startup. The migration and the URL options were not run against a real MySQL server.
- **Undeclared permissions, and `/xinv reset` into another group** - `plugin.yml` did not declare the permissions the code checks for the admin tools (`xinventories.admin.audit`, `.bulk`, `.stats`, `.import`, `.export`, `.merge`, `.expiration`, `.tempgroup` and the GUI sections), `xinventories.command.gui`, `.vault`, `.vault.others` and `.template.reload`, and `xinventories.admin` granted `xinventories.command.*`, a node that did not exist. They are declared now with the same default as before (op), `xinventories.command.*` and `xinventories.admin.*` grant their families, and `xinventories.gui` (the node the README named, which nothing checked) grants `xinventories.command.gui`. A unit test fails when a checked node is missing from `plugin.yml`. `/xinv reset <group>` applied that group's template to the player's current inventory even in another group, putting one group's items into another; it now only resets the group the player is in. The README's command and permission tables match the code.
- **Storage reads blocked the server thread** - `%xinventories_version_count%` and `%xinventories_death_count%`, the all-players list, the version browser and version preview, and inventory search (all players or one group) waited for storage in `runBlocking` on the server thread. The placeholders now show the last value read in the background (refreshed at most every 30 s, `0` until the first read), and those menus open once their data has been read. Every other menu that read storage this way (inventory view, ender chest view, editor, comparison, death recovery, player lookup, player details, group browser, bulk operations, templates, merge preview, confiscation vault) now reads before it opens or acts in the background, and `/xinv balance` and the balance placeholder no longer wait on storage. The remaining blocking calls are the synchronous API methods documented as such (`EconomyAPI.getBalance`, `InventoryLockingAPI.lock` from another thread); the `CompletableFuture` API methods run on a background pool. The inventory editor shows a record that cannot be read as unreadable instead of "no data", and keeps the record's other state (balances, extra state) when it saves. Claiming a confiscated item takes it out of storage before handing it out, so a claim that runs twice cannot give it twice.
- **Group changes made in game were lost on restart** - `/xinv group create` and `delete`, world assignments, patterns, the group menus (settings, worlds, conditions, restrictions), `/xinv restrict` and the API changed the groups in memory, but writing groups.yml wrote the groups as they were loaded from the file, so every change was gone after a restart or `/xinv reload` and the file was rewritten from the old state. groups.yml is now written from the groups as they are, in place (comments on the keys that stay are kept), through a temporary file moved over the old one; an unreadable groups.yml is copied aside first. Only the settings a group sets itself are written, so the ones it does not set keep following the defaults.
- **`separate-economy` in groups.yml was ignored** - The setting was never read, so every group kept its own balance. A group with `separate-economy: false` now uses the balance of the server's economy plugin (the one xInventories wraps through Vault), shared by every group that sets it, while the other groups keep their own.
- **Per-group balances ignored conditional groups** - Vault, `%xinventories_balance%` and the economy API picked the balance by the world's group, so a player in a conditional group (or a WorldGuard region group) read and paid from the world group's balance. They now use the group whose inventory the player holds; Vault's world variants use it in the player's own world and the group the player would get in another world.
- **A config file that could not be parsed became the defaults** - config.yml, groups.yml and messages.yml were read leniently: a typo made the file read as empty, so a server on MySQL started on YAML storage with no data, a broken groups.yml left one default group, and `/xinv reload` switched the live storage backend to whatever that empty file implied. The files (and the translations) are now parsed strictly, and each one that loads is kept as `<name>.last-good.yml`. At startup a broken file is reported at SEVERE and its last-good copy is used; with no copy, a broken config.yml or groups.yml keeps the plugin disabled rather than running on defaults, and a broken messages.yml uses the bundled messages. A reload with a broken file is cancelled: everything in force is kept, the backend is not switched, and the command lists the problems. Config migration no longer reads a broken config.yml as empty (it could have written that over the file), and writing config.yml while it is broken copies it aside first.
- **Unwritten saves could be evicted from the cache** - A save waiting for the write-behind flush lived only in the cache, which holds at most `cache.max-size` entries and expires them after `cache.ttl-minutes`; an evicted or expired save was skipped by the flush without a log line, so a busy server or a long storage outage could lose saves. `/xinv cache clear`, `/xinv cache` for a player, `/xinv sync invalidate` and the API's cache invalidation dropped them as well, and a storage backend switch dropped any its flush had not written. Saves not written yet are now held apart from the cache until storage has taken them; only deleting the player's data drops them.
- **Unwritten saves were lost when storage was down at shutdown or the server crashed** - Saves waiting for the write-behind flush were kept only in memory: a final flush that failed (the database unreachable at shutdown) or a crash during an outage lost them. While storage refuses writes, the waiting saves are now also kept in `pending-writes.bin` in the plugin folder (written in full when a write is refused, each save made meanwhile added to its end, every write forced to disk, deleted once storage has taken them all), and the next start writes them from that file. A journal that cannot be read completely is moved aside as `pending-writes.bin.unreadable-<time>` and reported; the saves read from it are still written. With write-behind off, a save storage refused is kept and retried every 30 seconds instead of being dropped, also with the cache disabled. A storage error thrown during a flush no longer stops the shutdown.
- **config.yml `player:` defaults did nothing** - The section was read and then used nowhere. Its values are now what a group saves for every setting it does not set in groups.yml (and does not inherit from a parent group). The shipped values equal the built-in defaults, so nothing changes unless the section was edited.
- **Commands looked players up by name with a blocking web request, and acted on invented players** - About 30 places (`/xinv cache`, `history`, `deaths`, `lock`, `unlock`, `balance`, `vault`, `sync`, `audit`, `merge`, `export`, `importjson`, `expiration`, `tempgroup`, the `gui` editor/versions/deaths/compare, the lock manager and audit log menus, and Vault's name-based economy methods) used `Bukkit.getOfflinePlayer(name)`. For a name the server did not know, that asks Mojang's API on the server thread, and when the lookup fails it makes up an offline-mode UUID; `/xinv sync unlock|invalidate|lock` and `/xinv vault count` then used that UUID, and Vault deposits by name went to a player who does not exist. Names are now resolved without blocking: an online player with that name, then a player in Paper's user cache, then xInventories' own name index (the names stored with its records, read in the background at startup, plus everyone who joined since), then, in commands, a lookup of the name in storage. On Spigot the lookup no longer goes through `Bukkit.getOfflinePlayers()`, which reads every saved player file on the calling thread (the server thread for Vault's name-based methods and the menu chat prompts). An unknown name is reported as not found. The two chat prompts in menus (lock manager, audit log filter) check online, cached and indexed players only. A unit test fails when main code calls `getOfflinePlayer(String)` again.
- **A PlaceholderAPI or Vault whose classes did not match broke startup** - Registering the hooks caught exceptions but not `LinkageError` (`NoClassDefFoundError`, `NoSuchMethodError`), which an incompatible PlaceholderAPI or Vault throws; it escaped and stopped the rest of the start. It is now caught, logged as a warning, and the hook stays off.
- **The loader's Kotlin dependency list had drifted from the build** - `loader/Dependency.kt` named older versions and checksums of kotlinx-coroutines, kotlinx-serialization, Caffeine, HikariCP and Jedis than `build.gradle` (whose list the loader actually downloads). They match again, and `DependencyListTest` fails when they differ.
- **A replayed journal could overwrite newer data on a network** - Saves replayed from `pending-writes.bin` at startup were written unconditionally, so a server that restarted after an outage could write an older record over one another server had saved meanwhile. A replayed save is now written only where storage holds an older version of that record: in one conditional statement on SQLite, MySQL, MariaDB and PostgreSQL, after reading the stored version on YAML. An older replayed save is skipped with a warning and the stored record kept.
- **Bulk operations could lose a save while storage was down** - Saves made by bulk operations (template apply, stat reset) and batch saves went straight to storage: one storage refused was neither kept nor written to `pending-writes.bin`, so it was lost. They are now kept pending, journalled and retried like every other save.
- **A load could miss a save not written yet when storage was lost during it** - A load that started while storage was connected and was still running when the connection was found lost (by another read, a refused write or the health check) gave up with "storage unavailable" without looking at the saves waiting for storage, so the player was held instead of getting their newest save. Loads now look at saves not written yet first, then the cache, then storage, and a load cut short by a lost connection answers from the first two as protected mode does. With caching off, loading all of a player's records (the admin menus, the API, bulk operations, expiry) also missed their saves not written yet; it now includes them.
- **`/xinv snapshot` declared `backup` as an alias** - `/xinv backup` is its own command, so the alias never reached snapshots; it is gone (`snap` stays). A unit test fails when an alias repeats another subcommand's name or alias.
- **`/xinv import` help named a mapping syntax it did not take, and left out two importers** - The help, usage and hints said `/xinv import <plugin> mapping`, which the command read as an import of that plugin; it took only `/xinv import mapping <plugin>`. Both forms now show the mapping, the help names `mapping <plugin>`, and the supported and available source lists name every importer, HuskSync and MySQLPlayerDataBridge included.
- **`/xinv expiration`, `/xinv tempgroup` and the item filter showed "Missing message"** - Their messages (every `expiration-*` and `tempgroup-*` key and `nbt-filter-removed`) were not in messages.yml or the translations. They are now, in English, German, Spanish and French, and a unit test fails when the code sends a key messages.yml lacks.
- **A group with conditions caught players who did not meet them** - World resolution ignored conditions, so a conditional group bound to a world (like the `staff_creative` example in groups.yml, priority 25) won over the world's plain group for every player. A group with conditions now applies only to players who meet them; the world alone never selects it.
- **Nine finished menus could not be opened** - Nothing opened the lock manager, economy overview, statistics dashboard (and the audit log behind it), backup manager, import wizard, export tool, shared slots editor, group conditions editor or item restrictions editor. The first seven are now buttons in `/xinv gui` (each checks the permission of the matching command), and the group editor opens a group's conditions and item restrictions.
- **import-mapping.yml `importOfflinePlayers` and `deleteSourceAfter` did nothing** - `importOfflinePlayers: false` now imports only the players who are online (the others count as skipped, in the preview too). `deleteSourceAfter` was never implemented and is gone from the file; a mapping that still sets it to true logs that it is ignored, and source data is never deleted.
- **`performance.batch-size` did nothing** - Bulk operations paused every 10 players whatever it said. They now pause after every `batch-size` players.
- **The automatic expiration cleanup ignored `expiration.schedule`** - With `expiration.enabled` on, it ran an hour after start and then every hour, whatever the schedule said, and `/xinv expiration status` showed the next run as an hour away. It now runs at the times the cron expression gives.
- **Settings that did nothing** - `economy.provider` (Vault was the only one, and the value was never read) and the undocumented `gui.theme` and `gui.sounds` are gone. config.yml moves to `config-version: 2`; the migration removes them from an existing file after the usual backup.
- **The `expiration` settings were missing from config.yml** - The code read `expiration.enabled`, `inactivity-days`, `exclude-permission`, `backup-before-delete`, `schedule` and `excluded-players`, but the bundled config.yml did not list them. It does now, with their defaults.
- **messages.yml listed 41 messages nothing sent** - The `gui-title-*`, `gui-item-*`, `help-*`, `error-*`, `economy-balance*`, `economy-transfer-*` keys and a few others were never shown, so editing them changed nothing. They are removed from messages.yml and the translations, and a unit test fails when a key in messages.yml is sent by nothing.
- **SQLite storage could fail to start with "database is locked"** - Switching the database file to WAL mode does not wait for SQLite's busy timeout, so when another connection opened the file at the same moment the storage failed at once. It now retries for up to the busy timeout (5 seconds).
- **Operators bypassed inventory locks** - `xinventories.lock.bypass` defaulted to op, so locking an operator's inventory did nothing unless a permissions plugin took the node away. Like every other bypass it now defaults to false and is not part of `xinventories.admin`; give it to the players who should bypass locks.
- **`xinventories.admin` left out two nodes** - It now also grants `xinventories.expiration.exempt` and `xinventories.reset`, and lists every node it grants directly as well as through `xinventories.command.*` and `xinventories.admin.*`.
- **Scheduling during shutdown threw, and Folia kept some tasks** - A task scheduled once the plugin was disabled (a background job finishing during shutdown) failed with `IllegalPluginAccessException`; nothing is scheduled then, and work the plugin waits on runs in place. On Folia, disabling the plugin now also cancels its region and entity tasks, which Folia does not cancel in bulk, and a task for a player who left before it ran takes the player-gone path, as on Paper and Spigot.
- **A config.yml value of the wrong kind was ignored without a word** - Text where a number belongs, a list or a section where a switch belongs (a lost indentation, say) was read as the setting's default, or as its text, and nothing said so. Every setting whose value is of another kind than in the bundled config.yml is now reported in the console when the file is read, as are unknown `sync.conflicts.merge-rules` values, which were silently read as `NEWER`. The importers' `import-sources.husksync.properties` and `import-sources.mpdb.properties` (extra JDBC URL parameters) were read but missing from config.yml; they are listed now.
- **`/xinv itemformat status` read a file on the server thread** - It now reads `data/item-format.yml` off the main thread.

### Security
- **Item streams could deserialize any class** - Items in the `bukkit` format (and MySQLPlayerDataBridge data read without MPDB installed, and PerWorldInventory data formats 1 and 2 read by the PWI importer) are Java-serialized Bukkit object streams, which were read with no class restriction, so a crafted record or foreign database could instantiate arbitrary serializable classes on the server. Every such read now installs a deserialization filter: Bukkit classes, the Guava and `java.util` collections and `java.lang` value types Bukkit's configuration serialization writes, and arrays of them; any other class, nesting deeper than 100, arrays over 100,000 entries, more than a million objects or 64 MB are rejected. A rejected entry counts as an unreadable item (left out, the record quarantined).
- **Placeholder values were parsed as MiniMessage** - Messages filled `{player}`, `{reason}`, `{item}` and the other placeholders by text replacement before parsing, so a value containing tags (a lock reason typed by staff, an item or group name, a name from another plugin) was formatted, and could add a click event (running a command as whoever clicked) or hover text. Values are now inserted as plain text, with the `{name}` syntax of the message files unchanged; formatting written in the message files still applies. The lock action-bar message treats the lock reason the same way. `/xinv expiration status` shows its enabled/backup values without colour as a result.

### Changed
- **Admin commands and menus in the message files** - The text of every admin command (`/xinv help`, `import`, `importjson`, `bulk`, `sync`, `debug`, `audit`, `gui`, `lock`, `unlock`, `balance`, `stats`, `itemformat`, `export`, `merge`, `whoami`, `conditions`, `convert`, `reload`, `vault`) and of every admin menu (titles, item names and lore, chat replies) now comes from messages.yml and its German, Spanish and French translations (about 1,500 new keys, `help-*` and `<command>-*` for commands, `gui-<menu>-*` for menus), so it can be translated and changed like the player messages. The English text is unchanged. Menus are built in the configured `language`; command replies follow the reader's language when `per-player-language` is on. Subcommand descriptions and usage lines come from the message files as well, and so does why an action failed: about 45 reasons the services gave in English only (a group, template, backup, version or death record not found, a group or template that exists already, a player gone offline, a storage conversion refused, a temporary group refused, an item pattern that cannot be read, the merge notes, a confiscation's "Restricted item" reason in the vault) are now `failure-*` and `merge-msg-*` messages in all four languages. The console and the API keep the English text.
- Libraries updated to their latest releases: Kotlin 2.5.0, kotlinx-serialization 1.13.0, Caffeine 3.3.1, SLF4J 2.0.20, Jedis 8.1.0 (with commons-pool2 2.13.1 and Gson 2.15.0), MariaDB Connector/J 4.0.0 and PostgreSQL JDBC 42.7.15; on Spigot the downloaded Adventure is 4.26.1 (the code still compiles against Adventure 4.17.0, what Paper 1.20.5 ships).
- Record versions are a real sequence: a save takes a version above any this server has seen for that record, and at least the clock in milliseconds. Before, every save wrote version 1.
- `sync.mode: PLUGIN_MESSAGING` is removed (plugin messages need a player on both servers and cannot carry a handoff); a config that still names it logs an error and sync stays off.
- Developers: `SyncService` gained `publishHandoff` and `readHandoff` (with default implementations).
- SQL storage: SQLite, MySQL, MariaDB and PostgreSQL share one implementation (`SqlStorage`) with per-dialect DDL and queries. Columns that an older table lacks are added at startup, including the new `format_version`, `item_format` and `extra` columns (`extra` holds further per-record state as YAML, so later features need no schema change).
- The loader's isolated class loader now loads the Kotlin classes of the loader package (needed to download drivers at runtime); only the Java entry point stays with the server.
- `InventorySaveEvent` is always synchronous (fired on the player's thread); the `async` constructor parameter is ignored.
- Lock expiry runs on the global region; the unlock event fires on the player's thread.
- `InventoryLockEvent` fires on the locked player's thread (their region on Folia). The synchronous `InventoryLockingAPI.lock` returns at once on the player's thread or for an offline player, waits for the player's thread when called from an async (non-server) thread, and throws `IllegalStateException` on any other server thread (another region or the global region on Folia), where waiting could stall that region; new `lockAsync` never blocks. Developers: `EconomyAPI` gained `getBalanceAsync` and `getAllBalancesAsync`, which read storage when a balance is not in memory. `getBalance`, `getAllBalances` and Vault's balance calls never wait for storage: balances of players seen since the start (online players' are read when they join) stay in memory, and one that is not starts a background read and answers the last balance seen for it, or 0, until the read finished. A deposit to a balance not in memory is added to the stored balance once it has been read; a withdrawal from one fails with "Balance is still loading, try again" and succeeds once it has been read; a transfer needs the source balance in memory.
- Developers: `GroupSettings` gained the player state settings above (constructor and `copy` signatures changed; code compiled against 1.2.x that constructs `GroupSettings` must be recompiled) and the `LocationRestoreMode` enum. `PlatformBridge` gained `respawnLocation`.
- Developers: `InventorySwitchEvent.SwitchReason` and `GroupChangeEvent.ChangeReason` gained `REGION` and `CONDITION`; `GroupChangeEvent` reports them for region and condition switches (other switches still report `WORLD_CHANGE`). `PlatformBridge` gained `locale`. `MessageService.send`, `sendRaw`, `broadcast` and the admin notices now pick the recipient's language.
- messages.yml and the built-in default messages now hold the same keys (each lacked some of the other's). The restriction command's "pattern removed" message has its own key, `restriction-pattern-removed`; it shared `restriction-removed` with the notice about removed items, so one of the two always showed the wrong text.
- Developers: the end-to-end suite (Paper 26.3) gained `player-state.spec.ts`: an enforced gamemode on entering a group, `/xinv return` and the last location restored on re-entry, `/xinv itemformat migrate`/`verify` to the byte format and back with the items still loading, and `/xinv mine death` after the drops were lost. The `local` environment enables `self-service.death-restore` for it.
- Developers: the end-to-end suite gained `folia` and `spigot` environments (`./gradlew plugwrightTestFolia`, `plugwrightTestSpigot`) that run a smoke subset on Folia 26.3 and on Spigot 26.3 built with BuildTools; they are not part of `plugwrightTest`.
- Developers: an `outage` end-to-end environment (`./gradlew plugwrightTestOutage`, not part of `plugwrightTest`) starts Paper 26.3 with MySQL settings pointing at a closed port and checks the protected mode and the reload to a working storage.
- Developers: how to run the unit and end-to-end tests, what they cover, what nothing covers and the recorded runs moved from the README to `docs/TESTING.md`; `.github/workflows/matrix-test.yml` runs the unit tests once and one Paper 26.3 smoke start instead of a matrix that repeated the same tests under Paper version names.
- The author in plugin.yml, the Velocity companion's descriptor and LICENSE is Supatuck.
- Developers: a release (tag `v*`) now fails unless the tag matches the version in `build.gradle`, the full build with the unit tests passes, both jars were built, and CHANGELOG.md has a dated, non-empty section for that version (`.github/scripts/changelog-section.sh`). The Build, Test and Lint workflows run on pushes to every branch and on every pull request. Dependabot no longer proposes paper-api or spigot-api updates, which are pinned old on purpose.
- Developers: `PluginContext.mainThreadDispatcher` is replaced by `globalDispatcher` and `dispatcherFor(entity)`; `SchedulerCompat` and `FoliaCompat` are replaced by `PlatformScheduler` and `ServerPlatform`.
- SQL storage (SQLite, MySQL, MariaDB, PostgreSQL) records its schema in a new `<prefix>schema_version` table and applies numbered migrations once each: the table and column upgrades every start used to run by inspecting the database are migrations 1 to 3. A database written by a newer xInventories (a higher schema version) is refused: storage does not start and nothing is changed. Two servers starting at once on one database both start: a migration the other server applied and recorded first counts as applied, also when this server's copy of it failed, and the console logs the schema update on a new database too. The migrations were run on SQLite and MariaDB 10.11 (`SchemaMigratorTest`, `StorageContractTest`), not on MySQL or PostgreSQL.
- New messages `inventory-unreadable`, `inventory-items-unreadable`, `inventory-locked-elsewhere` and `reset-wrong-group` in `messages.yml`.
- `performance.save-delay-ticks` is ignored (see above).
- Tests: unit and integration tests run these cases against real YAML and SQLite storage in a temp directory (`UnreadableDataStorageTest`, `InventoryServiceStorageTest`, `CombinedSlotStorageTest`), plus `PlayerSwitchGuardTest` and `SwitchGuardListenerTest`. The plugwright suite gains `integrity.spec.ts`: a group without gamemode separation, a shared offhand slot across switches, back-to-back switches, and drops while a switch starts.

## [1.2.1] - 2026-10-13

### Fixed
- **`/xinv migrate` ran the import command** - both `convert` and `import` claimed the `migrate` alias and the import command won, so `/xinv migrate yaml sqlite` answered "Unknown import source: yaml". The alias belongs to `convert` again.
- **Inventory editor could not accept or release items** - Every click in the admin's own inventory was cancelled while a menu was open, so the editor's documented "pick up / place" workflow never worked and items could only be deleted. GUIs can now declare editable slots: the editor (`/xinv gui editor <player> [group]`) holds the stored items in slots 0-35 and the admin moves them like in a chest (click, drag, split, shift-click in and out of their own inventory). Because items really leave the editor, every close saves, and an online target standing in that group gets the saved inventory applied immediately, so taking an item out can never duplicate it.
- **Restriction hopper** - The item-restrictions menu's "drop an item on the hopper" action works again for the same reason (an item can be picked up from the admin's own inventory while a menu is open).
- **Multiverse-Inventories import found nothing** - The importer looked for an API class that never existed under that name (`com.onarandombox...MultiverseInventoriesApi`; MVI 4.x has no API class, 5.x moved to `org.mvplugins.multiverse.inventories`), read every top-level key of `groups.yml` as a group (so it found one group called `groups`), and looked for `groups/<group>/<uuid>.yml` profiles, while MVI writes `groups/<group>/<player name>.json`; JSON profiles were skipped as "not yet supported". It now uses the MVI 5.x API through MVI's class loader when the plugin is enabled, and otherwise reads the real 4.x/5.x files: groups under `groups:`, name-keyed JSON profiles mapped back to UUIDs through `playernames.json` / `players/<uuid>.json`, per-gamemode profile sections (falling back to `SURVIVAL` when MVI does not separate game modes), ConfigurationSerialization items as well as Base64 byte-serialized ones, armor, off-hand, ender chest, stats and potions.
- **PerWorldInventory import found nothing** - It read `data/<group>/<uuid>.yml` with one YAML section per game mode, a layout no PerWorldInventory version wrote. It now reads what PerWorldInventory-kt 2.x (and the Java 1.x plugin) write: `data/<uuid>/<group>.json` and `<group>_creative|_adventure|_spectator.json`, in data format 4 (serialized `PlayerProfile`) and the older formats 1-3, with inventory, armor, off-hand, ender chest, stats, potion effects and balance. Old item maps are upgraded by the server (e.g. `DIG_SPEED` becomes `minecraft:efficiency`). PWI cannot run on current servers, so the import is always file-based.
- **MyWorlds import detected on every server and imported empty inventories** - Detection fired whenever any world folder had a `playerdata` directory, which every vanilla 1.20.5 - 1.21.x world has; it now requires MyWorlds (`My_Worlds`) or its `plugins/My_Worlds` folder. Without BKCommonLib the importer imported no items at all, the BKCommonLib path used reflection that did not match BKCommonLib, and files were only looked for in `<world>/playerdata`. It now takes MyWorlds' world inventories from its API or from `inventories.yml` / `config.yml` (`useWorldInventories`), reads each inventory's file from its shared world's player folder (Paper 26.x layout `world/players/data` and `<dimension>/data/my_worlds/playerdata`, or `<world>/playerdata`), and converts items through Paper's `ItemStack.deserializeBytes`, so the server's data converter upgrades them; armor and off-hand are read from the 1.21.5+ `equipment` compound as well as the older inventory slots, plus ender chest, stats and potion effects.
- **`/xinv convert` skipped recent saves** - Saves still waiting in the write-behind cache (`cache.write-behind-seconds`) were not on disk yet, so a conversion right after players saved or switched worlds migrated nothing for them. Pending saves are now flushed before the source is read.
- **`/xinv reload` ignored storage changes** - After converting, changing `storage.type` (or the SQLite file / MySQL settings) and reloading kept the old backend until a restart, without saying so. Reload now switches the running backend: pending saves are flushed to the old one, the cache is dropped, and the reload reports `Storage backend switched: YAML -> SQLITE`; if the new backend cannot start, the old one stays in use and the error is reported.

### Changed
- **Paper 26.3 support.** The main source set stays compiled against `paper-api 26.1.2` on purpose: Paper 26.3 ships Adventure 5, and a jar compiled against it throws `NoSuchMethodError` on 26.1/26.2 servers (`TextComponent.Builder.build()`), while Adventure 5 keeps the Adventure-4 descriptors as bridges. Tests run on the 26.3 API. Still Java 21 bytecode, runs on 1.20.5 - 26.3.
- Menus still block every way of pulling a button or display item out (shift-click, hotbar and offhand swaps, drop, double-click collect, creative middle-click clone, drag); this is now covered by an end-to-end suite that drives each path with a real client.
- **Unit tests on MockBukkit 26.3.** The suite runs on `mockbukkit-v26.3:4.118.0-pcx.1`, the pcxgg fork of MockBukkit for Paper 26.3 (build 181), instead of `mockbukkit-v26.2:4.117.0`, which no longer matched the 26.3 API (647 of 3679 tests failed). All 3880 tests pass (40 skipped, unchanged). JaCoCo 0.8.15, since 0.8.12 cannot instrument Java 25 class files.
- **End-to-end tests on Paper 26.3.** The plugwright suite (36 tests) runs on Paper 26.3 instead of 26.1.2, through the pcxgg plugwright fork 3.1.0-pcx.1, whose bots speak the 26.3 protocol. Both forks resolve locally for now (`mavenLocal()` and a `file:` link to the runner); see "Running Tests" in the README.
- **End-to-end coverage for converters and importers.** Three plugwright environments now run in the matrix: `local` (the 36 existing tests, now pinned to it, plus `/xinv convert` YAML -> SQLite -> YAML with the backend switched by `/xinv reload`, and import detection on a plain server), `imports` (real Multiverse-Core 5.8.1 + Multiverse-Inventories 5.3.6, PerWorldInventory-kt 2.3.2 data files, and MyWorlds data left behind without the plugin) and `myworlds` (real MyWorlds 2.0.1 + BKCommonLib on Paper 26.3, and Multiverse-Inventories data without the plugin). Each import is checked by loading the imported inventories into the players. New integration test `StorageBackendSwitchTest` (3885 unit tests).

## [1.2.0] - 2026-06-18

### Added
- **Minecraft 26.1.2 support** - Updated for Mojang's new year-based versioning (`26.1.2` = year 2026, drop 1, hotfix 2). The plugin compiles against paper-api 26.1.2 on JDK 25 but emits Java 21 bytecode, so a single jar runs on both Java 21 servers (1.20.5 - 1.21.x) and Java 25 servers (26.1.x).

### Fixed
- **GUI item leak** - Items could occasionally be moved out of an xInventories menu while the button handler never fired. GUI inventories now carry a dedicated `InventoryHolder`, so clicks are cancelled by the inventory's intrinsic identity rather than a side tracking map that could desync (for example after `/xinv reload` while a menu was open).
- **Inventory loss on logout** - The quit save could read the player a tick after they were removed and persist an empty/partial inventory. The snapshot is now captured synchronously when the player quits, then persisted asynchronously.
- **Async save never persisting** - When `async-saving` was enabled but write-behind was disabled, saves were only cached and never written until shutdown. Such saves now persist via a background write.
- **Write-behind data loss on failure** - A failed batch flush no longer marks entries clean; unsaved entries stay dirty and are retried on the next flush.
- **Stuck cross-server lock** - The distributed transfer lock is now always released on quit, even if the save throws.
- **Inventory version drift** - The version is no longer double-incremented on the write-behind path.
- **Deserialization resilience** - A single corrupt or unknown item no longer discards the entire inventory; bad entries are logged and skipped.

### Changed
- Armor handling updated for the Paper 26.1 API (armor getters are now non-null).
- Building/testing from source now requires JDK 25; CI updated accordingly. The released jar remains Java 21 bytecode and runs on Java 21+ servers.

## [1.1.0] - 2026-01-30

### Added

#### Data Foundation
- **Inventory Versioning** - Automatic version history for player inventories
  - Configurable version retention and triggers (save, world-change, gamemode-change)
  - Commands: `/xinv version list`, `/xinv version restore`, `/xinv version diff`
  - Rollback to any previous version with preview
- **Death Recovery** - Recover inventories lost on death
  - Configurable retention period and max records per player
  - Commands: `/xinv death list`, `/xinv death restore`, `/xinv death preview`
  - Automatic cleanup of old records

#### Player State Separation
- **Statistics Separation** - Per-group player statistics (kills, deaths, blocks mined, etc.)
- **Advancements Separation** - Per-group advancement/achievement progress
- **Recipes Separation** - Per-group unlocked recipe tracking
- **PWI-Style Player Settings** - Extended player state options
  - Flying state (`save-flying`, `save-allow-flight`)
  - Fall distance, fire ticks, air levels
  - Display name preservation
  - Inventory toggle (`save-inventory`) to disable inventory sync per-group
  - Global defaults in `config.yml` with per-group overrides
- All existing state (ender chest, XP, potion effects, health/hunger) now fully per-group

#### Content Control
- **Templates** - Pre-defined inventory templates for groups
  - Apply templates on first join or group entry
  - Commands: `/xinv template list`, `/xinv template apply`, `/xinv template create`
  - Template editor GUI for viewing/editing template contents
  - Support for starter kits, event loadouts, etc.
- **Item Restrictions** - Control which items players can use per group
  - Whitelist or blacklist modes with material patterns
  - Actions: prevent, drop, remove, or move to vault
  - Per-group restriction configurations
- **Confiscation Vault** - Storage for restricted items
  - Items removed with MOVE_TO_VAULT action are stored safely
  - Players can view and reclaim confiscated items via GUI
  - Commands: `/xinv vault`, `/xinv vault claim`, `/xinv vault <player>`
  - Admin access to view/manage other players' vaults
- **NBT Filters** - Advanced item filtering by NBT data
  - Filter by enchantments (with level ranges)
  - Filter by custom model data
  - Filter by display name/lore patterns (regex)
- **Shared Slots** - Share specific inventory slots across groups
  - Configure shared slots, armor slots, or offhand
  - Real-time sync across group transitions

#### Advanced Groups
- **Conditional Groups** - Dynamic group assignment based on conditions
  - Permission-based: `permission: "group.vip"`
  - Schedule-based: Time ranges with timezone support
  - Cron-based: Complex schedules like "weekends only"
  - PlaceholderAPI: Evaluate placeholders for group selection
- **World Group Inheritance** - Groups inherit settings from parent groups
  - Reduces configuration duplication
  - Child groups override parent settings
  - Circular inheritance detection
- **Temporary Groups** - Time-limited group assignments
  - Assign players to groups for events/minigames
  - Auto-restore original group on expiration
  - Commands: `/xinv tempgroup assign`, `/xinv tempgroup remove`, `/xinv tempgroup list`
  - Events: `TemporaryGroupExpireEvent`, `TemporaryGroupAssignEvent`
- **Inventory Locking** - Temporarily lock player inventories
  - Commands: `/xinv lock`, `/xinv unlock`, `/xinv lock list`
  - Configurable duration, scope (all/group/slots), and bypass permissions
  - Events: `InventoryLockEvent`, `InventoryUnlockEvent`

#### Admin Tools
- **Audit Logging** - Track all inventory modifications
  - Who modified what, when, and what changed
  - Commands: `/xinv audit <player>`, `/xinv audit search`, `/xinv audit export`
  - Configurable retention and action filtering
- **Bulk Operations** - Apply actions to all players in a group
  - Commands: `/xinv bulk clear`, `/xinv bulk apply-template`, `/xinv bulk reset-stats`
  - Progress tracking and cancellation support
- **Anti-Dupe Detection** - Detect potential item duplication exploits
  - Rapid switch detection, item count anomaly detection
  - Configurable sensitivity (LOW, MEDIUM, HIGH)
  - Admin notifications and optional inventory freeze
- **Statistics Dashboard** - Plugin performance metrics
  - Commands: `/xinv stats`, `/xinv stats cache`, `/xinv stats performance`
  - Storage usage, cache hit rates, operation timing
- **Inventory Comparison** - Side-by-side player inventory comparison GUI
- **Inventory Search** - Search across all player inventories for specific items
- **Inventory Expiration** - Auto-delete inactive player data
  - Configurable inactivity threshold
  - Exclusion by permission or UUID
  - Commands: `/xinv expiration status`, `/xinv expiration preview`, `/xinv expiration run`

#### External Integrations
- **Vault Economy** - Per-group economy balances
  - Separate balances per inventory group
  - Transfer money between groups
  - Full Vault provider compatibility
- **LuckPerms Contexts** - Expose current group as LuckPerms context
  - Context key: `xinventories:group`
  - Enables permission tracks based on inventory group
- **Folia Support** - Multi-threaded server compatibility
  - Region-based scheduling for player operations
  - Runtime detection and automatic adaptation
- **PlaceholderAPI Expansion** - Extended placeholders
  - `%xinventories_group%`, `%xinventories_item_count%`, `%xinventories_empty_slots%`
  - `%xinventories_version_count%`, `%xinventories_death_count%`, `%xinventories_balance%`
  - `%xinventories_locked%`, `%xinventories_lock_reason%`, `%xinventories_last_save%`
- **Plugin Import** - Import data from other inventory plugins
  - PerWorldInventory (PWI) support
  - MultiVerse-Inventories (MVI) support
  - MyWorlds support
  - Commands: `/xinv import detect`, `/xinv import <plugin>`

#### Network Sync
- **Cross-Server Sync** - Redis-based synchronization for networks
  - Real-time inventory sync across BungeeCord/Velocity networks
  - Distributed locking to prevent data conflicts
  - Configurable conflict resolution strategies (latest-wins, merge)
  - Server heartbeat monitoring
  - Cache invalidation across servers

#### Backwards Compatibility
- **Spigot Support** - Runtime dependency loading for Spigot servers
  - Automatically downloads required libraries (Kotlin, coroutines, serialization, etc.) from Maven Central
  - SHA-256 checksum verification for all downloaded dependencies
  - Isolated classloader ensures no conflicts with other plugins
  - Works transparently on Spigot 1.20.5+ and older Paper versions
  - On Paper 1.21+, uses server-provided libraries for optimal performance
  - Dependencies cached in `plugins/xInventories/libraries/` folder

#### Quality of Life
- **Inventory Merge** - Merge two groups' inventories
  - Strategies: COMBINE, REPLACE, KEEP_HIGHER, MANUAL
  - Preview and conflict resolution GUI
  - Commands: `/xinv merge`, `/xinv merge confirm`, `/xinv merge cancel`
- **Export/Import JSON** - Export inventories for external tools
  - Commands: `/xinv export`, `/xinv export all`, `/xinv importjson`
  - Full inventory data including effects, XP, statistics
- **Config Versioning** - Automatic config migration on updates
  - Preserves user settings during upgrades
  - Automatic backup before migration
- **Startup Branding** - ASCII art logo and colorized console output
  - Displays version, storage type, groups loaded, sync status

#### GUI Enhancements (20+ new screens)
- **Core Management**: Player Lookup, Inventory Editor, Version Browser, Death Recovery Panel
- **Administration**: Template Manager, Group Browser, Bulk Operations Panel, Inventory Search
- **Configuration**: Item Restrictions Editor, Shared Slots Editor, Lock Manager, Conditional Groups Editor
- **Monitoring**: Audit Log Viewer, Statistics Dashboard, Economy Overview
- **Utilities**: Backup Manager, Import Wizard, Export Tool, GUI Customization

#### CI/CD & Code Quality
- **Nightly Builds** - Automatic development builds on every push to main
  - Available at [Nightly Release](https://github.com/pcxgg/xinventories/releases/tag/nightly)
  - Pre-release builds for testing new features
- **GitHub Actions Workflows**
  - Automated testing on PRs and pushes
  - Code coverage reporting with Codecov
  - Static analysis with Detekt
  - Security scanning with CodeQL
  - Multi-version Paper testing (1.20.5 - 1.21.4)
  - Automatic PR labeling and stale issue cleanup
  - API documentation generation with Dokka
- **Dependabot** - Automated dependency updates

### Changed
- Updated test suite to 3801 tests (up from 991)
- Added `version` field to PlayerData for sync conflict detection
- Added `balances` field to PlayerData for per-group economy
- Added `statistics`, `advancements`, `recipes` fields to PlayerData
- Enhanced CronExpression to properly handle day-of-week wildcards
- Changed `mainThreadDispatcher` property type to `CoroutineDispatcher` for better testability
- **Reduced jar size from 6.6MB to 1.7MB** using Paper's library loader
  - Dependencies are now downloaded automatically at server startup
  - Only bStats is bundled in the jar (relocated to avoid conflicts)
- Added cross-version Paper compatibility (1.20.5 - 1.21.11+)
  - Created `AttributeCompat` utility for runtime attribute detection
  - Handles `GENERIC_MAX_HEALTH` -> `MAX_HEALTH` rename in Paper 1.21.2+
  - Created `VersionDetector` for Minecraft version detection at runtime
  - Updated `api-version` to 1.20 for broader compatibility
- Expanded MainMenuGUI to 45 slots with new feature access

### Fixed
- Fixed CronExpression day matching when only day-of-week is specified
- Fixed SQLite batch save missing `version` and `balances` columns
- Fixed EconomyService mock configuration in tests
- Fixed YAML deserialization compatibility with MockBukkit 4.101.0
  - Added recursive `MemorySection` to `Map` conversion in `InventorySerializer`
- Fixed Paper 1.21.11 API compatibility
  - Updated `GENERIC_MAX_HEALTH` to `MAX_HEALTH` attribute references
- Fixed coroutine context handling in integration tests
- Fixed scheduler timing in gamemode change tests

### Dependencies
- Gradle 9.3.0
- Kotlin 2.1.21
- kotlinx-coroutines 1.9.0
- kotlinx-serialization-json 1.8.1
- Paper API 1.21.11-R0.1-SNAPSHOT
- Shadow plugin 9.3.1
- run-paper plugin 3.0.2
- Caffeine 3.2.3
- HikariCP 6.2.1
- Jedis 5.2.0
- JUnit Jupiter 5.13.4
- MockK 1.14.7
- MockBukkit 4.101.0
- SQLite JDBC 3.51.1.0
- bStats 3.1.0
- Embedded Redis 1.4.3

## [1.0.1] - 2026-01-29

### Added
- Comprehensive test suite with 991 passing tests
  - Unit tests for serializers, models, cache, and configuration
  - Integration tests for storage backends, services, and API
- Test framework dependencies (JUnit 5, MockK, MockBukkit, kotlinx-coroutines-test)
- SQLite JDBC driver for test environment
- Testing documentation section in README

### Fixed
- Fixed null pointer exception in `InventoryService` when using null group for global bypass
  - Changed internal set implementation to support null values for global bypass tracking
- Fixed `WorldPattern` equality comparison
  - Two patterns with the same regex string now correctly compare as equal
  - Added proper `equals()` and `hashCode()` implementations

## [1.0.0] - 2026-01-28

### Added
- Initial release
- Per-world inventory management
- Per-gamemode inventory separation
- Multiple storage backends (YAML, SQLite, MySQL)
- Caffeine-powered write-behind caching
- Backup and restore functionality
- Data migration between storage backends
- Admin GUI for management
- Regex pattern matching for worlds
- Full developer API with events
- PlaceholderAPI integration
- Comprehensive command system
- MiniMessage support for all messages
