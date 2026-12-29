# Release checklist

What to run and check before tagging a release of Ashlar Inventories. The unit tests and the end-to-end
suites cover a lot (docs/TESTING.md says exactly what), but some things only a person with the
real setup can check. The README promises that every release is tested by hand and by the
end-to-end suite; this list is what that means. Tick it off for every release, and note anything
you skipped in the release notes.

Ports, the throwaway database and the Spigot jars each task needs are in docs/TESTING.md
("The test kit").

## Automated

- [ ] `./gradlew build -x detekt` passes (unit tests, `verifyShadedJar` on both jars), and
      `./gradlew detekt` on a JDK 21 Gradle JVM.
- [ ] The storage contract and `ServerStorageTest` against a real MySQL or MariaDB, not only
      SQLite: set `XINVENTORIES_TEST_MYSQL_URL`, `XINV_TEST_MYSQL` and `XINV_TEST_MARIADB`
      (docs/TESTING.md) and run `./gradlew test`. Without them those tests are skipped, not passed.
- [ ] The end-to-end suites pass with the error watcher on (no `-Pplugwright.errorWatcher=false`)
      and the menu snapshots unchanged, or updated on purpose and committed:
      `./gradlew plugwrightTest` (Paper 26.3: local, imports, myworlds),
      `plugwrightTestFolia`, `plugwrightTestSpigot -PspigotJar=<jar> -PspigotJarSha256=<hex>`,
      `plugwrightTestOutage` and `plugwrightTestMysql` (real players on MySQL, and the database
      going away and coming back while a player is online).
- [ ] `./gradlew e2eFuzz` (Paper, Folia and Spigot 26.3): no finding in any menu, the player's own
      menus fuzzed to the end, and the admin menus the time budget did not reach named in the
      report (raise `-Pplugwright.fuzzBudget` until none is left out before a release that changed
      a menu).
- [ ] `./gradlew e2eLoad` (25 bots for 2 minutes on Paper, Folia and Spigot 26.3) passes.
- [ ] `./gradlew e2eMatrix -Pe2eJava21Home=<JDK 21>` with every Spigot jar (`-Pspigot1206Jar`,
      `-Pspigot1211Jar`, `-Pspigot1214Jar`, `-Pspigot12111Jar`, `-Pspigot2612Jar`,
      `-Pspigot262Jar`, `-PspigotJar`): every row passes (Paper 1.20.5, Spigot and Folia 1.20.6, up
      to 26.3), as the README claims these versions. `build/reports/plugwright/matrix-versions.md` is the record.
- [ ] `./gradlew plugwrightTestProxy` (Velocity 4.3.1 with the companion, a Paper and a Folia
      backend on one MariaDB) passes, and once with `-Pe2eVelocity=3.4.0`, the oldest Velocity the
      companion claims.
- [ ] The real-client tests (the screenshot kit next to this repository, `../screenshot-kit`;
      local only, not in CI; docs/TESTING.md, "Real-client tests"): `./gradlew e2eClientSmoke`
      (every shot and every menu of the crawler's map opened by the real Minecraft 26.3 client on
      Paper 26.3: no kick, no client or server error) and `./gradlew e2eClientVisual` (every
      picture the same as its approved image in `src/test/e2e/client-snapshots/`; after a wanted
      menu change read `visual-report.md` and each `diff.png`, then approve with `-PclientUpdate`
      and commit the images). Once more `e2eClientSmoke` with
      `-Pe2eClientServerJar=<Spigot 26.3 jar>`: the real client opens the two sign menus the bots
      cannot read on Spigot. The docs screenshots are copied from the approved images.
- [ ] Before a release that touched saving, loading, caching or the network handoff:
      `./gradlew e2eSoak -Pplugwright.env=local` (30 minutes on Paper) ends with the heap trend
      flat, not INCONCLUSIVE.

## By hand

- [ ] **Network sync with Redis.** Two backends on one database with `sync.enabled: true` and a
      real Redis, behind Velocity with the companion: a player switching servers keeps their
      inventory, nothing is doubled when they switch back quickly, and a server stopped mid-switch
      loses nothing. Nothing automated starts a Redis.
- [ ] **WorldGuard region groups**, **Vault** (per-group balances, the death restore cost),
      **PlaceholderAPI** and **LuckPerms** on a server with those plugins: each answers, and the
      plugin starts cleanly without them.
- [ ] **The Discord webhook.** Point `webhooks` at a test channel: one message per enabled event,
      none when off.
- [ ] **The PCX service.** On a test server with internet access: the start-up check is silent
      when there is nothing to say; `/ashinv changelog` lists the releases on api.pcx.sh;
      `/ashinv language download <code>` saves a file; `/ashinv report` shows the stripped config and
      only `/ashinv report confirm` returns a paste.pcx.sh link (delete that test report
      afterwards). With `service.enabled: false` nothing reaches the service.
- [ ] **PostgreSQL.** `storage.type: postgresql` against a real PostgreSQL: start, a join, a world
      change, a restart.
- [ ] **bStats.** The server shows up on bstats.org within an hour of starting.
- [ ] **GitHub.** CI goes green on the release commit, with the repo.pcx.sh token; the release
      workflow checks the tag against the version and takes the notes from CHANGELOG.md.

## Publishing

- [ ] The version in `build.gradle` and the `CHANGELOG.md` section agree, and the section says
      what was tested where it matters (as the 1.3.0 notes do).
- [ ] README and the SpigotMC page (`spigot-resource.bbcode`) describe what this release does,
      and the versions they claim are the ones `e2eMatrix` ran.
- [ ] Last, once the GitHub release exists: announce the release on api.pcx.sh, so running
      servers see the update notice.
