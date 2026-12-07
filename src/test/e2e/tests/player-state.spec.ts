import * as fs from 'node:fs';
import { afterAll, describe, expect, sleep, test, type TestContext } from '@plugwright/runner';
import { LOCAL_ONLY } from './support/environments.js';
import { NETHER_GROUP, OVERWORLD_GROUP, spawnPos, toNether, toOverworld } from './support/worlds.js';
import { countItem, offlineUuid, reloadXinv, useXinvGroups, waitFor, xinvPlayerFile } from './support/run-dir.js';

// 1.3.0 player state on a real server: the enforced gamemode, the last location per group
// (restored on entry and by /xinv return), the item format conversion command, and the
// self-service death restore.
const ENV = 'local';

type Player = TestContext['player'];
type Server = TestContext['server'];

/** True when the server has the bot in that gamemode. */
async function inGameMode(player: Player, server: Server, mode: string): Promise<boolean> {
    const out = await server.execute(`execute if entity @a[name=${player.username},gamemode=${mode}]`);
    return /passed/i.test(out);
}

/**
 * A 3x3 stone platform in the overworld with its centre at (x, 99, z); the bot stands at y 100.
 * The chunk is force-loaded first and the fill is repeated until the stone is really there: the
 * platforms are far from spawn, and a fill into a chunk that is not loaded yet does nothing.
 */
async function platform(server: Server, x: number, z: number): Promise<{ x: number; y: number; z: number }> {
    await server.execute(`execute in minecraft:overworld run forceload add ${x} ${z}`);
    const deadline = Date.now() + 15000;
    for (;;) {
        await server.execute(`execute in minecraft:overworld run fill ${x - 1} 99 ${z - 1} ${x + 1} 99 ${z + 1} minecraft:stone`);
        await server.execute(`execute in minecraft:overworld run fill ${x - 1} 100 ${z - 1} ${x + 1} 102 ${z + 1} minecraft:air`);
        const placed = await server.execute(`execute in minecraft:overworld if block ${x} 99 ${z} minecraft:stone`);
        if (/passed/i.test(placed)) break;
        if (Date.now() > deadline) throw new Error(`the platform at ${x} 99 ${z} was not placed (chunk not loaded?)`);
        await sleep(250);
    }
    return { x: x + 0.5, y: 100, z: z + 0.5 };
}

/**
 * Teleports the bot onto a platform made by platform() and waits until the server has it standing
 * there (on the ground at y 100), so a location saved afterwards is a safe one.
 */
async function standOn(player: Player, server: Server, pos: { x: number; y: number; z: number }): Promise<void> {
    await server.execute(`execute in minecraft:overworld run tp ${player.username} ${pos.x} ${pos.y} ${pos.z}`);
    const deadline = Date.now() + 10000;
    for (;;) {
        const onGround = await server.execute(`data get entity ${player.username} OnGround`);
        const there = await server.execute(
            `execute in minecraft:overworld if entity @a[name=${player.username},x=${pos.x},y=${pos.y},z=${pos.z},distance=..0.6]`
        );
        if (/\b1b\b/.test(onGround) && /passed/i.test(there)) return;
        if (Date.now() > deadline) throw new Error(`bot not standing at ${pos.x} ${pos.y} ${pos.z}: ${onGround} / ${there}`);
        await sleep(250);
    }
}

function near(player: Player, pos: { x: number; z: number }): boolean {
    const p = player.bot.entity.position;
    return Math.abs(p.x - pos.x) < 1.5 && Math.abs(p.z - pos.z) < 1.5;
}

/** Stages the 'state' groups (saved locations, creative enforced in the nether) and reloads. */
async function useStateGroups(player: Player): Promise<void> {
    await player.makeOp();
    useXinvGroups(ENV, 'state');
    await reloadXinv(player);
}

/** Back to the usual groups, survival mode, and no force-loaded chunks. */
async function resetState(player: Player, server: Server): Promise<void> {
    await server.execute(`gamemode survival ${player.username}`);
    await server.execute('execute in minecraft:overworld run forceload remove all');
    useXinvGroups(ENV, 'split');
    await reloadXinv(player);
}

describe.serial('enforced gamemode and /xinv return', LOCAL_ONLY, () => {
    let first = { x: 0, y: 0, z: 0 };

    afterAll(async ({ player, server }) => resetState(player, server));

    test('entering the nether puts the player in the gamemode it enforces', async ({ player, server }) => {
        await sleep(1000);
        await useStateGroups(player);
        first = await platform(server, 40, 40);
        await standOn(player, server, first);
        expect(await inGameMode(player, server, 'survival')).toBe(true);

        await toNether({ player, server });
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { timeout: 10000 });
        await sleep(500);
        expect(await inGameMode(player, server, 'creative')).toBe(true);
    });

    test('/xinv return takes the player back to where they left the overworld', async ({ player }) => {
        await sleep(600);
        const marker = player.getMessageBufferIndex();
        player.chat('/xinv return');
        await expect(player).toHaveReceivedMessage(`Back at your last location in ${OVERWORLD_GROUP}`, { since: marker, timeout: 10000 });
        await waitFor(() => near(player, first), `bot back at ${first.x} ${first.z}`, 10000);
        // The teleport's world change switches the inventory as usual.
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${NETHER_GROUP} → ${OVERWORLD_GROUP}`, { since: marker, timeout: 10000 });
        const status = player.getMessageBufferIndex();
        player.chat('/xinv whoami');
        await expect(player).toHaveReceivedMessage(`Group: ${OVERWORLD_GROUP}`, { strict: true, since: status, timeout: 5000 });
    });
});

// Independent of the block above: it sets up its own groups, start position and gamemode.
describe.serial('last location restored on re-entry (restore-location: always)', LOCAL_ONLY, () => {
    afterAll(async ({ player, server }) => resetState(player, server));

    test('entering the overworld again puts the player back where they left it', async ({ player, server }) => {
        await sleep(1000);
        await useStateGroups(player);
        // Start in the overworld, in survival, from wherever an earlier test left the bot. Coming
        // from the nether, the switch itself may restore an older overworld location, so the bot is
        // put on the start platform again once that settled.
        const start = await platform(server, 20, 20);
        await toOverworld({ player, server }, start);
        await sleep(1500);
        await standOn(player, server, start);
        await server.execute(`gamemode survival ${player.username}`);
        await sleep(600);

        const second = await platform(server, 60, 60);
        await standOn(player, server, second);

        const leave = player.getMessageBufferIndex();
        await toNether({ player, server });
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { since: leave, timeout: 10000 });
        await sleep(1000);
        // Arrive somewhere else in the overworld: the group puts the player back where they left it.
        const enter = player.getMessageBufferIndex();
        await toOverworld({ player, server }, start);
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${NETHER_GROUP} → ${OVERWORLD_GROUP}`, { since: enter, timeout: 10000 });
        await waitFor(() => near(player, second), `bot restored to ${second.x} ${second.z}`, 10000);
    });
});

describe.serial('item format conversion command', LOCAL_ONLY, () => {
    let home = { x: 0.5, y: 80, z: 0.5 };
    let uuid = '';

    afterAll(async ({ player }) => {
        const marker = player.getMessageBufferIndex();
        player.chat('/xinv itemformat migrate bukkit');
        await expect(player).toHaveReceivedMessage(/^Converted \d+/, { since: marker, timeout: 30000 });
    });

    test('migrate converts the stored records to paper-bytes and verify counts them', async ({ player, server }) => {
        await sleep(1000);
        await player.makeOp();
        useXinvGroups(ENV, 'split');
        await reloadXinv(player);
        uuid = offlineUuid(player.username);
        home = spawnPos({ player });
        await player.giveItem('lapis_lazuli', 7);
        await toNether({ player, server });
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { timeout: 10000 });
        await sleep(600);

        let marker = player.getMessageBufferIndex();
        player.chat('/xinv itemformat migrate paper-bytes');
        await expect(player).toHaveReceivedMessage(/^Converted [1-9]\d*, already paper-bytes \d+/, { since: marker, timeout: 30000 });
        const file = xinvPlayerFile(ENV, uuid, OVERWORLD_GROUP);
        await waitFor(() => fs.existsSync(file) && fs.readFileSync(file, 'utf8').includes('paper-bytes'), 'survival record in paper-bytes', 10000);

        marker = player.getMessageBufferIndex();
        player.chat('/xinv itemformat verify');
        await expect(player).toHaveReceivedMessage(/^\s*paper-bytes: [1-9]/, { since: marker, timeout: 30000 });
    });

    test('a converted record loads with every item', async ({ player, server }) => {
        await toOverworld({ player, server }, home);
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${NETHER_GROUP} → ${OVERWORLD_GROUP}`, { timeout: 10000 });
        await sleep(1000);
        expect(countItem(player, 'lapis_lazuli')).toBe(7);
    });
});

test('/xinv mine death gives back what was lost at the last death', LOCAL_ONLY, async ({ player, server }) => {
    await sleep(1000);
    await player.makeOp();
    useXinvGroups(ENV, 'split');
    await reloadXinv(player);
    // 26.x names the rule keep_inventory; the old keepInventory is rejected as an unknown rule.
    expect(await server.execute('gamerule keep_inventory false')).toMatch(/keep_inventory/);
    await server.execute('kill @e[type=item]');
    await player.giveItem('redstone', 9);
    await expect(player).toContainItem('redstone');

    await server.execute(`kill ${player.username}`);
    // The drops are lost (as if they despawned or burned) before anyone picks them up. Removed
    // at once, inside their 40-tick pickup delay: the bot respawns at a random point near spawn,
    // which can be where it died, and would otherwise pick its own drops up again.
    expect(await server.execute('kill @e[type=item]')).toMatch(/^Killed /);
    expect(await server.execute(`clear ${player.username} redstone 0`)).toMatch(/^No items were found/);
    // Respawned: @e (unlike @a) selects only living players.
    const respawnBy = Date.now() + 10000;
    while (!/passed/i.test(await server.execute(`execute if entity @e[type=player,name=${player.username}]`))) {
        if (Date.now() > respawnBy) throw new Error('bot did not respawn');
        await sleep(200);
    }
    await waitFor(() => countItem(player, 'redstone') === 0, 'no redstone on the respawned bot', 5000);

    const marker = player.getMessageBufferIndex();
    player.chat('/xinv mine death');
    await expect(player).toHaveReceivedMessage(/item stack\(s\) you lost at your last death are back/, { since: marker, timeout: 10000 });
    await sleep(500);
    expect(countItem(player, 'redstone')).toBe(9);

    // Once restored, the same death cannot be restored again.
    const again = player.getMessageBufferIndex();
    player.chat('/xinv mine death');
    await expect(player).toHaveReceivedMessage('There is nothing to restore from your last death', { since: again, timeout: 10000 });
});
