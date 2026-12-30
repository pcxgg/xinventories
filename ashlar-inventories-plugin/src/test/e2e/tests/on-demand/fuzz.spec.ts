import { expect, expectNoFuzzFindings, fuzzMenus, test } from '@plugwright/runner';
import { adminMap, ITEM_VIEWS } from '../support/fuzz.js';
import { EXPECTED_GAINS, neverClickOn, playerMenuEntries, prepareMenuPlayer } from '../support/menus.js';

// The GUI fuzzer (plugwright test kit), run by ./gradlew e2eFuzz on Paper, Folia and Spigot 26.3:
// every slot of every menu the crawler reaches from the entry commands (support/menus.ts), with
// every click a client can send (left, right, shift, middle, drop, ctrl-drop, number keys, offhand
// swap, double click, drags, outside the window, closing mid-action), with an item on the cursor
// and in the inventory, then seeded random sequences. After each action it compares everything
// the bot could have gained with the baseline, item by item with their complete data. A finding
// is reported with its clicks and a replay spec (build/reports/plugwright/kit/<environment>/
// fuzz-replays/). Time per run: kit { fuzzBudgetSeconds } in gradle/e2e.gradle, or
// -Pplugwright.fuzzBudget=<seconds>; menus the budget did not reach are named in the report.
//
// The player's own menus (the read-only view of another group, the confiscation vault, `/xinv mine`) come
// first and always run to the end: anyone with the permission can open them. Then the admin
// menus that show stored items, to the end (while a menu is open no item of the player's own can
// be picked up either, so the kit reports the cursor variants as skipped). Every other admin menu is fuzzed to the end by the
// sweep-admin-a, -b and -c specs (./gradlew e2eFuzzAdmin), in shards that can run on servers of
// their own at the same time. The inventory editor moves real items between the edited inventory
// and the admin's on purpose, so it is left out here and fuzzed by editor.spec.ts with rules of
// its own.
const PLATFORMS_26_3 = ['local', 'folia', 'spigot'];

test('no click sequence takes an item out of a player\'s own menu or puts one in',
    { environments: PLATFORMS_26_3, timeoutMs: 30 * 60_000 }, async ({ player, server }) => {
        await prepareMenuPlayer({ player, server });
        const report = await fuzzMenus({ player, server }, {
            entries: playerMenuEntries(),
            neverClick: neverClickOn(server.platform),
            expectedGains: EXPECTED_GAINS,
            budgetMs: 20 * 60_000,
        });
        await expect(report.menus.length).toBe(3);
        expectNoFuzzFindings(report);
        await expect(report.menus.every(menu => menu.complete)).toBe(true);
    });

// The admin menus that hold real items run to the end (an hour at most, 100 minutes on Folia,
// which takes about one and a half times as long: with the two previews added, the hour ran out
// there in the last inventory view; on Spigot 26.3 forty minutes were not enough for the
// comparison and one inventory view), with four empty slots tried per menu instead of all of them. On Spigot the crawl leaves out the menus the bots cannot read
// (support/menus.ts, neverClickOn): opening one of them made the next reopen of the comparison
// fail there.
test('no click sequence takes an item out of an admin menu that shows stored items',
    { environments: PLATFORMS_26_3, timeoutMs: 120 * 60_000 }, async ({ player, server }) => {
        await prepareMenuPlayer({ player, server });
        const { map, menus } = await adminMap({ player, server });
        const views = menus.filter(menu => ITEM_VIEWS.test(menu.title)).map(menu => menu.id);
        await expect(views.length).toBeGreaterThan(0);
        const report = await fuzzMenus({ player, server }, {
            map,
            menus: views,
            neverClick: neverClickOn(server.platform),
            expectedGains: EXPECTED_GAINS,
            emptySlots: 4,
            budgetMs: (server.platform === 'folia' ? 100 : 60) * 60_000,
        });
        expectNoFuzzFindings(report);
        await expect(report.menus.every(menu => menu.complete)).toBe(true);
    });
