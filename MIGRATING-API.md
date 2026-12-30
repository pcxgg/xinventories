# From the xInventories 1.x API to the Ashlar Inventories 2.0 API

The API is a module of its own now: plain Java, compiled against nothing but Bukkit. Version 2.0 is a
clean break. The 1.x classes are gone, so a plugin that uses them must be changed and compiled again.
Players' inventories, groups and settings are taken over by the plugin itself and need nothing from you.

## Set up

```groovy
repositories { maven { url = 'https://repo.pcx.sh/releases' } }
dependencies { compileOnly 'sh.pcx.ashlar:ashlar-inventories-api:2.0.0' }
```

```yaml
# plugin.yml: the plugin is called Ashlar-Inventories now
depend: [Ashlar-Inventories]        # or softdepend
```

Never shade the API into your jar: the plugin brings the classes.

## What works differently everywhere

| 1.x | 2.0 |
|---|---|
| Kotlin types (`Result`, function types, default arguments) | Java types only |
| `CompletableFuture<Result<T>>`: a failure inside a successful future | `CompletableFuture<T>`: a failure fails the future, with `StorageUnavailableException` or `NotRunningException` |
| `null` for "nothing" | `Optional`, or an empty collection; no method returns null |
| "nothing stored" and "could not be read" looked alike in places | An empty answer means there is nothing. A record that cannot be read is a failure. Never treat the failure as an empty inventory |
| Futures completed on varying threads | Futures complete on a background thread, never on a server thread |
| Calls did not say who made them | Calls that change something take your plugin; the audit log names it |
| Threads were documented in places | Every method says "Any thread", "Cached, any thread" or "Owner thread" first; an owner-thread call elsewhere throws `IllegalStateException` |

## Getting it

| 1.x | 2.0 |
|---|---|
| `XInventoriesProvider.get()` | `AshlarInventoriesApi.get()`, which throws `NotRunningException` |
| `XInventoriesProvider.getOrNull()`, `isAvailable()` | `AshlarInventoriesApi.find()` |
| | `AshlarInventoriesApi.whenAvailable(plugin, api -> ...)`: now, and again whenever the plugin is started anew |

Do not keep the instance across a restart of Ashlar Inventories: an old one answers every call with
`NotRunningException`.

## Calls

| 1.x | 2.0 |
|---|---|
| `getGroups()`, `getGroup(name)`, `getGroupForWorld(world)`, `resolveWorldGroup` | `groups()`, `group(name)`, `groupOf(world)` |
| `getDefaultGroup()` | `groups()`, the one with `isDefault()` |
| `getWorldAssignments()`, `getPatterns(group)` | `InventoryGroup.worlds()`, `worldPatterns()` |
| | `groupFor(player, world)`: also permissions, regions and other conditions |
| | `currentGroup(player)`: whose inventory they carry now, which can differ from their world's group |
| | `isHeld(player)`: their inventory is loading, switching, or could not be loaded; leave their items alone |
| `getActiveSnapshot(player)` (the last save) | `currentSnapshot(player)`: what they carry now |
| `getPlayerData(uuid, group[, gameMode])` | `snapshot(uuid, group[, gameMode])` |
| `getAllPlayerData(uuid)` | `storedGroups(uuid)`, then `snapshot` for the ones you need |
| `switchInventory(player, group)` | `switchInventory(plugin, uuid, group)`. Its `SwitchResult` says what happened: `SWITCHED`, `ALREADY_THERE`, or why not |
| `locking.lock`, `lockAsync`, `unlock` | `lock`, `lockAsync`, `unlock`, each with your plugin and a reason |
| `locking.isLocked`, `getLock`, `getLockedPlayers` | `lockOf(uuid)`, `locks()` |
| `economy.getBalance(uuid, group)`, `getBalanceAsync`, `hasGroupEconomy` | `balance(uuid, group)`: empty when the group keeps no balance |

## Events

They moved to `sh.pcx.ashlar.inventories.api.event` and are ordinary Bukkit events in Java.

| 1.x | 2.0 |
|---|---|
| `InventorySwitchEvent`, `onInventorySwitch` | `InventorySwitchEvent`: `getCurrent()` is what they carry now. `setCancelReason` reaches the plugin that asked for the switch |
| `GroupChangeEvent`, `onGroupChange` | `GroupChangeEvent` |
| `InventorySaveEvent`, `onInventorySave` | `InventorySaveEvent`; a switch, which stores too, fires `InventorySwitchEvent` instead |
| `InventoryLoadEvent`, `onInventoryLoad` | `InventoryLoadEvent`: can be cancelled; the snapshot can be read, not replaced |
| `InventoryLockEvent`, `InventoryUnlockEvent`, `ItemRestrictionEvent`, `TemplateApplyEvent`, `DupeDetectionEvent`, `TemporaryGroup...Event` | The same names |
| `PlayerDataModifyEvent` (synchronous, with a `Player`) | `PlayerDataModifyEvent`: asynchronous, names the player by id, since they are often offline. Fired before a bulk operation, a merge, an import or the staff editor changes a stored inventory |

`Subscription` is gone: register a `Listener`, which Bukkit takes away with your plugin.

## Not in 2.0

These let another plugin write over stored inventories or the owner's configuration, or showed how the
plugin works inside. If you need one of them, tell us what for.

- **Writing inventories**: `savePlayerData`, `loadPlayerData`, `clearPlayerData`, a switch event's
  `overrideSnapshot`, a load event's settable snapshot. Lock a player or cancel an event instead.
- **Changing groups**: `createGroup`, `deleteGroup`, `modifyGroup`, `assignWorldToGroup`, `unassignWorld`,
  `addPattern`, `removePattern`, `testPattern`. Groups are the server owner's, in groups.yml.
- **Changing balances**: `setBalance`, `deposit`, `withdraw`, `transfer`, `has`. Use Vault, which works on the
  group the player is in.
- **Locks on one group or some slots only**: a lock covers the whole inventory.
- **Bypass**: `addBypass`, `removeBypass`, `hasBypass`, `getBypasses`. `currentGroup` is empty and `isHeld` false for
  a player with one.
- **Templates, restrictions, shared slots and conditions** (`templates`, `restrictions`, `sharedSlots`,
  `conditions`): settings of the owner. Their events are there.
- **Versions, death records, importers, backups, storage migration, cache and network sync** (`versioning`,
  `deathRecovery`, `importing`, `sync`, `createBackup`, `migrateStorage`, `getCacheStats`, ...): inner workings, with commands and
  menus for staff.

Placeholders are not part of this API: `%ashinv_...%` are the names, and `%xinventories_...%` works until 3.0.
