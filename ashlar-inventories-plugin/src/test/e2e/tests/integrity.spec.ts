import * as fs from 'node:fs';
import { afterAll, describe, expect, sleep, test, type TestContext } from '@plugwright/runner';
import { LOCAL_ONLY } from './support/environments.js';
import { NETHER_GROUP, OVERWORLD_GROUP, spawnPos, toNether, toOverworld } from './support/worlds.js';
import { countItem, offlineUuid, reloadXinv, runFile, useXinvGroups, waitFor, xinvPlayerFile } from './support/run-dir.js';

// Data-integrity cases from 1.3.0: a group that keeps one inventory for every gamemode, shared slots
// across a switch, a quick there-and-back switch, and dropping items while a switch is in flight.
const ENV = 'local';

type Player = TestContext['player'];
type Server = TestContext['server'];

/** The item in the player's offhand as the server has it, e.g. 'minecraft:shield', or null. */
async function offhand(player: Player, server: Server): Promise<string | null> {
    const out = await server.execute(`data get entity ${player.username} equipment.offhand.id`);
    return out.match(/"(minecraft:[a-z_]+)"/)?.[1] ?? null;
}

/** Number of dropped diamond items lying in the overworld and the nether. */
async function diamondsOnTheGround(server: Server): Promise<number> {
    let total = 0;
    for (const dimension of ['overworld', 'the_nether']) {
        const out = await server.execute(
            `execute in minecraft:${dimension} if entity @e[type=item,nbt={Item:{id:"minecraft:diamond"}}]`
        );
        const match = out.match(/count:? (\d+)/i);
        if (match) total += Number(match[1]);
    }
    return total;
}

describe.serial('a group that keeps one inventory for every gamemode', LOCAL_ONLY, () => {
    let home = { x: 0.5, y: 80, z: 0.5 };
    let uuid = '';

    afterAll(async ({ player }) => {
        // Leave the usual survival + nether layout for the spec files that run after this one.
        useXinvGroups(ENV, 'split');
        await reloadXinv(player);
    });

    test('items gained in the nether survive a gamemode change and a round trip', async ({ player, server }) => {
        await sleep(1000);
        await player.makeOp();
        useXinvGroups(ENV, 'combined');
        await reloadXinv(player);
        uuid = offlineUuid(player.username);
        home = spawnPos({ player });
        await player.giveItem('iron_ingot', 2);

        await toNether({ player, server });
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { timeout: 10000 });
        await player.giveItem('netherrack', 3);
        await expect(player).toContainItem('netherrack');

        // One inventory for every gamemode: changing gamemode keeps it.
        await server.execute(`gamemode creative ${player.username}`);
        await sleep(1000);
        await server.execute(`gamemode survival ${player.username}`);
        await sleep(1000);
        expect(countItem(player, 'netherrack')).toBe(3);

        await toOverworld({ player, server }, home);
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${NETHER_GROUP} → ${OVERWORLD_GROUP}`, { timeout: 10000 });
        await sleep(500);
        expect(countItem(player, 'netherrack')).toBe(0);
        expect(countItem(player, 'iron_ingot')).toBe(2);

        await sleep(600);
        await toNether({ player, server });
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { timeout: 10000 });
        await sleep(500);
        expect(countItem(player, 'netherrack')).toBe(3);
        expect(countItem(player, 'iron_ingot')).toBe(0);
    });

    test('the nether inventory is stored in the combined slot and survives a reconnect', async ({ player }) => {
        const dir = runFile(ENV, 'plugins', 'Ashlar-Inventories', 'data', 'players', uuid);
        // Saves reach the disk through the write-behind cache (cache.write-behind-seconds: 5).
        await waitFor(() => fs.existsSync(xinvPlayerFile(ENV, uuid, NETHER_GROUP, 'DEFAULT')), 'nether_DEFAULT.yml written', 15000);
        expect(fs.readdirSync(dir).filter(f => f.startsWith(`${NETHER_GROUP}_`))).toEqual([`${NETHER_GROUP}_DEFAULT.yml`]);

        await player.rejoin();
        await sleep(1500);
        expect(countItem(player, 'netherrack')).toBe(3);
    });
});

test('the offhand shared slot keeps its item through a switch both ways and is not saved with a group', LOCAL_ONLY, async ({ player, server }) => {
    await sleep(1000);
    const home = spawnPos({ player });
    await server.execute(`item replace entity ${player.username} weapon.offhand with minecraft:shield`);
    await player.giveItem('diamond', 2);
    await sleep(500);
    expect(await offhand(player, server)).toBe('minecraft:shield');

    await toNether({ player, server });
    await expect(player).toHaveReceivedMessage(`Inventory switched: ${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { timeout: 10000 });
    await sleep(500);
    expect(await offhand(player, server)).toBe('minecraft:shield');
    expect(countItem(player, 'diamond')).toBe(0);
    await player.giveItem('netherrack', 1);

    await sleep(600);
    await toOverworld({ player, server }, home);
    await expect(player).toHaveReceivedMessage(`Inventory switched: ${NETHER_GROUP} → ${OVERWORLD_GROUP}`, { timeout: 10000 });
    await sleep(500);
    expect(await offhand(player, server)).toBe('minecraft:shield');
    expect(countItem(player, 'diamond')).toBe(2);
    expect(countItem(player, 'netherrack')).toBe(0);

    const uuid = offlineUuid(player.username);
    const overworldFile = xinvPlayerFile(ENV, uuid, OVERWORLD_GROUP);
    const netherFile = xinvPlayerFile(ENV, uuid, NETHER_GROUP);
    await waitFor(() => fs.existsSync(overworldFile) && fs.existsSync(netherFile), 'both group files written', 15000);
    expect(fs.readFileSync(overworldFile, 'utf8')).toContain('minecraft:diamond');
    expect(fs.readFileSync(overworldFile, 'utf8')).not.toContain('minecraft:shield');
    expect(fs.readFileSync(netherFile, 'utf8')).not.toContain('minecraft:shield');
});

test('a quick overworld -> nether -> overworld switch neither duplicates nor loses items', LOCAL_ONLY, async ({ player, server }) => {
    await sleep(1000);
    const home = spawnPos({ player });
    await player.giveItem('gold_ingot', 5);
    await expect(player).toContainItem('gold_ingot');

    // Both teleports go out back to back; the second switch starts before the first has finished.
    await Promise.all([
        toNether({ player, server }),
        toOverworld({ player, server }, home),
    ]);
    await sleep(3000);
    expect(countItem(player, 'gold_ingot')).toBe(5);

    player.chat('/xinv whoami');
    await expect(player).toHaveReceivedMessage(`Group: ${OVERWORLD_GROUP}`, { strict: true, timeout: 5000 });

    // The nether inventory did not receive the overworld's items.
    await sleep(600);
    await toNether({ player, server });
    await expect(player).toHaveReceivedMessage(`Inventory switched: ${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { timeout: 10000 });
    await sleep(500);
    expect(countItem(player, 'gold_ingot')).toBe(0);

    await sleep(600);
    await toOverworld({ player, server }, home);
    await expect(player).toHaveReceivedMessage(`Inventory switched: ${NETHER_GROUP} → ${OVERWORLD_GROUP}`, { timeout: 10000 });
    await sleep(500);
    expect(countItem(player, 'gold_ingot')).toBe(5);
});

test('dropping items while a switch is in flight does not duplicate them', LOCAL_ONLY, async ({ player, server }) => {
    await sleep(1000);
    await server.execute('kill @e[type=item]');
    const home = spawnPos({ player });
    await player.giveItem('diamond', 5);
    await expect(player).toContainItem('diamond');

    // Start the switch and keep throwing the diamond stack out meanwhile. Throws before the switch
    // starts land in the overworld; throws during it are refused; after it there are none to throw.
    const switching = toNether({ player, server });
    const deadline = Date.now() + 1500;
    while (Date.now() < deadline) {
        const stack = player.bot.inventory.items().find((i: { name: string }) => i.name === 'diamond');
        if (stack) {
            try {
                await player.bot.tossStack(stack);
            } catch {
                // A refused or superseded throw: the server put the stack back.
            }
        }
        await sleep(20);
    }
    await switching;
    await expect(player).toHaveReceivedMessage(`Inventory switched: ${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { timeout: 10000 });

    await sleep(600);
    await toOverworld({ player, server }, home);
    await expect(player).toHaveReceivedMessage(`Inventory switched: ${NETHER_GROUP} → ${OVERWORLD_GROUP}`, { timeout: 10000 });
    await sleep(1500);

    // Every diamond is either in the restored overworld inventory or on the ground, once.
    const total = countItem(player, 'diamond') + await diamondsOnTheGround(server);
    expect(total).toBe(5);
    await server.execute('kill @e[type=item]');
});
