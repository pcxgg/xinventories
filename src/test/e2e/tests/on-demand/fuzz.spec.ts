import { crawlMenus, expect, expectNoFuzzFindings, fuzzMenus, test } from '@plugwright/runner';
import type { FuzzReport } from '@plugwright/runner';
import { crawlSkip, EXPECTED_GAINS, neverClickOn, menuEntries, playerMenuEntries, prepareMenuPlayer } from '../support/menus.js';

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
// The player's own menus (the read-only view of another group, the confiscation vault) come
// first and always run to the end: anyone with the permission can open them. Then the admin
// menus that show stored items, to the end, and then the other admin menus within the budget
// (xInventories' menus leave the player's own inventory usable, so every cursor variant runs: a
// 54-slot menu takes about eight minutes). The inventory editor moves real items between the edited inventory and the admin's on
// purpose, so it is left out here and fuzzed by editor.spec.ts with rules of its own.
const EDITOR = /^Editing: /;
const PLATFORMS_26_3 = ['local', 'folia', 'spigot'];

function warnUnfinished(report: FuzzReport): void {
    const unfinished = report.menus.filter(menu => !menu.complete).map(menu => menu.title);
    if (unfinished.length > 0) {
        console.warn(`GUI fuzzer: the time budget ran out before it finished ${unfinished.join(', ')}; `
            + 'raise -Pplugwright.fuzzBudget for full coverage');
    }
}

test('no click sequence takes an item out of a player\'s own menu or puts one in',
    { environments: PLATFORMS_26_3, timeoutMs: 30 * 60_000 }, async ({ player, server }) => {
        await prepareMenuPlayer({ player, server });
        const report = await fuzzMenus({ player, server }, {
            entries: playerMenuEntries(),
            neverClick: neverClickOn(server.platform),
            expectedGains: EXPECTED_GAINS,
            budgetMs: 20 * 60_000,
        });
        await expect(report.menus.length).toBe(2);
        expectNoFuzzFindings(report);
        await expect(report.menus.every(menu => menu.complete)).toBe(true);
    });

/** The admin menus that show a player's stored items (views, the ender chest, the comparison, previews). */
const ITEM_VIEWS = /^(pw_[0-9a-f]{4} - |Compare: |Preview: |Death Preview: )/;

/** The admin menus, crawled as menus.spec.ts crawls them, without the editor. */
async function adminMap(ctx: { player: Parameters<typeof prepareMenuPlayer>[0]['player']; server: Parameters<typeof prepareMenuPlayer>[0]['server'] }) {
    const { player, server } = ctx;
    const map = await crawlMenus({ player, server }, {
        entries: menuEntries(player.username).filter(entry => !playerMenuEntries().includes(entry)),
        neverClick: crawlSkip(player.username, server.platform),
        maxDepth: 4,
        maxMenus: 60,
    });
    return { map, menus: map.menus.filter(menu => !EDITOR.test(menu.title)) };
}

// The admin menus that hold real items come first and run to the end (an hour at most; on Spigot
// 26.3 forty minutes were not enough for the comparison and one inventory view), with four empty
// slots tried per menu instead of all of them.
test('no click sequence takes an item out of an admin menu that shows stored items',
    { environments: PLATFORMS_26_3, timeoutMs: 90 * 60_000 }, async ({ player, server }) => {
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
            budgetMs: 60 * 60_000,
        });
        expectNoFuzzFindings(report);
        await expect(report.menus.every(menu => menu.complete)).toBe(true);
    });

// Then every other admin menu, as far as the time budget goes (kit { fuzzBudgetSeconds }, or
// -Pplugwright.fuzzBudget); the menus it did not reach are named.
test('no click sequence takes an item out of any other admin menu or puts one in',
    { environments: PLATFORMS_26_3, timeoutMs: 120 * 60_000 }, async ({ player, server }) => {
        await prepareMenuPlayer({ player, server });
        const { map, menus } = await adminMap({ player, server });
        const report = await fuzzMenus({ player, server }, {
            map,
            menus: menus.filter(menu => !ITEM_VIEWS.test(menu.title)).map(menu => menu.id),
            neverClick: neverClickOn(server.platform),
            expectedGains: EXPECTED_GAINS,
        });
        await expect(report.menus.length).toBeGreaterThan(0);
        expectNoFuzzFindings(report);
        warnUnfinished(report);
    });
