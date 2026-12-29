import * as fs from 'node:fs';
import { describe, expect, sleep, test } from '@plugwright/runner';
import { OUTAGE_ONLY } from './support/environments.js';
import { NETHER_GROUP, OVERWORLD_GROUP, spawnPos, toNether, toOverworld } from './support/worlds.js';
import { countItem, runFile, waitFor, writeRunFile } from './support/run-dir.js';

// The 'outage' server starts with MySQL settings pointing at a closed port (server-files/
// config-outage.yml): xInventories must finish enabling in protected mode, keep what players carry
// and hold their switches, and once /xinv reload points it at SQLite, connect without a restart
// and bring the player up to date.
const ENV = 'outage';
const CONFIG = 'plugins/Ashlar-Inventories/config.yml';

describe.serial('storage unreachable at start, then reached after a reload', OUTAGE_ONLY, () => {
    let home = { x: 0.5, y: 80, z: 0.5 };

    test('the plugin finishes enabling in protected mode', async ({ server }) => {
        const fromStart = { since: 0, timeout: 15000 };
        await expect(server).toHaveReceivedMessage(/\[Ashlar-Inventories\] Could not connect to MYSQL storage/, fromStart);
        await expect(server).toHaveReceivedMessage('[Ashlar-Inventories] All services initialized', fromStart);
        await expect(server).toHaveReceivedMessage('[Ashlar-Inventories] Ashlar Inventories enabled successfully!', fromStart);
    });

    test('a joining player keeps what they carry, is told why, and is not switched', async ({ player, server }) => {
        // The runner clears what the bot was sent before the test began: join again to see it.
        await player.rejoin();
        await expect(player).toHaveReceivedMessage('Inventory storage cannot be reached right now.', { timeout: 10000 });
        await player.makeOp();
        home = spawnPos({ player });

        player.chat('/xinv status');
        await expect(player).toHaveReceivedMessage('not connected since the start', { timeout: 10000 });
        await expect(player).toHaveReceivedMessage('Protected mode', { timeout: 10000 });

        await player.giveItem('diamond', 3);
        await expect(player).toContainItem('diamond');

        await toNether({ player, server });
        await expect(player).toHaveReceivedMessage('so your inventory was not switched', { timeout: 10000 });
        await expect(player).not.toHaveReceivedMessage('Inventory switched', { timeout: 1500 });
        await expect(player).toContainItem('diamond');
    });

    test('a reload pointing at SQLite connects and brings the player up to date', async ({ player }) => {
        const file = runFile(ENV, CONFIG);
        const updated = fs.readFileSync(file, 'utf8').replace(/^(\s+type:\s*)mysql$/m, '$1sqlite');
        expect(updated).toMatch(/^\s+type:\s*sqlite$/m);
        writeRunFile(ENV, CONFIG, updated);

        const marker = player.getMessageBufferIndex();
        player.chat('/xinv reload');
        await expect(player).toHaveReceivedMessage('Storage backend switched: MYSQL -> SQLITE', { since: marker, timeout: 15000 });
        await expect(player).toHaveReceivedMessage('Inventory storage is back; your inventory is up to date.', { since: marker, timeout: 15000 });
        // They are in the nether: the held switch is made, the diamonds stay with the overworld group.
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { since: marker, timeout: 15000 });
        await waitFor(() => countItem(player, 'diamond') === 0, 'the nether inventory, without the diamonds');

        const status = player.getMessageBufferIndex();
        player.chat('/xinv status');
        await expect(player).toHaveReceivedMessage('SQLITE, connected', { since: status, timeout: 10000 });
    });

    test('the overworld inventory kept during the outage comes back once, not twice', async ({ player, server }) => {
        await sleep(600); // anti-dupe treats sub-500ms group switches as suspicious
        await toOverworld({ player, server }, home);
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${NETHER_GROUP} → ${OVERWORLD_GROUP}`, { timeout: 10000 });
        await waitFor(() => countItem(player, 'diamond') === 3, 'three diamonds back');
        await sleep(1000);
        expect(countItem(player, 'diamond')).toBe(3);
    });
});
