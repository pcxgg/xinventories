import { crawlMenus, expect, expectNoFuzzFindings, fuzzMenus } from '@plugwright/runner';
import type { PlayerWrapper, ServerWrapper } from '@plugwright/runner';
import { crawlSkip, EXPECTED_GAINS, menuEntries, neverClickOn, playerMenuEntries, prepareMenuPlayer } from './menus.js';

// The GUI fuzzer's admin menus, shared by on-demand/fuzz.spec.ts (the menus that show stored items)
// and on-demand/sweep-admin-*.spec.ts (every other admin menu, in shards).

type Ctx = { player: PlayerWrapper; server: ServerWrapper };

/** The inventory editor moves real items on purpose: editor.spec.ts fuzzes it with rules of its own. */
export const EDITOR = /^Editing: /;

/** The admin menus that show a player's stored items (views, the ender chest, the comparison, previews). */
export const ITEM_VIEWS = /^(pw_[0-9a-f]{4} - |Compare: |Version: |Death: )/;

/**
 * Every other admin menu, in three shards of about the same fuzzing time on Paper (50 to 70
 * minutes each on Paper 26.3; a 54-slot menu takes about six), one spec file each (on-demand/sweep-admin-a, -b, -c). They run one after another
 * (./gradlew e2eFuzzAdmin) or each on its own server at the same time (docs/TESTING.md). A menu
 * the crawl reaches that no shard names fails shard a, so a new menu cannot go unfuzzed.
 */
export const ADMIN_SHARDS: Record<string, RegExp[]> = {
    // The main menu and the group configuration (whose buttons are mostly never clicked: they
    // change groups.yml).
    // And the end of the inventory search (scope and group), which did not fit in shard b's time.
    a: [/^Ashlar Inventories Admin$/, /^Inventory Groups$/, /^Group Browser$/, /^Group: /, /^Edit Group: /, /^Worlds: /,
        /^Patterns: /, /^Settings: /, /^Conditions: /, /^Item Restrictions: /, /^World Management$/, /^Shared Slots Editor$/,
        /^Select Search Scope$/, /^Select Group$/],
    // Templates, bulk operations, the start of the inventory search and the player lists.
    b: [/^Template Manager$/, /^Bulk Operations$/, /^Inventory Search$/, /^Select Material$/, /^Select Enchantment$/,
        /^Player Lookup$/, /^Player: /, /^All Players$/, /^Online Players$/],
    // History, locks, statistics, backups, import and export.
    c: [/^Versions: /, /^Deaths: /, /^Lock Manager$/, /^Economy Overview$/, /^Statistics Dashboard$/, /^Backup Manager$/,
        /^Import \d+\/\d+: /, /^Export Tool$/, /^Audit Log/],
};

/** The admin menus, crawled as menus.spec.ts crawls them, without the editor. */
export async function adminMap(ctx: Ctx) {
    const { player, server } = ctx;
    const map = await crawlMenus({ player, server }, {
        entries: menuEntries(player.username).filter(entry => !playerMenuEntries().includes(entry)),
        neverClick: crawlSkip(player.username, server.platform),
        maxDepth: 4,
        maxMenus: 60,
    });
    return { map, menus: map.menus.filter(menu => !EDITOR.test(menu.title)) };
}

/**
 * Fuzzes the admin menus of shard [name] to the end (every action of every menu: a menu left
 * unfinished fails the test, as does a menu of the shard the crawl did not reach). Shard a also
 * fails on an admin menu that no shard names.
 */
export async function fuzzAdminShard(ctx: Ctx, name: keyof typeof ADMIN_SHARDS): Promise<void> {
    const { player, server } = ctx;
    await prepareMenuPlayer({ player, server });
    const { map, menus } = await adminMap({ player, server });
    const others = menus.filter(menu => !ITEM_VIEWS.test(menu.title));
    const shardOf = (title: string) => Object.entries(ADMIN_SHARDS).filter(([, patterns]) => patterns.some(p => p.test(title))).map(([n]) => n);
    if (name === 'a') {
        const unassigned = others.filter(menu => shardOf(menu.title).length !== 1).map(menu => `${menu.title} (${shardOf(menu.title).join(',') || 'no shard'})`);
        await expect(unassigned).toEqual([]);
    }
    const mine = others.filter(menu => shardOf(menu.title).includes(name));
    // Every pattern of the shard found its menu (on Spigot the two menus the bots cannot read are
    // never entered: see neverClickOn).
    const unreachable = server.platform === 'spigot' ? [/^Select Material$/, /^Conditions: /] : [];
    const missing = ADMIN_SHARDS[name].filter(p => !unreachable.some(u => u.source === p.source) && !mine.some(menu => p.test(menu.title)));
    await expect(missing.map(p => p.source)).toEqual([]);
    const report = await fuzzMenus({ player, server }, {
        map,
        menus: mine.map(menu => menu.id),
        neverClick: neverClickOn(server.platform),
        expectedGains: EXPECTED_GAINS,
        emptySlots: 4,
        // Folia takes about one and a half times as long (shard a: 58 minutes on Paper 26.3; on
        // Folia 26.3 95 minutes were not enough for its last menu).
        budgetMs: (server.platform === 'folia' ? 160 : 95) * 60_000,
    });
    console.log(`[sweep-admin-${name}] ${report.menus.map(m => `${m.title}: ${m.actions}${m.complete ? '' : ' (INCOMPLETE)'}`).join('; ')}`);
    expectNoFuzzFindings(report);
    await expect(report.menus.filter(menu => !menu.complete).map(menu => menu.title)).toEqual([]);
}
