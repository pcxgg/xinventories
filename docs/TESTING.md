# Testing Ashlar Inventories

This file says how the tests run and, exactly, what they exercise and what nothing here exercises.
README.md and the SpigotMC page describe the plugin; they do not list test results.

## Unit tests

> **Note:** Building/testing from source requires **JDK 25** (paper-api 26.1.2 is compiled against Java 25). The produced jar is Java 21 bytecode and still runs on Java 21 servers.

The unit tests run on the Paper 26.3 API with **MockBukkit for 26.3 from the pcxgg fork** (`org.mockbukkit.mockbukkit:mockbukkit-v26.3:4.118.0-pcx.1`; upstream MockBukkit has no 26.3 release yet). It is part of the private PCX test kit and comes from `https://repo.pcx.sh/private` with a read token (see [Where the build resolves from](#where-the-build-resolves-from)). Without a token it resolves from `mavenLocal()` instead, so install it once from its public source:

```bash
git clone -b minecraft/v26.3 https://github.com/pcxgg/MockBukkit.git
(cd MockBukkit && ./gradlew publishToMavenLocal)
```

```bash
# Run all tests
./gradlew test

# Run with detailed output
./gradlew test --info

# View HTML report
# build/reports/tests/test/index.html
```

The test JVM sets `-Dashinv.service.url=http://127.0.0.1:1`, where nothing listens, so no unit
test reaches the PCX service (api.pcx.sh). The tests that need its answers (`unit/pcxapi`,
`ServiceCommandsTest`) run a local `HttpServer` standing in for it.

### The PCX unit-test kit

`src/testKit/java` (a source folder of the test source set, never in a jar) holds the contract tests
every PCX plugin runs, ported from the pcx-plugin template's `src/testFixtures` to Ashlar Inventories' own
classes: where a contract names a template class (`SqlDataStorage`, `DataService`, `ConfigReader`,
`Scheduler`), the port has a hook instead, and the assertions are the template's. The tests that
extend them:

| Contract | Test | Runs on |
|---|---|---|
| `StorageContract` | `SqliteStorageContractTest`, `MysqlStorageContractTest` | `SqlStorage` and `SchemaMigrator` (SQLite; MySQL/MariaDB when `XINVENTORIES_TEST_MYSQL_URL` is set) |
| `DataServiceContract` | `DataServiceContractTest` | `StorageService` (inventory records) on SQLite behind `OutageStorage` |
| `ConfigContract` | `ConfigContractTest` | config.yml and its readers (`ConfigManager.readMainConfig`, `ExpirationService`, the HuskSync and MPDB importers), through `RecordingYaml` |
| `DescriptorContract` | `DescriptorContractTest` | plugin.yml and the permissions the code checks |
| `MessagesContract` | `MessagesContractTest` | the messages and their translations (`Lang.kt`, `lang/*.yml`) |
| `SchedulerContract` | `BukkitSchedulerContractTest`, `RegionSchedulerContractTest` | `BukkitPlatformScheduler`, `RegionPlatformScheduler` (Folia, as MockBukkit provides it) |
| `PluginContract` | `PluginContractTest` | the whole plugin on MockBukkit, with `ServerThreadGuard` (JFR) watching the server thread |

What the contracts allow, each with its reason in the test: no read-only storage client and no
database clock (`StorageContractTest`);
`/ashinv reload` reading its files on the command's thread (`PluginContractTest`); and the English
text the admin commands and menus write into the code, listed in
`src/test/resources/testkit/player-text-in-code.txt` (`MessagesContractTest`: a new line fails, and
so does a listed line that is gone; `TESTKIT_UPDATE_BASELINE=true ./gradlew test --tests
'*MessagesContractTest'` rewrites the list).

The MySQL half of the storage contract:

```bash
XINVENTORIES_TEST_MYSQL_URL='mysql://user:password@127.0.0.1:3306/xinventories_test' \
  ./gradlew test --tests '*StorageContractTest'
```

Every case uses its own table prefix and drops its tables afterwards.

`./gradlew check` also runs `verifyShadedJar` on both shipped jars: every class in the plugin jar is
under `sh/pcx/ashlar/inventories/`, Java 21 at most, with bStats relocated; the Velocity companion's
classes are Java 17 at most.

## End-to-end tests

`src/test/e2e` holds a [plugwright](https://github.com/Drownek/plugwright) suite that starts real servers with the plugin, connects mineflayer bots and checks per-world inventory separation, commands, permissions, the menus, storage conversion, MySQL storage and its outages, the importers, a Velocity network, and every server version the plugin claims. Needs JDK 25 (and a JDK 21 for the 1.20.x and 1.21.x rows of the version matrix), Node 22 + npm on `PATH` (the convert spec reads the SQLite file with Node's built-in `node:sqlite`), and for the MySQL and proxy environments MariaDB (`mariadbd`, `mariadb-install-db` and the `mariadb` client; it need not be running).

It runs on the **PCX test kit**, plugwright `3.2.0-pcx.1` (see "The plugwright fork" below): every environment runs the error watcher and the PlugwrightKit helper plugin, and the kit adds the menu crawler, the GUI fuzzer, load and soak runs, the version matrix and real proxy environments. What each does here is under "The test kit".

`ashlar-inventories-plugin/e2e.gradle` declares nine LocalMode environments, a proxy environment and the version matrix's rows. `./gradlew plugwrightTest` runs `local`, `imports` and `myworlds` one after the other; every other one runs only through its own task. Each has its own run directory (`src/test/e2e/generated/<env>/run`, wiped on every run). Every port of every environment, database, Redis and stand-in is in the plugin's own block of the PCX port registry, 25600-25629, as an offset from one base (`-Pe2eBlock=<first port>` moves the whole block, for a second checkout beside the first; each port can still be moved alone with its own property, `-Pe2eLocalPort=...`). RCON is the game port + 10, except for `mysql`, whose RCON port would be past the block:

| Environment | Ports (game / RCON) | Server | Specs |
|---|---|---|---|
| `local` | 25600 / 25610 | Paper 26.3 build 273 (pinned by SHA-256). Ashlar Inventories with `server-files/groups.yml` (survival = world + the end, nether = world_nether) and `server-files/config.yml` (YAML storage) | everything that is not an import, the outage or MySQL; `menus.spec.ts` and `editor.spec.ts` (see the test kit) |
| `imports` | 25607 / 25617 | + Multiverse-Core 5.8.2 and Multiverse-Inventories 5.3.6 (downloaded; `server-files/imports/mvi-groups.yml`), and a PerWorldInventory data folder written by hand in the PerWorldInventory-kt 2.3.2 format (`server-files/imports/PerWorldInventory`) | `import-mvi.spec.ts`, `import-pwi.spec.ts`, `import-myworlds-files.spec.ts` |
| `myworlds` | 25608 / 25618 | + BKCommonLib 2.0.6 (the shaded `-all` jar of the mg-dev Maven release) and MyWorlds 2.0.1 build 370 from ci.mg-dev.eu (`useWorldInventories: true`), and a Multiverse-Inventories data folder without the plugin (`server-files/myworlds`, files written by MVI 5.3.6) | `import-myworlds.spec.ts`, `import-mvi-files.spec.ts` |
| `folia` | 25601 / 25611 | The `local` setup on Folia 26.3 build 30 (pinned by SHA-256) | as `local` |
| `spigot` | 25602 / 25612 | The `local` setup on Spigot 26.3 (`-PspigotJar=<jar>`, checked against `-PspigotJarSha256`; without a jar BuildTools builds it once and it is cached in `~/.gradle/caches/xinventories-e2e-servers`) | as `local` |
| `outage` | 25609 / 25619 | The `local` setup with MySQL settings pointing at a closed port (`server-files/config-outage.yml`), so Ashlar Inventories starts in protected mode | `outage.spec.ts`: the plugin finishes enabling, a joining player keeps what they carry and is not switched, `/ashinv status` reports it, `/ashinv reload` pointing at SQLite connects and catches the player up |
| `paper2`, `paper3` | 25626 / 25627, 25628 / 25629 | The `local` setup again, so the admin menu fuzz shards can run on three servers at once | `on-demand/sweep-admin-*.spec.ts` when named |
| `folia2`, `folia3` | 25626 / 25627, 25628 / 25629 (never together with `paper2` and `paper3`) | The `folia` setup again, for the same on Folia | `on-demand/sweep-admin-*.spec.ts` when named |
| `mysql` | 25620 / 25621 | The `local` setup on MySQL storage (`storage.type: mysql`, MySQL's driver as the server ships it) on a throwaway MariaDB (below) | `mysql.spec.ts`: real players' inventories saved by a world change and a relog are rows in `xinventories_player_data` and come back from the database once the cache is cleared; then the database goes away while a player is online (the plugin is pointed at a relay on 25623 that the spec cuts and restores) and comes back: the player keeps what they carry and is not switched, the plugin reconnects by itself, the held switch is made, and nothing carried through the outage is lost or doubled |
| `proxyVelocity` | Velocity 25604; lobby 25605 / 25615; survival 25606 / 25616 | Velocity 4.3.1 build 45 (`-Pe2eVelocity=3.4.0`: 3.4.0 build 566) with the companion (`velocity-companion`'s jar), modern forwarding, in front of lobby (Paper 26.3) and survival (Folia 26.3); both backends on one MariaDB and network sync on a throwaway Redis on 25624 (below), with `sync.proxy-companion: true` | `on-demand/proxy.spec.ts`: Velocity runs the companion, both backends are connected to MySQL and Redis, and a bot that switches servers through the proxy takes its inventory along both ways; six switches back and forth at once (both servers saving and loading the player together); Redis stopped and started again empty (a switch meanwhile is refused and the player stays with what they had, sync resumes by itself); the lobby stopping while the player switches away from it (the last test: the lobby does not come back). Each checks the exact item counts after every crossing |
| matrix rows (`paper-1_20_5` ... `spigot-26_3`) | 25603 / 25613, one at a time | Paper 1.20.5, 1.20.6, 1.21.1, 1.21.4, 1.21.11, 26.1.2, 26.2, 26.3; Folia 1.20.6, 1.21.4, 1.21.11, 26.1.2, 26.2, 26.3; Spigot 1.20.6 to 26.3 for the jars given (see `e2eMatrix`) | the `SMOKE` specs |

The databases: by default plugwright starts a throwaway MariaDB for `mysql` (port 25622) and for `proxyVelocity` (25614): a fresh data directory under the environment's generated directory, listening on 127.0.0.1 only, stopped by pid afterwards, never the machine's own server. `-Pe2eDatabase=<host>:<port>` uses a MariaDB you started instead (it needs the databases `xinv_e2e_mysql` and `xinv_e2e_proxy` and the user `-Pe2eDatabaseUser`/`-Pe2eDatabasePassword`, both `plugwright` unless given). The Redis of `proxyVelocity` is the redis-server 6.2.6 binary embedded-redis (a test dependency) carries for Linux x86-64, started by `e2eRedisStart` before the environment and stopped by `e2eRedisStop` after it; the proxy environment runs only on Linux x86-64.

Every e2e server sets `-Dashinv.service.url=http://127.0.0.1:1`, so none reaches api.pcx.sh, except `local`, `folia` and `spigot`, which ask a stand-in on 25625, 25626 and 25628 (`-Pe2eServicePort`, `-Pe2eFoliaServicePort`, `-Pe2eSpigotServicePort`). `service.spec.ts` listens there only while each of its tests runs: `/ashinv changelog`, `/ashinv language download` and `/ashinv report` against a stand-in. Nothing listens at start-up, so the plugin starts without an answer, as it does when the service is down. bStats is switched off on every e2e server.

The ports the specs need besides the servers' own (the service stand-in, the database relay, Redis) are staged in every run directory as `xinv-e2e-ports.json` and read through `tests/support/ports.ts`, so they move with the block.

Specs pin themselves to their environments (`EVERY_PLATFORM`, `SMOKE`, `MYSQL_ONLY` from `tests/support/environments.ts`, or `{ environments: [...] }`); everything else shows up as skipped in the other environments' reports. `SMOKE` lists the version matrix rows too (`MATRIX`, which must name the rows `ashlar-inventories-plugin/e2e.gradle` makes). In the import environments Ashlar Inventories starts with a single group (`server-files/imports/xinv-groups-single.yml`) so it never swaps inventories while the source plugin does; each import spec switches to the survival + nether groups before importing and checks the result by loading the imported inventories into the players (`/ashinv load <player> <group>`, or by joining). Spec files run in no fixed order within an environment, so every spec sets up the group layout it needs.

```bash
./gradlew plugwrightTest                               # local, imports, myworlds (Paper 26.3)
./gradlew plugwrightTest -Pplugwright.env=imports      # one environment
./gradlew plugwrightTest -PtestFiles=convert           # one spec file (in every environment)
./gradlew plugwrightTestFolia                          # Folia 26.3
./gradlew plugwrightTestSpigot -PspigotJar=<jar> -PspigotJarSha256=<hex>   # Spigot 26.3
./gradlew e2ePlatforms -PspigotJar=<jar>               # every spec on Paper, Folia and Spigot at once (-Pe2eSpecs=<files> for some)
./gradlew plugwrightTestOutage                         # storage unreachable at start (protected mode)
./gradlew plugwrightTestMysql                          # real players on MySQL, and a database outage
./gradlew e2eFuzz | e2eLoad | e2eSoak | e2eMatrix | plugwrightTestProxy   # on demand, below
```

`standin-worlds` stands in for Ashlar Worlds on the same three servers, under its name. It does nothing until
`worlds.spec.ts` tells it to: set the shared world groups and take them back, refuse an entry, have an
inventory stored before a teleport, listen to group changes. It knows the cross-plugin interface as plain
Java types only. The real Ashlar Worlds has not been tested; it does not exist yet.

`local`, `folia` and `spigot` also carry PlaceholderAPI 2.12.3 (downloaded, its web calls off) and `api-consumer`, a plugin compiled against `ashlar-inventories-api` only. `api.spec.ts` has it make the API's calls from the console and as the player, listen to the events and refuse some. The other specs ask it what the server has (`tests/support/api-consumer.ts`), since Folia runs `/data`, `/fill` and `/clear`'s count for no player of another region.

Every server gets a heap of 2 GB; `-Pe2eHeap=1500M` changes it. The servers run the bundled jar;
`-Pe2eJar=slim` runs the slim one, which downloads the public libraries on its first start as an
owner's would and gets Mortar's own modules from this machine's Maven folder.

Reports: `build/reports/plugwright/<env>.md` (and `.json`, `junit/<env>.xml`), the latest of each; every run keeps its own copy in `build/reports/plugwright/runs/<stamp>-<env>[-<filters>]/`. The kit's own output (menu maps, fuzz reports and replays, load reports) is in `build/reports/plugwright/kit/<env>/`. Server log: `src/test/e2e/generated/<env>/run/logs/latest.log`.

### The test kit

- **Error watcher.** On in every environment: a line at ERROR/SEVERE, or a stack trace, that names `sh.pcx.ashlar.inventories` or Ashlar Inventories (in any case, as a whole word) while a test runs fails that test and names its step; one logged while no test runs is a result of its own (`[error watcher] server startup`, `between tests`, `server shutdown`). A test that provokes one on purpose allows exactly that pattern with `{ allowErrors: [...] }` and says why: `mysql.spec.ts`'s outage tests allow the one "Lost the connection ... protected mode" line and "Failed to save version <uuid>" (the version waits in `pending-history.yml`), nothing else; the proxy spec's Redis outage allows the lines that name Redis. The `outage` environment's expected start-up line is allowed in `plugwrightTestOutage`'s own error watcher section only. `-Pplugwright.errorWatcher=false` turns it off for one run.
- **Menus** (`menus.spec.ts`, on Paper, Folia and Spigot 26.3). The crawler opens every menu reachable from the entry commands in `tests/support/menus.ts` (`/ashinv gui` and its subcommands for templates, groups, bulk operations, search, lookup, the editor, versions, deaths and the comparison; `/ashinv vault`; `/ashinv mine view nether`) by left-clicking each slot it may, and compares the map (titles, sizes, every slot's item, name, lore and where a click leads) with `src/test/e2e/snapshots/menus.menu.json`, one map for Paper and Folia as in the other PCX plugins, and `menus-spigot.menu.json` on Spigot, which differs for one reason only: the bots cannot read the two menus that hold sign items on Spigot (the material list and the group conditions; `neverClickOn` in `menus.ts` gives the captured packet), so the crawl does not enter them there. That is a limit of the bots' protocol library, not of the plugin: the real client opens and shows both menus on Spigot (`./gradlew e2eClientSmoke -Pe2eClientServerJar=<Spigot 26.3 jar>`, see Real-client tests below), and the Spigot map says so in its `notes`. A missing snapshot fails the test; `-Pplugwright.updateSnapshots` writes it (read the run's `build/reports/plugwright/kit/<env>/<snapshot>.menu.txt` first, and commit the file after an intended menu change). What the crawl leaves alone, each with its reason in `menus.ts`: `NEVER_CLICK` (buttons that delete or overwrite data, act on every player of a group, replace the bot's own inventory, or edit group configuration) and `crawlSkip` (filler panes, the inventory editor, toggles and filters whose every state would be a menu of its own, all but the first entry of the long material and enchantment lists and of the version and death lists, other bots). The crawler's clicks are left clicks, so it opens the first version and the first death, whose left click previews them; the fuzzer never clicks those entries (a right click restores, shift-right deletes). `prepareMenuPlayer` gives the bot a version (by its walk through the nether) and a death (killed with nothing in its inventory). `stableMenuMap` takes out what changes from run to run (bot names, UUIDs, numbers, a death's location, and the list entries other tests leave behind). The spec also fails when opening the menus makes the server load its legacy material support.
- **The inventory editor** (`editor.spec.ts`, Paper, Folia and Spigot 26.3) is the one menu that moves real items by design, so instead of the fuzzer's "nothing gained" rule it has its own: every click type a client can send (pick up and place, shift-clicks both ways, right-click splits, number keys, offhand swap, Q and ctrl-Q, double click, left and right drags, closing with an item on the cursor, throwing it out of the window, and every click type on each armour placeholder and control slot except "Clear Inventory"), each followed by closing the editor (which saves) and opening it again: what the admin holds (inventory, cursor, items dropped nearby) plus what the editor shows in its 36 inventory slots is the same, item for item, and nothing of the editor's own ever reaches the admin.
- **GUI fuzzer** (`./gradlew e2eFuzz`, `tests/on-demand/fuzz.spec.ts`, Paper, Folia and Spigot 26.3 one after another). Every slot of every crawled menu with every click a client can send, with an item on the cursor and in the inventory, then seeded random sequences; after each action it compares everything the bot could have gained with the baseline, item by item with their complete data. The player's own menus (`/ashinv mine view`, `/ashinv vault`) run first and to the end (20 minutes at most); then the admin menus that show stored items (the views of a player's inventories and ender chest, the comparison, and the previews of a version and of a death), to the end (an hour at most, 100 minutes on Folia, four empty slots per menu); every other admin menu is fuzzed by `./gradlew e2eFuzzAdmin` (`tests/on-demand/sweep-admin-a`, `-b` and `-c`, the shards of `ADMIN_SHARDS` in `tests/support/fuzz.ts`, 50 to 70 minutes each on Paper and Spigot, the fuzzer given 95 minutes each there and 160 on Folia, which takes about one and a half times as long), each menu to the end: a menu left unfinished, a shard menu the crawl did not reach, or an admin menu no shard names fails the test. `e2eFuzzAdmin` runs the shards on Paper one after another; to run them at the same time, start `./gradlew plugwrightTestLocal -PtestFiles=sweep-admin-a`, and once its tests are compiled (the run has started its server), `./gradlew plugwrightTestPaper2 -PtestFiles=sweep-admin-b -x plugwrightCompileTests` and `./gradlew plugwrightTestPaper3 -PtestFiles=sweep-admin-c -x plugwrightCompileTests` in two more shells (`paper2` and `paper3` are the `local` setup on ports of their own). On Folia the same with `plugwrightTestFolia`, `plugwrightTestFolia2` and `plugwrightTestFolia3`; on Spigot, one after another, `plugwrightTestSpigot -PtestFiles=sweep-admin`. Ashlar Inventories' menus leave the player's own inventory usable, so every cursor variant runs. A finding comes with its clicks and a replay spec in `kit/<env>/fuzz-replays/`. No slot legitimately gives items (`EXPECTED_GAINS` is empty); the editor is fuzzed by `editor.spec.ts` instead.
- **Load** (`./gradlew e2eLoad`, `tests/on-demand/load.spec.ts`, Paper, Folia and Spigot 26.3): 25 bots for 2 minutes, parked on a walled platform above the spawn and invulnerable, each made op on its first action, walking, looking, switching slots and running the commands players and staff use most (`/ashinv`, `/ashinv whoami`, `/ashinv save`, `/ashinv history`, `/ashinv status`), and switching inventories all the time: a round trip into the nether's group and back, and survival to creative and back (`tests/support/load.ts`). It fails on the kit's thresholds (at least 18 TPS, average tick under 50 ms, p95 under 100 ms, no disconnect, no death, at most 5% of actions failing). `-Pplugwright.loadBots`, `-Pplugwright.loadDuration=<seconds>`.
- **Soak** (`./gradlew e2eSoak`, `tests/on-demand/soak.spec.ts`): the same loop for 30 minutes, sampled every 30 s after a full GC; a run of 30 minutes or more judges the heap trend (growing fails it, flat passes), a shorter one (`-Pplugwright.soakDuration`) reports it INCONCLUSIVE. Narrow it with `-Pplugwright.env=local`.
- **Backups** (`backup.spec.ts`), **the API** (`api.spec.ts`) and **item menus** (`item-menus.spec.ts`: two admins, a target who uses the items meanwhile, an admin who disconnects, the confiscation vault, `/ashinv mine`) run on Paper, Folia and Spigot 26.3 too. The random editor session prints its seed; `EDITOR_SEED=<seed>` repeats it.
- **Crash, upgrade and network tests** (`src/test/e2e/crash/`, plain Node scripts, each with its options in its first lines; `helper/build.sh` builds the small plugin they need). `crash.mjs` kills a server at every step of a switch and counts each player's items after the restart, and stops it (six times, at different moments) while four players in the middle of a switch leave; `database.mjs` locks or freezes the database in the middle of one; `upgrade.mjs` plays on xInventories 1.x, swaps the jar and compares every item, ender chest and experience in both groups and two gamemodes; `network.mjs` moves a player between a 1.3 and a 2.0 server on one database and one Redis; `cuts.mjs` runs two servers on one database and one Redis and cuts the connections of one of them while players cross, switch and come back at once, then asks both servers for every player's items; `held.mjs` restarts a server on which Ashlar Worlds set the groups without it, and counts what the player has until an admin decides.
- **Version matrix** (`./gradlew e2eMatrix`): the `SMOKE` specs (`lifecycle`, `separation`, `persistence`) on every server the plugin claims, one at a time: Paper 1.20.5 to 26.3, Folia 1.20.6 to 26.3 (Folia has no 1.20.5, nor 1.21.1), Spigot 1.20.6 to 26.3 for the jars given (`-Pspigot1206Jar`, `-Pspigot1211Jar`, `-Pspigot1214Jar`, `-Pspigot12111Jar`, `-Pspigot2612Jar`, `-Pspigot262Jar`, `-PspigotJar`; BuildTools has no Spigot 1.20.5: `--rev 1.20.5` builds 1.20.6). Paper and Folia are pinned by build and SHA-256; each Spigot row by the SHA-256 of the jar built for this project (`spigotBuiltSha256` in `ashlar-inventories-plugin/e2e.gradle`, BuildTools build 201), or `-P<row>Sha256` for another jar. 1.20.x and 1.21.x run on Java 21 (`-Pe2eJava21Home=<JDK 21>`, or they are left out). The summary is `build/reports/plugwright/matrix-versions.md`. The smoke specs read `server.platform`, so their platform check ("Running on <platform>" in the log) holds on every row.
- **Proxy** (`./gradlew plugwrightTestProxy`): the `proxyVelocity` environment above.

### The plugwright fork

The published plugwright 3.0.0 bots only join servers up to Minecraft 26.1, so the suite uses the **pcxgg plugwright fork** (`3.2.0-pcx.1`, branch `pcx/26.3`, the test kit), whose runner is built on the pcxgg forks of mineflayer, minecraft-protocol and minecraft-data (protocol 777). It is private and published to `https://repo.pcx.sh/private`:

- the Gradle plugin (`io.github.drownek.plugwright`, with `io.github.drownek:plugwright-bundle`) is on the build script's classpath when the kit is there (`settings.gradle` sets `pcxTestKit`), and `build.gradle` then applies it and the end-to-end configuration in `ashlar-inventories-plugin/e2e.gradle`. Without it the build, the unit tests and the jars work as usual and the `plugwright*` and `e2e*` tasks are left out;
- the e2e runner (`@plugwright/runner`) is `src/test/e2e/package.json`'s `file:.kit/plugwright-runner-3.2.0-pcx.1.tgz`: the task `e2eRunnerKit`, which `plugwrightCompileTests` runs first, fetches the tarball from repo.pcx.sh into `src/test/e2e/.kit` (ignored by git) with the token and checks its SHA-256 against the one pinned in `ashlar-inventories-plugin/e2e.gradle` (`package-lock.json` pins its SHA-512 too). `package.json` repeats the runner's `overrides` (the pcxgg protocol forks, fetched from GitHub over HTTPS), because npm applies only the root's.

### Where the build resolves from

| | With a read token (the default) | Without one | `-PpcxTestKit=local` |
| --- | --- | --- | --- |
| the kit's groups (`io.github.drownek*`, `org.mockbukkit.mockbukkit`) | `repo.pcx.sh/private` only | `mavenLocal()` only (MockBukkit; the plugwright plugin is left out) | `mavenLocal()` only |
| Maven Central, Gradle Plugin Portal | `repo.pcx.sh/central`, `repo.pcx.sh/gradle-plugins` (never the kit's groups) | directly (never the kit's groups) | as with or without a token |
| the e2e runner | the tarball from `repo.pcx.sh/private` | (no e2e tasks) | linked to `<checkout>/runner-package` |

The token is `PCX_REPO_TOKEN`, or `pcxPassword` in `~/.gradle/gradle.properties`; the user name `PCX_REPO_USER` or `pcxUsername` (not checked). Each group is `exclusiveContent`: the kit can never come from Central, and repo.pcx.sh/private serves nothing else. `-PpcxTestKit=false` leaves the kit out, `-PpcxTestKit=true` stops the build when there is no token.

```bash
# ~/.gradle/gradle.properties: pcxPassword=<the read token>
./gradlew plugwrightTest            # reports: build/reports/plugwright/<env>.md
```

Working on the kit itself, with a live plugwright checkout instead of the published kit: publish its Gradle plugin and MockBukkit to Maven local and build its runner, then pass `-PpcxTestKit=local` (and `-PpcxKitDir=<checkout>` when it is not `../plugwright`). `e2eRunnerKit` then links `node_modules/@plugwright/runner` to the checkout's `runner-package` (`npm install --no-save`, so `package.json` and the lock stay as they are); the next run without the property removes `node_modules` (never following the link) and installs the tarball again.

```bash
(cd ../plugwright && npm run install:packages && npm run build:packages && cd gradle-plugin && ./gradlew publishToMavenLocal)
./gradlew plugwrightTest -PpcxTestKit=local
```

### CI

Every Gradle step gets the read token from the secret `PCX_REPO_TOKEN` as an environment variable of that step only (never an action's input, never job-wide, never on a command line, and no Gradle step runs with `--info`, `--debug` or `--scan`), so the kit and every Central and Plugin Portal dependency come from repo.pcx.sh: nothing is cloned over SSH and nothing of the kit is built. The Build workflow also compiles the end-to-end specs against the published runner (`plugwrightCompileTests`); no CI job runs the end-to-end suites.

Where reports or logs are uploaded as artifacts (public, and GitHub masks no secret in an artifact), the token never reaches the tests or a server: the Test, Coverage and unit-test jobs give it only to `./gradlew --no-daemon -Pkotlin.compiler.execution.strategy=in-process resolveDependencies`, which resolves every dependency into the Gradle home and leaves no process behind, and then run `./gradlew --offline test` (and `jacocoTestReport`) with the placeholder `offline` in `PCX_REPO_TOKEN`, so settings.gradle declares the same repositories and nothing is downloaded. The smoke start (`runServer`, whose `server.log` is uploaded) resolves the same way first and then starts the server with the placeholder, not `--offline` (run-paper downloads Paper itself). `check_caches.py` refuses a step that starts a server (`runServer`, `plugwrightTest*`, `e2e*`, `java -jar`) with the token, and a step that runs tests (`test`, `check`, `build`, `jacocoTestReport`) with the token in a job that uploads artifacts.

The kit is never cached: any run of this repository can restore a cache entry written on the default branch, a pull request from a fork included, so no job that has the token saves a cache. With the token the kit lands in `~/.gradle/caches/modules-2` and the runner in `src/test/e2e/.kit`, `node_modules` and `~/.npm`. Each job decides whether it has the token before `setup-gradle`, whose cache is read-only in a job with the token (and on any branch but `main`); no cache or artifact holds `node_modules`, `~/.npm` or `.kit`; CodeQL's dependency caching is off. `.github/scripts/check_caches.py` (run by the Build workflow, with `--self-test`) checks every workflow for this and for the token rules above, and lists what each saving step would save; the `cache-guard` action, the last step of every Gradle job, lists the paths and fails the job if a saving step would hold the kit. On a push to `main` the Build workflow's `warm-cache` job builds without the token and is the one job that saves the Gradle cache.

Without the token (a pull request from a fork, Dependabot) the build uses Maven Central and the Gradle Plugin Portal directly (the 429 retry is in `.github/actions/mockbukkit-from-source`), builds MockBukkit from its public source into Maven local (cached, `~/.m2/repository/org/mockbukkit` only, in jobs without the token), and leaves the kit out with a notice; the build and the unit tests run without it. The Build, Test, Lint, Coverage, Documentation and matrix workflows have a `without-test-kit` input for `workflow_dispatch` that runs them that way with the token present.

## Real-client tests

The bot suites prove what the plugin does, not what the real Minecraft client makes of it: a menu
can pass every bot test and still be cut off or mis-coloured, and a bot can fail on a packet the
real client reads fine (the two Spigot sign menus above). Two Gradle tasks drive the real 26.3
client through the screenshot kit (`../screenshot-kit`, or `-PscreenshotKit=<dir>`; its README,
"Real-client testing"). They run locally and before a release, never in CI: they need the
software renderer, about 3 GB of memory and a few minutes.

| Task | What it does | Fails when |
| --- | --- | --- |
| `e2eClientSmoke` | Starts Paper 26.3 with this build's jar, joins as Mira with the real client and opens every shot of `src/test/e2e/client/shots.json` and every menu of the crawler's map (`src/test/e2e/snapshots/menus.menu.json`; `PLAYER` is Alex, the two entries that need a `nether` group are skipped), taking no pictures. | The client is kicked or disconnected, logs an error or a packet, decoding or missing-resource warning; a menu does not open; the server logs an `ERROR`, or a `WARN` naming the plugin with an exception. |
| `e2eClientVisual` | Takes every picture of the shot list and compares it with `src/test/e2e/client-snapshots/<file>.png`. | A picture changed outside its masks, or has no approved image. |
| `e2eClientSeed` | Makes the sample data both use (`src/test/e2e/client/seed.py make`): the real client plays Alex, Steve, Jonas and Mira (items, snapshots, deaths, an arena visit with confiscations, templates, two staff edits), the console sets balances, locks, a backup, exports and bulk operations. About 5 minutes; up to date until the jar or the seed changes. | The server or a client session fails. |

Each run copies the seeded folder into a fresh server folder (`seed.py copy`, the kit's
`--before-start`) and moves every stored time so that the newest seeded event was 2 h 20 min ago:
ages ("2 hours ago") and the lock countdown are then the same in every run. The dates themselves
still change, so the shot list masks them, together with items whose enchantment glint or compass
needle moves and the size of the backup; every mask says why. Inventory saves and loads are not
in the audit log by default, so the audit log shot shows Mira's staff edit.

Reports: `build/reports/real-client/smoke/` (`smoke-report.md`, `smoke-junit.xml`, a screenshot per
failed check in `failures/`) and `build/reports/real-client/visual/` (`visual/visual-report.md`,
`visual-junit.xml`, and for each changed shot `visual/<file>/diff.png`: expected, actual and the
changed pixels). After a wanted change: read the report and every `diff.png`, then
`./gradlew e2eClientVisual -PclientUpdate` and commit the changed images with the change. The docs
screenshots are these images.

Port: the block's +3 (25603, the matrix's, which never runs at the same time), `-Pe2eClientPort`;
display `:86`, `-Pe2eClientDisplay`. The kit refuses a port or display in use and stops only what it
started. Other 26.3 servers: `-Pe2eClientServerJar=<jar>`, for example the Spigot jar of the e2e
suites (`~/.gradle/caches/xinventories-e2e-servers/buildtools/spigot-26.3.jar`); the seed is then
made on that server too (`build/real-client/seed-<jar name>`).

## Tools

- **JUnit 5** - Test framework
- **MockK** - Kotlin mocking library
- **MockBukkit** - Bukkit API mocking for Paper (26.3, pcxgg fork)
- **plugwright** - End-to-end tests with mineflayer bots on real Paper, Folia and Spigot servers and a Velocity proxy (pcxgg fork 3.2.0-pcx.1, the PCX test kit)
- **kotlinx-coroutines-test** - Coroutine testing utilities

## What the suites exercise

Unit tests (`./gradlew test`, JUnit 5 + MockK + MockBukkit 26.3):
- Run on the Paper 26.3 API in MockBukkit, on JDK 25. They do not start a server.
- Storage: YAML and SQLite run for real in a temporary folder. MySQL, MariaDB and PostgreSQL run only
  in `ServerStorageTest`, and only when `XINV_TEST_MYSQL`, `XINV_TEST_MARIADB` or
  `XINV_TEST_POSTGRESQL` point at a server (see the test's header); otherwise its 29 cases are
  skipped. CI does not set them. Each case drops the tables it created, `schema_version` included.
  `SslVerifyServerTest` (5 cases, `ssl-verify` with MariaDB's driver and MySQL's) runs only when
  `XINV_TEST_SSL_MARIADB` (a port on localhost) and `XINV_TEST_SSL_CA` (the authority's PEM file)
  name a MariaDB server with TLS whose certificate is for `localhost` only, issued by a throwaway
  authority (database `xinv_test`, user and password `xinv`); CI does not set them. It also runs
  against MySQL 8. `PostgresSslVerifyServerTest` (4 cases, `verify-full` with Java's authorities
  and with `sslrootcert`, under another name, `ssl-verify: false`) runs only when
  `XINV_TEST_SSL_POSTGRES` (a port on localhost) and `XINV_TEST_SSL_CA` name such a PostgreSQL
  server (TLS on, `hostssl` with a password).
  The kit's `MysqlStorageContractTest` (8 cases, MySQL's driver) runs only with
  `XINVENTORIES_TEST_MYSQL_URL` set; CI does not set it either.
- `DependencyIntegrationTest` (8 cases, runtime dependency downloads) runs only with
  `XINVENTORIES_INTEGRATION_TESTS=true`.
- Of the other skipped cases, 24 are `@Disabled` (among them the kit contract cases allowed with a
  reason, see above) and 9 skip themselves where MockBukkit throws `UnimplementedOperationException`
  (as of the 4538-case run on 2026-12-08: 79 skipped in all without a database server, 53 with
  MariaDB, where `MysqlStorageContractTest` skips its own 2 allowed cases; 78 of 4630 in the
  test-kit run below).
- `ApiCompatibilityTest` checks the compiled main classes against the Paper and Spigot 1.20.6 APIs
  and the Paper 26.3 API; it does not run the plugin on those versions.
- Stand-ins replace Redis (an embedded Redis or a mocked client), WorldGuard, Vault, Discord's HTTP
  endpoint, a Velocity proxy, and HuskSync's and MySQLPlayerDataBridge's databases (built to their
  documented layouts).

End-to-end suites (real servers with mineflayer bots):
- `local`, `folia` and `spigot` run every spec that is not an import from another plugin, the outage or
  MySQL; `imports`, `myworlds`, `outage` and `mysql` run on Paper 26.3 only.
- The crash, upgrade and network tools run on any of the three and with every storage (see the test kit).
- `e2eMatrix` starts every claimed server from Paper 1.20.5 and Folia and Spigot 1.20.6 to 26.3
  (21 rows), but runs only the `SMOKE` specs there: everything else has run on 26.3 only.
- `e2eFuzz` fuzzes the player's menus and the admin menus that show stored items on Paper, Folia
  and Spigot 26.3; `e2eFuzzAdmin` every other admin menu, on Paper (Folia and Spigot by hand).
- `plugwrightTestProxy` runs one network: Velocity 4.3.1 (or 3.4.0 with 1.21.4 backends), a Paper
  and a Folia backend, MariaDB and Redis (stopped and started again by the spec). Not BungeeCord (Ashlar Inventories has no BungeeCord module),
  not a Spigot backend.

## Not exercised by any test here

- A MySQL server (only MariaDB, with MySQL's driver).
- WorldGuard (region groups), Vault with an economy plugin (per-group balances, the death restore
  cost), a real Discord webhook and LuckPerms on a server.
- Real HuskSync or MySQLPlayerDataBridge data.
- Network sync beyond what `proxy.spec.ts` does (one switch each way, six quick switches back and
  forth, a Redis outage and recovery, the server left stopping mid-switch) and `ShutdownHandoffTest`
  (an embedded Redis: a disable while a quit's save is being written, a lock taken over from a
  server that announced its stop, a crashed server's lock waited out): a server crashing
  (killed, not stopped) mid-switch on a real network, a server stopping while Redis is away,
  more than two backends, a Spigot backend. The companion's
  refusal of a faked switch notice (unit-tested).
- On servers older than 26.3, everything outside the `SMOKE` specs.

## Recorded runs

Exact runs, newest first. Only what is listed here was run; nothing else is claimed.

- 2026-12-30, items on the cursor, cut connections, templates and unreadable records (Paper 26.3 b273,
  Folia 26.3 b30, Spigot 26.3 build 4665, ports 26540-26599, the bundled jar, from a fresh clone):
  - On the final code:
    - `./gradlew build -x detekt` without a database: 4206 tests, 0 failed, 79 skipped (the databases'). detekt
      on a JDK 21: passed.
    - `e2ePlatforms`, every spec, the three side by side: 101 passed, 0 failed, 39 skipped (other environments'
      specs) on each. Six are new: `loose-items.spec.ts` and a death restored in `player-state.spec.ts`.
    - `upgrade.mjs` from xInventories 1.3.0 (SHA-256 4a7a62cd...): Paper from SQLite and YAML, Spigot and Folia
      from YAML, 0 failed. `crash.mjs` on SQLite: 30 cases each on Paper and Spigot, 26 on Folia, 0 failed.
    - `cuts.mjs --b-cannot-read`, a Spigot beside a Paper on one database, two rounds: 24 counts, 0 failed. Before
      the last fix one of four players lost their items there.
  - Before the last fix (a join answered from a reading that missed items) and not repeated after it: `cuts.mjs`
    with two Paper servers (56 counts), two Spigots (32) and two Folias (24), `network.mjs` with 1.3.0 beside 2.0
    on MariaDB, `plugwrightTestOutage` 4 and `plugwrightTestMysql` 7, 0 failed.
  - The menu map failed three times on Folia first: a search's late answer was counted for a click in the next
    menu, and the audit log has a second page only after enough other tests. The version before these changes
    differs in the audit log the same way. Neither is compared any more.
  - Not run: `imports`, `myworlds`, `plugwrightTestProxy`, the unit tests on real databases, the version matrix,
    `e2eLoad`, `e2eSoak`, the fuzzers, the real client.
- 2026-12-30, the shared world groups, the operations for other plugins and the safe teleport (Paper 26.3
  b273, Folia 26.3 b30, Spigot 26.3 build 4665, ports 26440-26519, the bundled jar unless said otherwise):
  - On the final code:
    - `./gradlew build -x detekt --rerun-tasks` with MariaDB 10.11 (its own and MySQL's driver),
      PostgreSQL 17 and TLS on both: 4196 tests, 0 failed, 35 skipped.
    - `e2ePlatforms`, every spec, the three side by side: 95 passed, 0 failed, 39 skipped (other
      environments' specs) on each. Ten of them are `worlds.spec.ts`, with `standin-worlds` in Ashlar
      Worlds' place. The run before it had one failure on Folia: the test's own command was refused
      while its player respawned; it is sent again now.
    - `imports` 18 passed, `myworlds` 10, `plugwrightTestOutage` 4, `plugwrightTestMysql` 7,
      `plugwrightTestProxy` 6.
    - The slim jar, `lifecycle`, `separation`, `persistence` and `worlds`: 28 passed on each of the three.
    - `held.mjs` on Paper, Spigot and Folia, 8 counts each: 0 failed.
    - `upgrade.mjs` from xInventories 1.3.0 (a build of 2026-12-09, SHA-256 4a7a62cd...): Paper from
      YAML, SQLite, MySQL and PostgreSQL, Spigot and Folia from YAML, 0 failed. Two other builds
      called 1.3.0 were tried first and could not start at all themselves, one on MySQL, one on Folia.
    - `network.mjs`, ten crossings, and `database.mjs` on Paper with MariaDB: 0 failed.
  - Before the last fix (a behaviour Ashlar Worlds gives up) and not repeated after it: `crash.mjs` on
    SQLite, MariaDB (Paper) or MySQL's driver (Spigot, Folia), and PostgreSQL: 30 cases each on Paper
    and Spigot, 26 each on Folia, 0 failed.
  - Not run: the real Ashlar Worlds (it does not exist yet), `e2eLoad`, the version matrix, `e2eSoak`,
    `e2eFuzz`, `e2eFuzzAdmin`, the real client, detekt (it needs a JDK 21), a real MySQL server.
- 2026-12-29 and 30, the port to Mortar joined (Paper 26.3 b273, Folia 26.3 b30, Spigot 26.3 build
  4665, the slim jar unless said otherwise, ports 26440-26519):
  - On the final code:
    - `./gradlew build -x detekt --rerun-tasks` with MariaDB 10.11 (its own and MySQL's driver),
      PostgreSQL and TLS on both: 4174 tests, 0 failed, 35 skipped.
    - `e2ePlatforms`, every spec, the three side by side: 85 passed, 0 failed, 39 skipped (other
      environments' specs) on each. The run before it had 7 failures: all three servers stood still
      in the same two half-minutes, blocked in a file write, as the machine's disk did not answer.
    - `plugwrightTestProxy` 6 passed, `plugwrightTestMysql` 7, `plugwrightTestOutage` 4.
    - The bundled jar, `lifecycle`, `separation` and `persistence`: 18 passed on each of the three.
    - `e2eLoad` (25 bots, 120 s): Paper TPS 19.9 lowest, MSPT 15.02 ms average and 33.08 ms p95, 0 of
      1553 actions failed; Folia TPS 20, 0 of 1721; Spigot 19.94 lowest, 0 of 1261. Before the audit
      log left the server's threads Folia failed it four times in four, at 16.89 to 17.48 TPS.
    - `crash.mjs`, `stop-while-leaving` (6 stops, 24 players a run): Folia five runs, Paper and
      Spigot one each, 0 failed. Before the fix Folia waited 20 s for two players in the one run
      made; no item was lost in it. Four more cases on Folia, 0 failed.
  - Before the last fixes (the audit log's thread, Folia's stop, the message for a lost connection)
    and not repeated after them:
    - `crash.mjs`, 0 failed: Paper 24 cases each on SQLite, MariaDB and PostgreSQL, Spigot 24 each on
      SQLite, MySQL's driver and PostgreSQL, Folia 20 each on the same three as Spigot.
    - `database.mjs` on Paper with MariaDB (table locked, server frozen, with and without a kill):
      0 failed.
    - `upgrade.mjs` from xInventories 1.3.0, every item, ender chest, experience and equipment of two
      players in both groups and two gamemodes, the old folder unchanged, 0 failed: Paper from YAML,
      SQLite, MySQL and PostgreSQL, Spigot and Folia from YAML.
    - `network.mjs`: a 1.3.0 and a 2.0 Paper server on one MariaDB and one Redis, ten crossings, 0
      failed.
    - The imports: `imports` 18 passed, `myworlds` 10 passed.
  - Not run: the version matrix, `e2eSoak`, `e2eFuzz`, `e2eFuzzAdmin`, the real client, detekt (it
    needs a JDK 21), a real MySQL server.
- 2026-12-09, afternoon, after the shutdown fix (same kit and machine, every port in the block
  25600-25629):
  - The stranded-player bug of the morning's third proxy run (the lobby's disable closed Redis
    while a quit's handoff was in flight) was reproduced first by `ShutdownHandoffTest` (embedded
    Redis): with the old disable order its two hand-over cases failed, with the new one all six
    pass. The disable's wait was checked to drain main-thread tasks queued after it began (the
    test fails when they are drained only once).
  - `./gradlew build -x detekt --rerun-tasks`: 4571 cases passed, 0 failed, 79 skipped (3 min 15 s).
  - `plugwrightTestProxy` (Velocity 4.3.1, Paper and Folia 26.3 backends, MariaDB on 25614, Redis
    on 25624): 5 passed, then ten runs in a row of 5 passed each (1 min 12 s to 1 min 13 s), then,
    after the preview title fix, ten more in a row of 5 passed each (1 min 13 s to 1 min 17 s).
    The lobby-stop hang of the morning was not seen in any of them (no disable waited, the
    watchdog never fired), so it is still only explained, not reproduced; see CHANGELOG.md.
  - The menu maps with the version and death previews: Paper and Spigot rewritten, Folia matched,
    Paper matched again; after the preview title fix Paper and Spigot rewritten, Folia matched.
  - `fuzz.spec.ts`, no finding: Paper first failed its item views test, both previews left
    incomplete (1239 actions each could not run: the fuzzer could not reopen a preview once its
    title said "1 minute ago"; fixed, see CHANGELOG.md). Then Paper 2 passed (575 s and 3225 s),
    Spigot 2 passed (573 s and 3227 s); in both the comparison, both previews, the two inventory
    views and the ender chest complete. Folia: the hour ran out in the last inventory view (the
    previews complete), so Folia got 100 minutes; the next run lost a death preview (a zombie
    killed the bot a second time during the crawl, the new death became the list's first entry,
    1239 actions could not reopen the mapped one), so the bot now takes Resistance after its
    recorded death; then Folia 2 passed (890 s and 4424 s), every menu complete. The menu
    maps matched unchanged on all three after that; Paper's and Spigot's fuzz runs above predate
    the Resistance and were not repeated.
  - The admin shards, no finding, every menu complete: Spigot 26.3 one after another, a 59 min,
    b 57 min, c 72 min (the material list and the conditions menu not entered there, as before).
    Folia 26.3: a first run of shard a on its own with the 95-minute budget ran out in its last
    menu (Select Group, 666 of 1262 actions); with Folia's own budget, a, b and c at the same time
    on `folia`, `folia2` and `folia3`: a 103 min, b 98 min, c 103 min.
  - Not run this time: the rest of `plugwrightTest`, Folia and Spigot (only the specs named
    above), the version matrix, Velocity 3.4.0, `e2eLoad`, `e2eSoak`, a crash (not a stop) of a
    backend.

- 2026-12-09, after the review of the test kit (plugwright 3.2.0-pcx.1 from the live checkout
  at 7413f33), on this machine (JDK 25), every port in the block 25600-25629:
  - `./gradlew build -x detekt --rerun-tasks`: 4641 cases (the companion's included), 0 failed,
    78 skipped.
  - `plugwrightTest`: `local` 65 passed (25600/25610), `imports` 18 (25607/25617), `myworlds` 10
    (25608/25618); `plugwrightTestFolia` 12 (25601/25611); `plugwrightTestSpigot` 12 (25602/25612,
    `spigot-26.3.jar` SHA-256 f3ed3791...); `plugwrightTestOutage` 4 (25609/25619, the start-up
    line allowed in that task only); `plugwrightTestMysql` 7 (25620/25621, MariaDB 10.11.14 on
    25622, relay 25623; the first world change of the outage held after 5.1 and 6.7 s); the matrix
    row `paper-26_3` 10 passed, 8 skipped (25603/25613). None failed.
  - The menu maps: Paper and Folia matched the shared `menus.menu.json` unchanged; Spigot's was
    rewritten after the filler-name fix and the never-clicked conditions button, then matched.
  - `e2eFuzz` (`fuzz.spec.ts`), no finding: Paper and Folia each 2 passed (the player's menus, the
    vault 1262 actions and the view 392; the comparison 1262, the two inventory views 1262 each,
    the ender chest 848, all complete; 47 and 65 minutes); Spigot 2 passed, the comparison now
    complete (1262), 46 minutes. Before the fix it could not be reopened after the admin crawl
    had opened the conditions menu (see `neverClickOn`).
  - `sweep-admin-a`, `-b`, `-c` on Paper, three servers at once (`local`, `paper2`, `paper3`):
    shard a 14 menus in 58 min, b 9 in 65 min, c 9 in 70 min, every menu complete, no finding. A
    first run with the scope and group menus in shard b failed on Select Group (1244 of 1262
    actions when its budget ran out), as it should; they moved to shard a.
  - `plugwrightTestProxy` on Velocity 4.3.1 (Paper and Folia 26.3 backends, MariaDB on 25614,
    Redis on 25624): 5 tests, five runs. The first passed; the second failed in "a server that
    stops while the player switches away from it" (the lobby hung over 40 s in its disable and
    survival refused the player; fixed, see CHANGELOG.md); the last three passed.
  - Not run this time: the version matrix's other rows, Velocity 3.4.0, `e2eLoad`, `e2eSoak`, the
    admin shards on Folia and Spigot.

- 2026-12-08, the PCX test kit (plugwright 3.2.0-pcx.1), all on this machine (JDK 25; JDK 21 for
  the 1.20.x and 1.21.x servers; MariaDB 10.11.14 started by hand for `-Pe2eDatabase`):
  - First, the suites unchanged on the new runner (the error watcher on in its every-ERROR mode,
    as the build named no plugin yet): `local` 62 passed, `imports` 18, `myworlds` 10, `folia` 9,
    `spigot` 9, none failed; `outage` 4 passed, and its server start failed the watcher on the
    expected protected-mode line and three "No SLF4J providers were found" lines.
  - Findings, each fixed with a test (see CHANGELOG.md): the SLF4J lines (no provider in the
    plugin's class loader); "Initializing Legacy Material Support" when the inventory search's
    material menu opened (menu crawler); network sync disabling the plugin at start (Jedis 8 needs
    redis-authx-core) and then losing its subscription on the first message (proxy environment);
    a world change in the first seconds of a database outage reported as an unreadable inventory
    (mysql environment); Spigot and Folia claimed from 1.20.5, which neither has.
  - Final runs, on the last commit: `./gradlew build -x detekt --rerun-tasks`: 4630 cases (the
    companion's 2 included), 0 failed, 78 skipped; `verifyShadedJar` passed (1516 and 2 classes).
    `plugwrightTest`: `local` 64 passed and 1 failed (`editor.spec.ts`: a stack the admin dropped
    was picked up by the edited player standing near it; the spec now parks the admin on the
    helper's platform and passed twice in the same order afterwards), `imports` 18, `myworlds` 10.
    `plugwrightTestFolia` 12 passed in its run before (11 and the same editor failure in the last;
    the parked spec then passed twice), `plugwrightTestSpigot` (Spigot 26.3, the BuildTools jar
    `spigot-26.3-4665.jar`, SHA-256 f3ed3791...) 12 passed, `plugwrightTestOutage` 4 passed,
    `plugwrightTestMysql` 7 passed. The menu maps matched their snapshots on all three platforms.
  - `e2eMatrix`: 21 rows (Paper 1.20.5, 1.20.6, 1.21.1, 1.21.4, 1.21.11, 26.1.2, 26.2, 26.3;
    Folia 1.20.6, 1.21.4, 1.21.11, 26.1.2, 26.2, 26.3; Spigot 1.20.6 to 26.3), 10 passed and 0
    failed on each, 16 minutes.
  - `e2eLoad` (25 bots, 120 s): Paper TPS 20, MSPT 11.48 ms average and 28.47 ms p95, 0 of 1736
    actions failed; Folia TPS 20, tick interval p95 50.96 ms, 0 of 1831; Spigot TPS 19.99 lowest,
    tick interval p95 53.07 ms, 0 of 1426; no death, no disconnect on any.
  - `e2eSoak` on Paper only (25 bots, 30 minutes): passed, heap trend flat by the kit's rule
    (46.4 MB/hour, R² 0.87, 95% interval 41.5 to 51.3, 59 samples over 29 minutes; the limit is
    100 MB/hour), TPS 20, MSPT 10.87 ms average and 30.21 ms p95, 0 of 24923 actions failed.
    Folia and Spigot were not soaked.
  - `plugwrightTestProxy`: 2 passed on Velocity 4.3.1 build 45 (Paper and Folia 26.3 backends)
    and 2 on Velocity 3.4.0 build 566 (Paper 1.21.4 build 232 and Folia 1.21.4 build 6), each
    with MariaDB and the embedded-redis 6.2.6 binary.
  - `e2eFuzz`: no finding anywhere it ran. The player's own menus ran to the end on Paper and
    Folia (the vault 1262 actions, the view of another group 392); the admin main menu 1262
    actions on Paper (complete) and 720 on Folia (the budget ran out, in the run before the
    admin menus were split). On Paper the admin menus that show stored items ran to the end (the
    comparison 1262 actions, the two views of the bot's nether inventory 1262 each, its ender
    chest 848; no preview of a version or a death, whose entries the crawl does not click), and of
    the other admin menus the main menu (1262) and part of the template
    manager (316) within the 480-second budget; the other 30 or so admin menus were not reached.
    On Spigot the player's own menus ran to the end; of the menus that show stored items the
    ender chest and one inventory view finished, the comparison and the other view did their
    1262 systematic actions but not all their random sequences within the 40 minutes the spec then
    allowed (now an hour); of the other admin menus the main menu (1262, not all random sequences)
    and part of the template manager (309). On Folia only the player's menus and part of the main
    menu ran (the run before the split).
  - Not run: the soak on Folia and Spigot; `editor.spec.ts`'s last version in a full Folia run
    (it passed twice on its own on Folia, 216 and 227 s, and once on Spigot, 191 s).

- 2026-12-08, after the unit-test kit came in: `./gradlew test :velocity-companion:test
  --rerun-tasks` (JDK 25) with `XINVENTORIES_TEST_MYSQL_URL`, `XINV_TEST_MYSQL` and
  `XINV_TEST_MARIADB` set to a throwaway MariaDB 10.11.14 server: 4538 cases, 0 failed, 53 skipped
  (the 9 PostgreSQL `ServerStorageTest` cases, the 8 `DependencyIntegrationTest` cases, the 34
  above and the 2 allowed `MysqlStorageContractTest` cases); the Velocity companion's 2 cases
  passed. The kit's contracts: storage 8 on SQLite (1 allowed) and 8 on MariaDB with MySQL's
  driver (2 allowed), data service 7 (1 allowed), config 6, descriptor 6, messages 6, scheduler 19
  (Bukkit and Folia), plugin 3; none failed. The database held no tables afterwards.
  `verifyShadedJar`: the plugin jar (1448 classes) and the companion jar (2) passed. End-to-end,
  unchanged suites on the same build: `local` 62 passed, `imports` 18 passed, `myworlds` 10
  passed, `folia` (Folia 26.3 build 30) and `spigot` (Spigot 26.3, BuildTools build 4665) "All
  tests passed!"; none failed.

- 2026-12-08, after the dependency updates, end-to-end: `local` (Paper 26.3) 59 passed, `imports`
  18 passed, `myworlds` 10 passed, `folia` (Folia 26.3) 9 passed, `spigot` (Spigot 26.3) 9 passed;
  none failed. `ServerStorageTest` against a MariaDB 10.11.14 server: the 20 MySQL and MariaDB
  cases passed, the 9 PostgreSQL cases skipped.
- 2026-12-07, after the dependency updates (Gradle 9.9.3, Kotlin 2.5.0, Jedis 8.1.0, MariaDB
  Connector/J 4.0.0, MySQL's driver 26.10.0 and the rest), `./gradlew build -x detekt --rerun-tasks`
  (JDK 25) with `XINV_TEST_MYSQL` and `XINV_TEST_MARIADB` set to a throwaway MariaDB 10.11.14 server:
  4372 cases, 0 failed, 49 skipped (the 9 PostgreSQL `ServerStorageTest` cases, the 8
  `DependencyIntegrationTest` cases, and the 32 above); the Velocity companion's 2 cases passed. The
  database held no tables afterwards. `DependencyIntegrationTest` alone with
  `XINVENTORIES_INTEGRATION_TESTS=true`: 8 passed (the new checksums against Maven Central).
  `./gradlew detekt` ran on a JDK 21 Gradle JVM. Jedis 8.1.0 was not run against a Redis server.
  The end-to-end suites were not run in this step.
- 2026-12-07, after the conditional save fix, `./gradlew build -x detekt --rerun-tasks` (JDK 25)
  with `XINV_TEST_MYSQL` and `XINV_TEST_MARIADB` set to a MariaDB 10.11.14 server: 4370 cases,
  0 failed, 49 skipped (the 9 PostgreSQL `ServerStorageTest` cases, the 8
  `DependencyIntegrationTest` cases, and the 32 above). Detekt was not run (it needs a JDK 21
  Gradle JVM).
- 2026-12-07, `./gradlew test --tests '*ServerStorageTest' --rerun-tasks`, the same setup: 29 cases,
  20 passed, 0 failed, 9 skipped (PostgreSQL). The database held no tables afterwards.
- 2026-12-07, the same class before that fix: 18 passed, 2 failed, 9 skipped. "A conditional save
  never replaces a newer row another handle wrote" failed for MySQL's and MariaDB's driver: a
  conditional save of version 200 over a stored version 200 left the row alone but reported
  `Written` instead of `NotNewer(200)`. Both drivers count found rows, so the upsert reported one
  row whether it inserted or skipped, and the version read back matched. The save now also reads
  the stored version before the upsert. The stored player names cases passed on both drivers, and
  the cleanup left no tables, `schema_version` included.
- 2026-12-07, end-to-end: `./gradlew plugwrightTest` (Paper 26.3): `local` 59 passed, 0 failed,
  28 skipped; `imports` 18 passed, 0 failed, 69 skipped; `myworlds` 10 passed, 0 failed,
  77 skipped. `./gradlew plugwrightTestFolia` and `./gradlew plugwrightTestSpigot` reported "All
  tests passed!" (their per-suite counts were not recorded).
- 2026-12-07, `./gradlew test` (JDK 25): 4370 cases, 0 failed, 69 skipped (the 29
  `ServerStorageTest` cases, the 8 `DependencyIntegrationTest` cases, and the 32 above).
- 2026-12-07, `./gradlew test --tests '*ServerStorageTest'` with `XINV_TEST_MYSQL` and
  `XINV_TEST_MARIADB` both set to a MariaDB 10.11.14 server (no PostgreSQL): 23 cases (all the
  class had then), 16 passed, 0 failed, 7 skipped (PostgreSQL). Passed for both MySQL's and
  MariaDB's driver: a table created by 1.2.1 gains the new columns and the wider `player_name` and
  keeps its rows, updates and key separation, a full record round trip, a batch in one
  transaction, versions/deaths/temporary groups, Paper's byte item format, two prefixes and a
  restart, and the item format conversion. Afterwards the test database still held
  18 `<prefix>schema_version` tables: the cleanup dropped the other four tables of each prefix
  only. It now drops every table the schema creates (`SqlSchema.tables`, which
  `SqliteTablePrefixTest` checks against the tables a start creates).

- 2026-12-07, `./gradlew build -x detekt --rerun-tasks` (JDK 25): 4335 cases, 0 failed, 63
  skipped. Before the fix one full build failed `PlayerStateSwitchTest` "a respawn outside the
  group is moved into it" with "World unloaded", although the class passed alone. MockBukkit gives
  every new player a last death location in a WorldMock that nothing else holds, and a Location
  holds its world only weakly, so a garbage collection during a long build clears it. Forcing
  `System.gc()` in the test made it fail every time. The test's players now start with no last
  death location, as on a real server, and with the forced collection still in place the class
  passed. The plugin was not at fault: on Paper the location is built fresh, with no world if that
  world is not loaded.

- 2026-12-07, `./gradlew plugwrightTestLocal`, three times in a row, Paper 26.3 build 181: 87 cases
  each time, 59 passed, 0 failed, 28 skipped (the import specs). Run to check the fix for
  `/ashinv mine death gives back what was lost at the last death`, which had failed about one run in
  five with "Expected 9 to be 0". The earlier server logs (kept in the Gradle daemon output) show
  the cause: in passing runs the `kill @e[type=item]` two seconds after the death answered
  "Killed Redstone Dust"; in the three failing runs found it answered nothing (no item left), so
  the respawned bot had picked its 9 redstone up again once the 40-tick pickup delay ran out. The test
  now removes the drops at once and checks the answers. Its `gamerule keepInventory false` did
  nothing on 26.3: over RCON that server answers "Incorrect argument for command" for
  `keepInventory` and "Game rule keep_inventory is currently set to false" for `keep_inventory`
  (checked by hand on the same server). The plugin was not at fault.
- 2026-12-07, `ChangelogSectionScriptTest` and `PluginDescriptorTest` (unit). The GitHub release
  and CI workflows themselves have not run since they changed; `.github/scripts/changelog-section.sh`
  was also run by hand against CHANGELOG.md (1.2.1 extracted; 1.2.2 and 1.3.0 refused as
  Unreleased). The 1.2.2 section has since been merged into 1.3.0.
- 2026-12-05, `./gradlew test --tests '*ServerStorageTest'`, MySQL's and MariaDB's driver against
  a MariaDB 10.11.14 server and PostgreSQL 17.10: the first run passed the 16 MySQL and MariaDB
  cases and failed the 7 PostgreSQL cases at connection (the database `xinv_test` did not exist
  on that server, a setup error); a second run with PostgreSQL alone passed its 7 cases. The class
  then had no `schema_version` migrations.
- 2026-12-05, `./gradlew test` (JDK 25): 4280 cases, 0 failed, 63 skipped (the 23
  `ServerStorageTest` cases, the 8 `DependencyIntegrationTest` cases, and the 32 above).
- 2026-12-05, `./gradlew plugwrightTestLocal`, twice in a row, Paper 26.3 build 181: 87 cases each
  time, 59 passed, 0 failed, 28 skipped (the import specs, which belong to the `imports` and
  `myworlds` environments). This includes `player-state.spec.ts` (enforced gamemode, `/ashinv return`,
  the last location restored on re-entry, item format migration, `/ashinv mine death`) and
  `group-persistence.spec.ts` (a group created and given a world by command, and its deletion,
  survive `/ashinv reload`).
- The `imports`, `myworlds`, `folia` and `spigot` environments were not run on 2026-12-05.
