# Testing xInventories

This file says how the tests run and, exactly, what they exercise and what nothing here exercises.
README.md and the SpigotMC page describe the plugin; they do not list test results.

## Unit tests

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

The test JVM sets `-Dxinventories.service.url=http://127.0.0.1:1`, where nothing listens, so no unit
test reaches the PCX service (api.pcx.sh). The tests that need its answers (`unit/pcxapi`,
`ServiceCommandsTest`) run a local `HttpServer` standing in for it.

### The PCX unit-test kit

`src/testKit/java` (a source folder of the test source set, never in a jar) holds the contract tests
every PCX plugin runs, ported from the pcx-plugin template's `src/testFixtures` to xInventories' own
classes: where a contract names a template class (`SqlDataStorage`, `DataService`, `ConfigReader`,
`Scheduler`), the port has a hook instead, and the assertions are the template's. The tests that
extend them:

| Contract | Test | Runs on |
|---|---|---|
| `StorageContract` | `SqliteStorageContractTest`, `MysqlStorageContractTest` | `SqlStorage` and `SchemaMigrator` (SQLite; MySQL/MariaDB when `XINVENTORIES_TEST_MYSQL_URL` is set) |
| `DataServiceContract` | `DataServiceContractTest` | `StorageService` (inventory records) on SQLite behind `OutageStorage` |
| `ConfigContract` | `ConfigContractTest` | config.yml and its readers (`ConfigManager.readMainConfig`, `ExpirationService`, the HuskSync and MPDB importers), through `RecordingYaml` |
| `DescriptorContract` | `DescriptorContractTest` | plugin.yml and the permissions the code checks |
| `MessagesContract` | `MessagesContractTest` | messages.yml, its translations and the code that sends them |
| `SchedulerContract` | `BukkitSchedulerContractTest`, `RegionSchedulerContractTest` | `BukkitPlatformScheduler`, `RegionPlatformScheduler` (Folia, as MockBukkit provides it) |
| `PluginContract` | `PluginContractTest` | the whole plugin on MockBukkit, with `ServerThreadGuard` (JFR) watching the server thread |

What the contracts allow, each with its reason in the test: no read-only storage client and no
database clock (`StorageContractTest`);
`/xinv reload` reading its files on the command's thread (`PluginContractTest`); and the English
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
under `sh/pcx/xinventories/`, Java 21 at most, with bStats relocated; the Velocity companion's
classes are Java 17 at most.

## End-to-end tests

`src/test/e2e` holds a [plugwright](https://github.com/Drownek/plugwright) suite that starts real Paper 26.3 servers (newest build) with the plugin, connects mineflayer bots and checks per-world inventory separation, commands, permissions, the admin GUI, storage conversion and the importers. Needs JDK 25 and Node 22 + npm on `PATH` (the convert spec reads the SQLite file with Node's built-in `node:sqlite`).

`build.gradle` declares six LocalMode environments. `./gradlew plugwrightTest` runs the first three one after the other; the `outage` environment and the Folia and Spigot smoke environments run only on request. Each has its own run directory (`src/test/e2e/generated/<env>/run`, wiped on every run):

| Environment | Ports (game / RCON) | Server | Specs |
|---|---|---|---|
| `local` | 25568 / 25578 | xInventories with `server-files/groups.yml` (survival = world + the end, nether = world_nether) and `server-files/config.yml` (YAML storage) | everything that is not an import, plus `convert.spec.ts` (YAML -> SQLite -> YAML, backend switched by editing `config.yml` and `/xinv reload`) and `import-detect-plain.spec.ts` (nothing to import on a plain server) |
| `imports` | 25600 / 25610 | + Multiverse-Core 5.8.2 and Multiverse-Inventories 5.3.6 (downloaded; `server-files/imports/mvi-groups.yml`), and a PerWorldInventory data folder written by hand in the PerWorldInventory-kt 2.3.2 format (`server-files/imports/PerWorldInventory`) | `import-mvi.spec.ts`, `import-pwi.spec.ts`, `import-myworlds-files.spec.ts` |
| `myworlds` | 25601 / 25611 | + BKCommonLib 2.0.6 (the shaded `-all` jar of the mg-dev Maven release) and MyWorlds 2.0.1 build 370 from ci.mg-dev.eu (`useWorldInventories: true`), and a Multiverse-Inventories data folder without the plugin (`server-files/myworlds`, files written by MVI 5.3.6) | `import-myworlds.spec.ts`, `import-mvi-files.spec.ts` |
| `folia` | 25571 / 25581 | The `local` setup on Folia 26.3 (newest build from the PaperMC downloads API, staged by `e2eServerJarFolia`) | the `SMOKE` specs: plugin enables (`lifecycle.spec.ts`), per-world separation (`separation.spec.ts`), group inventories survive a reconnect (`persistence.spec.ts`) |
| `outage` | 25603 / 25613 | The `local` setup with MySQL settings pointing at a closed port (`server-files/config-outage.yml`), so xInventories starts in protected mode. Not part of `plugwrightTest` | `outage.spec.ts`: the plugin finishes enabling, a joining player keeps what they carry and is not switched, `/xinv status` reports it, `/xinv reload` pointing at SQLite connects and catches the player up |
| `spigot` | 25572 / 25582 | The `local` setup on Spigot 26.3 built by BuildTools (`e2eServerJarSpigot`; the first run takes a few minutes, the jar is cached in `~/.gradle/caches/xinventories-e2e-servers`; `-Pe2eSpigotJar=<path>` uses a jar you built) | the `SMOKE` specs |

Every e2e server sets `-Dxinventories.service.url=http://127.0.0.1:1`, so none reaches api.pcx.sh, except `local`, which asks `http://127.0.0.1:25590` (`XINV_E2E_SERVICE_PORT`, or `-Pe2eServicePort` for the server alone). `service.spec.ts` listens there only while each of its tests runs: `/xinv changelog`, `/xinv language download` and `/xinv report` against a stand-in. Nothing listens at start-up, so the plugin starts without an answer, as it does when the service is down.

Specs pin themselves to their environment (`LOCAL_ONLY` or `SMOKE` from `tests/support/environments.ts`, or `{ environments: [...] }` on the `describe.serial` block); everything else shows up as skipped in the other environments' reports. In the import environments xInventories starts with a single group (`server-files/imports/xinv-groups-single.yml`) so it never swaps inventories while the source plugin does; each import spec switches to the survival + nether groups before importing and checks the result by loading the imported inventories into the players (`/xinv load <player> <group>`, or by joining). Spec files run in no fixed order within an environment, so every spec sets up the group layout it needs.

```bash
./gradlew plugwrightTest                               # all environments
./gradlew plugwrightTest -Pplugwright.env=imports      # one environment
./gradlew plugwrightTest -PtestFiles=convert           # one spec file (in every environment)
./gradlew plugwrightTestFolia                          # Folia smoke run
./gradlew plugwrightTestSpigot                         # Spigot smoke run (BuildTools on first use)
./gradlew plugwrightTestOutage                         # storage unreachable at start (protected mode)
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

## Tools

- **JUnit 5** - Test framework
- **MockK** - Kotlin mocking library
- **MockBukkit** - Bukkit API mocking for Paper (26.3, pcxgg fork)
- **plugwright** - End-to-end tests with mineflayer bots on a real Paper 26.3 server (pcxgg fork)
- **kotlinx-coroutines-test** - Coroutine testing utilities

## What the suites exercise

Unit tests (`./gradlew test`, JUnit 5 + MockK + MockBukkit 26.3):
- Run on the Paper 26.3 API in MockBukkit, on JDK 25. They do not start a server.
- Storage: YAML and SQLite run for real in a temporary folder. MySQL, MariaDB and PostgreSQL run only
  in `ServerStorageTest`, and only when `XINV_TEST_MYSQL`, `XINV_TEST_MARIADB` or
  `XINV_TEST_POSTGRESQL` point at a server (see the test's header); otherwise its 29 cases are
  skipped. CI does not set them. Each case drops the tables it created, `schema_version` included.
  The kit's `MysqlStorageContractTest` (8 cases, MySQL's driver) runs only with
  `XINVENTORIES_TEST_MYSQL_URL` set; CI does not set it either.
- `DependencyIntegrationTest` (8 cases, runtime dependency downloads) runs only with
  `XINVENTORIES_INTEGRATION_TESTS=true`.
- Of the other skipped cases, 24 are `@Disabled` (among them the kit contract cases allowed with a
  reason, see above) and 9 skip themselves where MockBukkit throws `UnimplementedOperationException`
  (as of the 4538-case run on 2026-12-08: 79 skipped in all without a database server, 53 with
  MariaDB, where `MysqlStorageContractTest` skips its own 2 allowed cases).
- `ApiCompatibilityTest` checks the compiled main classes against the Paper and Spigot 1.20.6 APIs
  and the Paper 26.3 API; it does not run the plugin on those versions.
- Stand-ins replace Redis (an embedded Redis or a mocked client), WorldGuard, Vault, Discord's HTTP
  endpoint, a Velocity proxy, and HuskSync's and MySQLPlayerDataBridge's databases (built to their
  documented layouts).

End-to-end suite (`./gradlew plugwrightTest`, real servers with mineflayer bots):
- `local`, `imports` and `myworlds` run on Paper 26.3. `folia` and `spigot` run the three `SMOKE`
  specs (the plugin enables, per-world separation, inventories survive a reconnect) on Folia 26.3
  and Spigot 26.3, and only when started on their own.
- No server older than 26.3 is started by either suite.

## Not exercised by any test here

- A real Redis server with two Minecraft servers (network sync and the handoff), and a real Velocity
  proxy with the companion plugin.
- WorldGuard (region groups), Vault with an economy plugin (per-group balances, the death restore
  cost), a real Discord webhook, PlaceholderAPI and LuckPerms on a server.
- Real HuskSync or MySQLPlayerDataBridge data.
- A MySQL server. `ServerStorageTest`'s MySQL cases have run only with MySQL's driver
  (Connector/J) against a MariaDB server (see Recorded runs), so the `player_name` widening
  migration has not run on real MySQL.
- The `schema_version` migrations on PostgreSQL: its one recorded run predates them
  (`SchemaMigratorTest` runs them on SQLite; the 2026-12-07 run on MariaDB below).
- `ServerStorageTest`'s cases added since its 2026-12-05 PostgreSQL run (the conditional save of a
  replayed journal, the stored player names for the name index) have run on MariaDB only, with
  both drivers (see Recorded runs). CI never runs `ServerStorageTest` against a server.
- Paper, Spigot and Folia from 1.20.5 to 26.2: only the API checks above cover them.
- On Folia and Spigot, everything outside the three `SMOKE` specs.

## Recorded runs

Exact runs, newest first. Only what is listed here was run; nothing else is claimed.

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
  `/xinv mine death gives back what was lost at the last death`, which had failed about one run in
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
  `myworlds` environments). This includes `player-state.spec.ts` (enforced gamemode, `/xinv return`,
  the last location restored on re-entry, item format migration, `/xinv mine death`) and
  `group-persistence.spec.ts` (a group created and given a world by command, and its deletion,
  survive `/xinv reload`).
- The `imports`, `myworlds`, `folia` and `spigot` environments were not run on 2026-12-05.
