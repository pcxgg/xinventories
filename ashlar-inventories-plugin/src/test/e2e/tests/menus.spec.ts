import { crawlMenus, expect, expectMenuMapToMatchSnapshot, test } from '@plugwright/runner';
import { crawlSkip, menuEntries, prepareMenuPlayer, SPIGOT_SIGN_MENUS_NOTE, stableMenuMap } from './support/menus.js';

// The menu crawler (plugwright test kit): opens every menu reachable from the entry commands
// (support/menus.ts) by clicking each slot it may click, and compares the map (titles, sizes,
// every slot's item, name, lore and where a click leads) with the committed snapshot of the
// platform, src/test/e2e/snapshots/menus-<platform>.menu.json. A missing snapshot fails the test:
// read the run's own map (build/reports/plugwright/kit/<environment>/menus-<platform>.menu.txt),
// then create the snapshot by rerunning with -Pplugwright.updateSnapshots, and commit it. The
// same switch rewrites it after an intended change to a menu.
//
// Its own environment list rather than SMOKE: the version matrix runs only the smoke specs.
const PLATFORMS_26_3 = { environments: ['local', 'folia', 'spigot'], timeoutMs: 15 * 60_000 };

test('the menu map matches the committed snapshot', PLATFORMS_26_3, async ({ player, server }) => {
    await prepareMenuPlayer({ player, server });
    const map = await crawlMenus({ player, server }, {
        entries: menuEntries(player.username),
        neverClick: crawlSkip(player.username, server.platform),
        maxDepth: 4,
        maxMenus: 60,
    });
    await expect(map.menus.length).toBeGreaterThan(0);
    // Opening the menus must not make the server load its legacy material support (the material
    // menu of the inventory search did, before it left the LEGACY_ materials out).
    await expect(server).not.toHaveReceivedMessage('Initializing Legacy Material Support', { since: 0, timeout: 1000 });
    const snapshot = server.platform === 'spigot' ? 'menus-spigot' : 'menus';
    // Why the Spigot map lacks two menus, kept in the map itself (also when it is rewritten).
    if (server.platform === 'spigot') map.notes.push(SPIGOT_SIGN_MENUS_NOTE);
    expectMenuMapToMatchSnapshot(server, snapshot, stableMenuMap(map, [player.username]));
});
