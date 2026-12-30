import * as fs from 'node:fs';
import { expect, KitHelper, sleep, test } from '@plugwright/runner';
import type { PlayerWrapper, ServerWrapper } from '@plugwright/runner';
import { runFile, serverFile, useXinvGroups, writeRunFile } from './support/run-dir.js';
import { NETHER_GROUP, OVERWORLD_GROUP, spawnPos, toNether, toOverworld } from './support/worlds.js';

// The two menus that hand real items over, the inventory editor and the confiscation vault, while
// something else happens to the same inventories. Every count is the server's own (the kit's
// helper: inventory, cursor and drops), and in every case the items there are at the end are the
// items there were at the start. Each case uses a material of its own.
const PLATFORMS_26_3 = { environments: ['local', 'folia', 'spigot'], timeoutMs: 10 * 60_000 };
const EDITOR_TITLE = /^Editing: /;
const VAULT_TITLE = 'Your Confiscated Items';

interface Click { slot: number; button: number; mode: number }

/** Writes a raw click for the bot's open window, as a modified client can. The server answers a wrong state by resending. */
function click(player: PlayerWrapper, { slot, button, mode }: Click): void {
    const bot = player.bot as unknown as { currentWindow: { id: number } | null; _client: { write(name: string, p: object): void } };
    if (!bot.currentWindow) return;
    bot._client.write('window_click', { windowId: bot.currentWindow.id, stateId: 0, slot, mouseButton: button, mode, changedSlots: [], cursorItem: undefined });
}

/** How many of [material] the player holds or has dropped nearby. */
async function has(helper: KitHelper, name: string, material: string): Promise<number> {
    const { inventory, cursor, drops } = await helper.snapshot(name);
    return [...inventory, cursor, ...drops]
        .filter(item => item && new RegExp(`(^|:)${material}$`, 'i').test(item.type))
        .reduce((sum, item) => sum + item!.amount, 0);
}

async function openEditor(helper: KitHelper, admin: PlayerWrapper, target: string, group: string): Promise<void> {
    await helper.sudo(admin.username, `xinv gui editor ${target} ${group}`);
    await admin.gui({ title: EDITOR_TITLE, timeout: 10000 });
    await sleep(400);
}

/** The editor slot that shows [material]. */
async function editorSlot(helper: KitHelper, admin: string, material: string): Promise<number> {
    const items = (await helper.snapshot(admin)).top?.items ?? [];
    const found = items.find(item => (item.slot ?? 99) < 36 && new RegExp(`(^|:)${material}$`, 'i').test(item.type));
    if (found?.slot === undefined) throw new Error(`no ${material} in the editor: ${JSON.stringify(items.slice(0, 5))}`);
    return found.slot;
}

/** An op admin on a walled floor of their own, and a target in survival. */
async function pair(ctx: { player: PlayerWrapper; server: ServerWrapper; createPlayer(): Promise<PlayerWrapper> }) {
    const helper = new KitHelper(ctx.server, 20_000);
    await ctx.player.makeOp();
    await helper.park(ctx.player.username, 6);
    const target = await ctx.createPlayer();
    await sleep(1000);
    await helper.reset(ctx.player.username);
    await ctx.server.execute(`clear ${target.username}`);
    return { helper, admin: ctx.player, target };
}

test('an edit of items the target used meanwhile is refused, and the admin keeps none of them', PLATFORMS_26_3, async ctx => {
    const { helper, admin, target } = await pair(ctx);
    await ctx.server.execute(`give ${target.username} gold_nugget 16`);
    await sleep(500);
    await openEditor(helper, admin, target.username, OVERWORLD_GROUP);
    click(admin, { slot: await editorSlot(helper, admin.username, 'gold_nugget'), button: 0, mode: 1 });
    await sleep(400);
    await expect(await has(helper, admin.username, 'gold_nugget')).toBe(16);
    await ctx.server.execute(`clear ${target.username} gold_nugget 1`);
    await helper.close(admin.username);
    await expect(admin).toHaveReceivedMessage('changed while you edited it', { timeout: 10000 });
    await sleep(500);
    await expect(await has(helper, admin.username, 'gold_nugget')).toBe(0);
    await expect(await has(helper, target.username, 'gold_nugget')).toBe(15);
});

test('an admin who disconnects with the editor open leaves the items where they were', PLATFORMS_26_3, async ctx => {
    const { helper, admin, target } = await pair(ctx);
    const second = await ctx.createPlayer();
    await second.makeOp();
    await ctx.server.execute(`give ${target.username} brick 16`);
    await sleep(500);
    await openEditor(helper, second, target.username, OVERWORLD_GROUP);
    click(second, { slot: await editorSlot(helper, second.username, 'brick'), button: 0, mode: 1 });
    await sleep(400);
    await expect(await has(helper, second.username, 'brick')).toBe(16);
    const name = second.username;
    second.bot.quit();
    await sleep(2500);
    // Whichever way the race between the save and the quit went, the items are in one place.
    const kept = await has(helper, target.username, 'brick');
    await openEditor(helper, admin, name, OVERWORLD_GROUP);
    const stored = ((await helper.snapshot(admin.username)).top?.items ?? [])
        .filter(item => (item.slot ?? 99) < 36 && /(^|:)brick$/i.test(item.type)).reduce((sum, item) => sum + item.amount, 0);
    await helper.close(admin.username);
    await expect(kept + stored).toBe(16);
});

test('only one admin edits a player at a time', PLATFORMS_26_3, async ctx => {
    const { helper, admin, target } = await pair(ctx);
    const second = await ctx.createPlayer();
    await second.makeOp();
    await openEditor(helper, admin, target.username, OVERWORLD_GROUP);
    await helper.sudo(second.username, `xinv gui editor ${target.username} ${OVERWORLD_GROUP}`);
    await expect(second).toHaveReceivedMessage('already editing', { timeout: 10000 });
    await helper.close(admin.username);
    await sleep(1000);
    await openEditor(helper, second, target.username, OVERWORLD_GROUP);
    await helper.close(second.username);
});

/** Park and Miller: the same clicks for the same seed. */
function random(seed: number): (below: number) => number {
    let state = seed;
    return below => (state = (state * 48271) % 2147483647) % below;
}

test('random clicks in the editor while the target moves items and changes worlds make and lose none', PLATFORMS_26_3, async ctx => {
    const { helper, admin, target } = await pair(ctx);
    const seed = Number(process.env.EDITOR_SEED ?? 20261229);
    const next = random(seed);
    const home = spawnPos({ player: target });
    const material = 'prismarine_shard';
    await ctx.server.execute(`give ${target.username} ${material} 200`);
    await helper.setSlot(admin.username, 9, material, 40);
    await sleep(700);
    const failures: string[] = [];
    let inNether = false;
    let outcomes = 0;
    for (let round = 0; round < 24; round++) {
        const group = next(4) === 0 ? (inNether ? OVERWORLD_GROUP : NETHER_GROUP) : (inNether ? NETHER_GROUP : OVERWORLD_GROUP);
        const since = admin.getMessageBufferIndex();
        await helper.sudo(admin.username, `xinv gui editor ${target.username} ${group}`);
        await sleep(600);
        const steps = 4 + next(8);
        const trip = next(3) === 0 ? next(steps) : -1;
        for (let step = 0; step < steps; step++) {
            const kinds: Click[] = [
                { slot: next(90), button: next(2), mode: 0 }, { slot: next(36), button: 0, mode: 0 }, { slot: next(90), button: 0, mode: 1 },
                { slot: next(90), button: next(9), mode: 2 }, { slot: next(36), button: 40, mode: 2 }, { slot: next(90), button: next(2), mode: 4 },
                { slot: next(90), button: 0, mode: 6 }, { slot: -999, button: next(2), mode: 0 },
            ];
            // Not "Clear Inventory": it deletes on purpose.
            const chosen = kinds[next(kinds.length)];
            if (chosen.slot !== 47) click(admin, chosen);
            // The target rearranges what they carry: half of a stack to another slot, by their own client.
            if (next(3) === 0) {
                const window = (target.bot as unknown as { inventory: { id: number }; _client: { write(n: string, p: object): void } });
                for (const slot of [9 + next(36), 9 + next(36)]) {
                    window._client.write('window_click', { windowId: 0, stateId: 0, slot, mouseButton: next(2), mode: 0, changedSlots: [], cursorItem: undefined });
                }
            }
            if (step === trip) {
                if (inNether) await toOverworld({ player: target, server: ctx.server }, home);
                else await toNether({ player: target, server: ctx.server });
                inNether = !inNether;
            }
            await sleep(60 + next(120));
        }
        await helper.close(admin.username);
        await helper.close(target.username);
        await sleep(1300);
        const said = await expect(admin).toHaveReceivedMessage(/saved/i, { since, timeout: 200 }).then(() => true, () => false);
        if (said) outcomes++;
        // Everything the target owns is in the group they are in, or stored in the other one.
        const carried = await has(helper, target.username, material);
        await helper.sudo(admin.username, `xinv gui editor ${target.username} ${inNether ? OVERWORLD_GROUP : NETHER_GROUP}`);
        await sleep(700);
        const view = await helper.snapshot(admin.username);
        const stored = (view.top?.items ?? []).filter(item => (item.slot ?? 99) < 36 && new RegExp(`(^|:)${material}$`, 'i').test(item.type))
            .reduce((sum, item) => sum + item.amount, 0);
        await helper.close(admin.username);
        const mine = await has(helper, admin.username, material);
        const total = carried + stored + mine;
        if (total !== 240) {
            failures.push(`round ${round} (seed ${seed}): ${total} instead of 240 (target ${carried}, stored ${stored}, admin ${mine})`);
            break;
        }
        await sleep(300);
    }
    console.log(`[item-menus] editor rounds with an outcome in chat: ${outcomes}`);
    await expect(failures).toEqual([]);
    // Clicks that were all refused would prove nothing.
    await expect(outcomes).toBeGreaterThan(5);
});

test('confiscated items go into the vault and come back once, and what does not fit stays there', PLATFORMS_26_3, async ctx => {
    const { player, server } = ctx;
    const environment = server.platform === 'paper' ? 'local' : server.platform!;
    const helper = new KitHelper(server, 20_000);
    const groups = 'plugins/Ashlar-Inventories/groups.yml';
    const restricted = fs.readFileSync(serverFile('groups.yml'), 'utf8').replace(/( {2}nether:\n)/,
        '$1    restrictions:\n      mode: BLACKLIST\n      on-violation: MOVE_TO_VAULT\n      blacklist:\n        - IRON_NUGGET\n');
    await expect(fs.existsSync(runFile(environment, groups))).toBe(true);
    await player.makeOp();
    await sleep(1000);
    const home = spawnPos({ player });
    try {
        writeRunFile(environment, groups, restricted);
        await helper.sudo(player.username, 'xinv reload');
        await expect(player).toHaveReceivedMessage('Configuration reloaded', { timeout: 15000 });
        await helper.reset(player.username);
        await helper.setSlot(player.username, 0, 'iron_nugget', 64);
        await helper.setSlot(player.username, 5, 'iron_nugget', 64);
        await toNether({ player, server });
        await expect(player).toHaveReceivedMessage('Inventory switched', { timeout: 10000 });
        await sleep(700);
        await toOverworld({ player, server }, home);
        await expect(player).toHaveReceivedMessage('→ survival', { timeout: 10000 });
        await sleep(700);
        await expect(await has(helper, player.username, 'iron_nugget')).toBe(0);

        // Room for one stack only.
        for (let slot = 0; slot < 36; slot++) await helper.setSlot(player.username, slot, 'stone', slot === 3 ? 0 : 64);
        await helper.sudo(player.username, 'xinv vault claim');
        await expect(player).toHaveReceivedMessage('stay in the vault', { timeout: 10000 });
        await expect(await has(helper, player.username, 'iron_nugget')).toBe(64);

        // The rest through the menu, clicked as fast as a client can.
        for (let slot = 10; slot < 20; slot++) await helper.setSlot(player.username, slot, 'stone', 0);
        await helper.sudo(player.username, 'xinv vault');
        await player.gui({ title: VAULT_TITLE, timeout: 10000 });
        for (let i = 0; i < 6; i++) click(player, { slot: i % 2 === 0 ? 0 : 46, button: 0, mode: 0 });
        await sleep(2000);
        await helper.close(player.username);
        await expect(await has(helper, player.username, 'iron_nugget')).toBe(128);
        await helper.sudo(player.username, 'xinv vault claim');
        await expect(player).toHaveReceivedMessage('no confiscated items', { timeout: 10000 });
        await expect(await has(helper, player.username, 'iron_nugget')).toBe(128);
    } finally {
        useXinvGroups(environment, 'split');
        await helper.sudo(player.username, 'xinv reload');
        await sleep(1500);
    }
});

test('a player reaches their own inventories from /ashinv mine', PLATFORMS_26_3, async ({ player, server }) => {
    await player.makeOp();
    const home = spawnPos({ player });
    await toNether({ player, server });
    await expect(player).toHaveReceivedMessage('Inventory switched', { timeout: 10000 });
    await player.giveItem('netherrack', 3);
    await sleep(700);
    await toOverworld({ player, server }, home);
    await expect(player).toHaveReceivedMessage('→ survival', { timeout: 10000 });
    player.chat('/ashinv mine');
    const mine = await player.gui({ title: 'My Inventories' });
    await mine.locator(i => i.displayName.includes('nether')).click();
    await player.gui({ title: 'Your nether inventory' });
    const shown = (await new KitHelper(server, 20_000).snapshot(player.username)).top?.items ?? [];
    await expect(shown.filter(item => /netherrack$/i.test(item.type)).map(item => item.amount)).toEqual([3]);
});
