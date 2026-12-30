import { describe, expect, sleep, test } from '@plugwright/runner';
import { SMOKE } from './support/environments.js';
import { countItem, waitFor } from './support/run-dir.js';
import { NETHER_GROUP, OVERWORLD_GROUP, spawnPos, toNether, toOverworld } from './support/worlds.js';

// /ashinv backup create and restore against the server's own storage. Until 2.0 a restore said it
// had worked and changed nothing.
describe.serial('a backup is restored', SMOKE, () => {
    test('for a player who left, in every group; the one who is online is left alone', async ({ player, server, createPlayer }) => {
        await player.makeOp();
        await player.giveItem('coal', 9);
        const target = await createPlayer({ as: 'owner' });
        await sleep(1000);
        const home = spawnPos({ player: target });
        await target.giveItem('iron_ingot', 4);
        await toNether({ player: target, server });
        await expect(target).toHaveReceivedMessage(`Inventory switched: ${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { timeout: 10000 });
        await target.giveItem('quartz', 6);
        await expect(target).toContainItem('quartz');
        target.bot.quit();
        await sleep(1500);
        player.chat('/ashinv save');
        await expect(player).toHaveReceivedMessage('Your inventory has been saved.', { timeout: 10000 });

        player.chat('/ashinv backup create spec');
        await expect(player).toHaveReceivedMessage('Backup created: spec', { timeout: 20000 });

        // Both lose everything, and what is stored says so.
        await target.rejoin();
        await sleep(1000);
        await server.execute(`clear ${target.username}`);
        await toOverworld({ player: target, server }, home);
        await expect(target).toHaveReceivedMessage(`Inventory switched: ${NETHER_GROUP} → ${OVERWORLD_GROUP}`, { timeout: 10000 });
        await sleep(500);
        await server.execute(`clear ${target.username}`);
        await waitFor(() => countItem(target, 'iron_ingot') === 0, 'an empty inventory');
        target.bot.quit();
        await sleep(1500);
        await server.execute(`clear ${player.username}`);
        await sleep(1000);

        const listed = player.getMessageBufferIndex();
        player.chat('/ashinv backup list');
        await expect(player).toHaveReceivedMessage(/spec \([0-9a-f]{8}\)/, { since: listed, timeout: 10000 });
        const id = /spec \(([0-9a-f]{8})\)/.exec(player.messageBuffer.slice(listed).join('\n'))![1];
        player.chat(`/ashinv backup restore ${id} confirm`);
        await expect(player).toHaveReceivedMessage('Backup spec restored successfully.', { timeout: 20000 });
        await expect(player).toHaveReceivedMessage(/Not restored for \d+ player\(s\) who are online/, { timeout: 5000 });
        expect(countItem(player, 'coal')).toBe(0);

        await target.rejoin();
        await sleep(1000);
        await waitFor(() => countItem(target, 'iron_ingot') === 4, 'the four iron ingots back');
        expect(countItem(target, 'quartz')).toBe(0);
        await toNether({ player: target, server });
        await waitFor(() => countItem(target, 'quartz') === 6, 'the six quartz back in the nether');
        expect(countItem(target, 'iron_ingot')).toBe(0);
    });
});
