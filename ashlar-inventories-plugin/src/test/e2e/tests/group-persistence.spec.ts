import * as fs from 'node:fs';
import { afterAll, describe, expect, sleep, test } from '@plugwright/runner';
import { EVERY_PLATFORM } from './support/environments.js';
import { ENVIRONMENT, reloadXinv, runFile, useXinvGroups, waitFor } from './support/run-dir.js';

// Groups created and changed by command are written to groups.yml, so they are still there after
// /xinv reload, which reads groups.yml from disk again (as a restart does).
const ENV = ENVIRONMENT;
const GROUP = 'e2earena';

describe.serial('runtime group changes persist', EVERY_PLATFORM, () => {
    afterAll(async ({ player }) => {
        useXinvGroups(ENV, 'split');
        await reloadXinv(player);
    });

    test('a group created and given a world by command is still there after a reload', async ({ player }) => {
        await sleep(1000);
        await player.makeOp();
        useXinvGroups(ENV, 'split');
        await reloadXinv(player);

        let marker = player.getMessageBufferIndex();
        player.chat(`/xinv group create ${GROUP}`);
        await expect(player).toHaveReceivedMessage(`Group ${GROUP} created successfully.`, { since: marker, timeout: 10000 });

        marker = player.getMessageBufferIndex();
        player.chat(`/xinv world assign world_the_end ${GROUP}`);
        await expect(player).toHaveReceivedMessage(`World world_the_end assigned to group ${GROUP}.`, { since: marker, timeout: 10000 });

        // On disk at once, with the world moved out of the group that had it.
        const groupsYml = runFile(ENV, 'plugins', 'Ashlar-Inventories', 'groups.yml');
        await waitFor(() => fs.readFileSync(groupsYml, 'utf8').includes(`${GROUP}:`), `${GROUP} in groups.yml`, 10000);

        await reloadXinv(player);

        marker = player.getMessageBufferIndex();
        player.chat(`/xinv group info ${GROUP}`);
        await expect(player).toHaveReceivedMessage(`Group: ${GROUP}`, { since: marker, timeout: 10000 });
        await expect(player).toHaveReceivedMessage('Worlds: world_the_end', { since: marker, timeout: 10000 });

        marker = player.getMessageBufferIndex();
        player.chat('/xinv world list');
        await expect(player).toHaveReceivedMessage(`world_the_end → ${GROUP}`, { since: marker, timeout: 10000 });
    });

    test('a deleted group stays deleted after a reload', async ({ player }) => {
        let marker = player.getMessageBufferIndex();
        player.chat(`/xinv group delete ${GROUP}`);
        await expect(player).toHaveReceivedMessage(new RegExp(`Group ${GROUP} .*deleted`), { since: marker, timeout: 10000 });
        const groupsYml = runFile(ENV, 'plugins', 'Ashlar-Inventories', 'groups.yml');
        expect(fs.readFileSync(groupsYml, 'utf8').includes(`${GROUP}:`)).toBe(false);

        await reloadXinv(player);

        marker = player.getMessageBufferIndex();
        player.chat('/xinv group list');
        await expect(player).toHaveReceivedMessage('Inventory Groups', { since: marker, timeout: 10000 });
        await expect(player).toHaveReceivedMessage('survival', { since: marker, timeout: 10000 });
        await sleep(1000);
        expect(player.messageBuffer.slice(marker).some(line => line.includes(GROUP))).toBe(false);
    });
});
