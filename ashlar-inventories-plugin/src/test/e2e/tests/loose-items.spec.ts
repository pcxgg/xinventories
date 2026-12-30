import { expect, sleep, test, type TestContext } from '@plugwright/runner';
import { EVERY_PLATFORM } from './support/environments.js';
import { call, has, onTheGround, state } from './support/api-consumer.js';

// Items outside the inventory while it is saved: on the cursor and in the crafting grid. None may be
// lost and none may come along into another gamemode. Counted on the server.
type Player = TestContext['player'];
type Server = TestContext['server'];

/** Window slots of the player's own inventory: 1-4 the crafting grid, 36 the first hotbar slot. */
const GRID = 1;
const HOTBAR = 36;

/** 30 of an item, on the cursor or in the crafting grid; none left in the inventory. */
async function hold(player: Player, server: Server, where: 'cursor' | 'grid', item: string): Promise<void> {
    await server.execute(`clear ${player.username}`);
    await sleep(300);
    await player.giveItem(item, 30);
    await expect(player).toContainItem(item);
    await player.bot.clickWindow(HOTBAR, 0, 0);
    if (where === 'grid') await player.bot.clickWindow(GRID, 0, 0);
    await sleep(500);
    expect(await has({ player, server }, item)).toBe(0);
}

async function ready(player: Player, server: Server): Promise<void> {
    await sleep(1000);
    await player.makeOp();
    await server.execute(`gamemode survival ${player.username}`);
    await sleep(800);
}

// An item of its own for each case: what an earlier one left on the ground is not counted.
for (const [where, left, changed] of [['cursor', 'diamond', 'emerald'], ['grid', 'gold_ingot', 'iron_ingot']] as const) {
    test(`leaving with items ${where === 'cursor' ? 'on the cursor' : 'in the crafting grid'} loses none`, EVERY_PLATFORM, async ({ player, server }) => {
        await ready(player, server);
        await hold(player, server, where, left);
        await player.rejoin();
        // They lie where the player stood, as on a server without the plugin, and are picked up again.
        let carried = 0, lying = 0;
        for (let i = 0; i < 20 && carried !== 30; i++) {
            await sleep(500);
            carried = await has({ player, server }, left);
            lying = await onTheGround({ player, server }, left);
        }
        console.log(`LOOSE quit ${where}: carried ${carried} lying ${lying}`);
        expect(carried + lying).toBe(30);
    });

    test(`items ${where === 'cursor' ? 'on the cursor' : 'in the crafting grid'} stay in the gamemode they were in`, EVERY_PLATFORM, async ({ player, server }) => {
        await ready(player, server);
        await hold(player, server, where, changed);
        await server.execute(`gamemode creative ${player.username}`);
        await sleep(1500);
        expect((await state({ player, server })).gameMode).toBe('CREATIVE');
        // Anything still held comes into the inventory when the window is closed.
        player.bot.closeWindow(player.bot.inventory);
        await sleep(600);
        const creative = await has({ player, server }, changed) + await onTheGround({ player, server }, changed);
        await server.execute(`gamemode survival ${player.username}`);
        await sleep(1500);
        const survival = await has({ player, server }, changed);
        console.log(`LOOSE gamemode ${where}: creative ${creative} survival ${survival}`);
        expect([creative, survival]).toEqual([0, 30]);
    });
}

test('a template gives a filled shulker box as it was', EVERY_PLATFORM, async ({ player, server }) => {
    await ready(player, server);
    await server.execute(`clear ${player.username}`);
    await server.execute(`give ${player.username} minecraft:shulker_box[container=[{slot:0,item:{id:"minecraft:diamond",count:9}}]]`);
    await expect(player).toContainItem('shulker_box');
    expect(Number(await call({ player, server }, `boxed ${player.username} DIAMOND`, true))).toBe(9);
    const name = `box${Date.now().toString(36)}`;
    player.chat(`/xinv template create ${name}`);
    await sleep(1000);
    await server.execute('ashinv template reload');
    await server.execute(`clear ${player.username}`);
    await sleep(500);
    await server.execute(`ashinv template apply ${name} ${player.username}`);
    await expect(player).toContainItem('shulker_box');
    expect(Number(await call({ player, server }, `boxed ${player.username} DIAMOND`, true))).toBe(9);
    await server.execute(`ashinv template delete ${name}`);
});
