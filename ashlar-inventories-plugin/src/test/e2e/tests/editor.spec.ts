import { expect, itemKey, KitHelper, sleep, test } from '@plugwright/runner';
import type { ItemSnapshot, PlayerWrapper, PossessionSnapshot, ServerWrapper } from '@plugwright/runner';
import { NETHER_GROUP, OVERWORLD_GROUP, spawnPos, toNether, toOverworld } from './support/worlds.js';

// The inventory editor (/xinv gui editor <player> <group>) is the one menu that moves real items
// on purpose: an admin takes items out of a player's stored inventory and puts their own in. The
// GUI fuzzer (on-demand/fuzz.spec.ts) would rightly report every such move, so the editor is
// fuzzed here with its own rule: items move, none is made or lost. Every click type a client can
// send, against the stored items, the admin's own items, the armour placeholders and the control
// row, each followed by closing the editor (which saves) and opening it again: what the admin
// holds (inventory, cursor, items dropped nearby) plus what the editor shows in its 36 inventory
// slots is the same as before, item for item, and nothing of the editor's own (placeholders,
// buttons, fillers) ever ends up with the admin. "Clear Inventory" deletes the stored items by
// design and is not clicked.
const PLATFORMS_26_3 = { environments: ['local', 'folia', 'spigot'], timeoutMs: 15 * 60_000 };
const EDITOR_TITLE = /^Editing: /;
/** The editor's top inventory: 54 slots; the admin's inventory follows (main 54-80, hotbar 81-89). */
const TOP = 54;
const ADMIN_MAIN = (bukkitSlot: number) => TOP + bukkitSlot - 9;
const ADMIN_HOTBAR = (bukkitSlot: number) => TOP + 27 + bukkitSlot;
const OUTSIDE = -999;

interface Click { slot: number; button: number; mode: number }
type Step = Click | 'close';

const stateIds = new WeakMap<object, { id: number }>();

/** Writes one raw window_click for the bot's open window, as a modified client can. */
function click(player: PlayerWrapper, { slot, button, mode }: Click): void {
    const bot = player.bot as unknown as { currentWindow: { id: number } | null; inventory: { id: number }; _client: NodeJS.EventEmitter & { write(name: string, p: object): void } };
    let state = stateIds.get(bot);
    if (!state) {
        const tracked = { id: -1 };
        bot._client.on('window_items', (p: { stateId?: number }) => { if (p.stateId !== undefined) tracked.id = p.stateId; });
        bot._client.on('set_slot', (p: { stateId?: number }) => { if (p.stateId !== undefined) tracked.id = p.stateId; });
        stateIds.set(bot, tracked);
        state = tracked;
    }
    const window = bot.currentWindow ?? bot.inventory;
    // 26.3 sends hashed slots: the empty cursor is left out.
    bot._client.write('window_click', { windowId: window.id, stateId: state.id, slot, mouseButton: button, mode, changedSlots: [], cursorItem: undefined });
}

/** The editor's actions: each starts from 16 diamonds stored in slot [d] and the admin's probes. */
function actions(d: number, controls: number[]): Array<{ label: string; steps: Step[] }> {
    const dirt = ADMIN_MAIN(9);
    const free = ADMIN_MAIN(15);
    const list: Array<{ label: string; steps: Step[] }> = [
        { label: 'pick the diamonds up and put them in the admin\'s inventory', steps: [{ slot: d, button: 0, mode: 0 }, { slot: free, button: 0, mode: 0 }] },
        { label: 'shift-click the diamonds out', steps: [{ slot: d, button: 0, mode: 1 }] },
        { label: 'shift-click the admin\'s dirt in', steps: [{ slot: dirt, button: 0, mode: 1 }] },
        { label: 'put the admin\'s dirt on an empty editor slot', steps: [{ slot: dirt, button: 0, mode: 0 }, { slot: d + 1, button: 0, mode: 0 }] },
        { label: 'right-click half the diamonds and put them back one by one', steps: [{ slot: d, button: 1, mode: 0 }, { slot: d + 2, button: 1, mode: 0 }, { slot: free, button: 0, mode: 0 }] },
        { label: 'number key 3 on the diamonds', steps: [{ slot: d, button: 2, mode: 2 }] },
        { label: 'number key 1 on an empty editor slot (the admin\'s cobblestone)', steps: [{ slot: d + 1, button: 0, mode: 2 }] },
        { label: 'offhand swap on the diamonds', steps: [{ slot: d, button: 40, mode: 2 }] },
        { label: 'drop one diamond (Q)', steps: [{ slot: d, button: 0, mode: 4 }] },
        { label: 'drop the diamond stack (ctrl-Q)', steps: [{ slot: d, button: 1, mode: 4 }] },
        { label: 'double click collects the diamonds onto the cursor', steps: [{ slot: d, button: 1, mode: 0 }, { slot: free, button: 0, mode: 0 }, { slot: free, button: 0, mode: 0 }, { slot: free, button: 0, mode: 6 }, { slot: free, button: 0, mode: 0 }] },
        { label: 'left drag the dirt over two editor slots and the admin\'s', steps: [{ slot: dirt, button: 0, mode: 0 }, { slot: OUTSIDE, button: 0, mode: 5 }, { slot: d + 1, button: 1, mode: 5 }, { slot: d + 2, button: 1, mode: 5 }, { slot: free, button: 1, mode: 5 }, { slot: OUTSIDE, button: 2, mode: 5 }] },
        { label: 'right drag the dirt over editor slots', steps: [{ slot: dirt, button: 0, mode: 0 }, { slot: OUTSIDE, button: 4, mode: 5 }, { slot: d + 1, button: 5, mode: 5 }, { slot: d + 2, button: 5, mode: 5 }, { slot: OUTSIDE, button: 6, mode: 5 }, { slot: dirt, button: 0, mode: 0 }] },
        { label: 'pick the diamonds up and close the editor', steps: [{ slot: d, button: 0, mode: 0 }, 'close'] },
        { label: 'pick the dirt up and close the editor', steps: [{ slot: dirt, button: 0, mode: 0 }, 'close'] },
        { label: 'throw the diamonds out of the window', steps: [{ slot: d, button: 0, mode: 0 }, { slot: OUTSIDE, button: 0, mode: 0 }] },
    ];
    for (const slot of controls) {
        list.push({
            label: `every click on the editor's own slot ${slot}`,
            steps: [
                { slot, button: 0, mode: 0 }, { slot, button: 1, mode: 0 }, { slot, button: 0, mode: 1 },
                { slot, button: 0, mode: 2 }, { slot, button: 40, mode: 2 }, { slot, button: 0, mode: 4 },
                { slot, button: 1, mode: 4 }, { slot, button: 0, mode: 6 },
                { slot: dirt, button: 0, mode: 0 }, { slot, button: 0, mode: 0 }, { slot: dirt, button: 0, mode: 0 },
            ],
        });
    }
    return list;
}

/**
 * Item totals by complete data: what the admin holds (inventory, cursor, drops), the editor's slots
 * 0-35, and what the target carries in survival. The target may stand on the same platform, and
 * picks up what the admin throws their way: those items have moved, they are not lost.
 */
function totals(snapshot: PossessionSnapshot, target: PossessionSnapshot): { all: Map<string, number>; admin: Map<string, number> } {
    const all = new Map<string, number>();
    const admin = new Map<string, number>();
    const add = (into: Map<string, number>, item: ItemSnapshot | null | undefined) => {
        if (!item) return;
        into.set(itemKey(item), (into.get(itemKey(item)) ?? 0) + item.amount);
    };
    for (const item of [...snapshot.inventory, snapshot.cursor, ...snapshot.enderChest, ...snapshot.drops]) {
        add(admin, item);
        add(all, item);
    }
    for (const item of target.inventory) add(all, item);
    for (const item of snapshot.top?.items ?? []) {
        if ((item.slot ?? 99) < 36) add(all, item);
    }
    return { all, admin };
}

async function openEditor(helper: KitHelper, admin: PlayerWrapper, target: string): Promise<PossessionSnapshot> {
    await helper.sudo(admin.username, `xinv gui editor ${target} ${NETHER_GROUP}`);
    await admin.gui({ title: EDITOR_TITLE, timeout: 10000 });
    await sleep(500);
    return helper.snapshot(admin.username);
}

/** Gives [target] exactly 16 diamonds in the nether group's stored inventory, and leaves them in survival. */
async function seedTarget(server: ServerWrapper, target: PlayerWrapper, home: { x: number; y: number; z: number }): Promise<void> {
    await toNether({ player: target, server });
    await expect(target).toHaveReceivedMessage(`${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { timeout: 10000 });
    await server.execute(`clear ${target.username}`);
    await server.execute(`give ${target.username} diamond 16`);
    await sleep(700);
    await toOverworld({ player: target, server }, home);
    await expect(target).toHaveReceivedMessage(`${NETHER_GROUP} → ${OVERWORLD_GROUP}`, { timeout: 10000 });
    await sleep(700);
}

test('the inventory editor moves items between the stored inventory and the admin, and never makes or loses one',
    PLATFORMS_26_3, async ctx => {
        const { player: admin, server } = ctx;
        const helper = new KitHelper(server, 20_000);
        await admin.makeOp();
        // On the helper's walled floor high above the spawn: an item the admin drops stays within
        // reach of the snapshot (near the spawn it could fall into water or lava and be lost, which
        // once made this test fail for a reason that was not the editor's).
        await helper.park(admin.username, 6);
        const target = await ctx.createPlayer();
        await sleep(1000);
        const home = spawnPos({ player: target });

        await seedTarget(server, target, home);
        const first = await openEditor(helper, admin, target.username);
        const stored = (first.top?.items ?? []).filter(item => (item.slot ?? 99) < 36);
        const diamonds = stored.find(item => /diamond/i.test(item.type));
        if (!diamonds || diamonds.slot === undefined) throw new Error(`no diamonds in the editor: ${JSON.stringify(stored)}`);
        const own = (first.top?.items ?? []).filter(item => (item.slot ?? 0) >= 36 && !/Clear Inventory/.test(item.name ?? ''));
        const controls = own.map(item => item.slot!).filter((slot, index, all) => all.indexOf(slot) === index);
        await helper.close(admin.username);

        const failures: string[] = [];
        for (const action of actions(diamonds.slot, controls)) {
            await helper.reset(admin.username);
            await helper.setSlot(admin.username, 0, 'cobblestone', 16);
            await helper.setSlot(admin.username, 9, 'dirt', 16);
            await seedTarget(server, target, home);

            const before = totals(await openEditor(helper, admin, target.username), await helper.snapshot(target.username));
            for (const step of action.steps) {
                if (step === 'close') await helper.close(admin.username);
                else click(admin, step);
                await sleep(150);
            }
            await sleep(400);
            await helper.close(admin.username);
            await sleep(1500); // closing saves the edited record
            const after = totals(await openEditor(helper, admin, target.username), await helper.snapshot(target.username));
            await helper.close(admin.username);

            const keys = new Set([...before.all.keys(), ...after.all.keys()]);
            for (const key of keys) {
                if ((before.all.get(key) ?? 0) !== (after.all.get(key) ?? 0)) {
                    failures.push(`${action.label}: ${key} ${before.all.get(key) ?? 0} -> ${after.all.get(key) ?? 0}`);
                }
            }
            for (const key of after.admin.keys()) {
                if (!/diamond|cobblestone|dirt/i.test(key)) failures.push(`${action.label}: the admin got the editor's ${key}`);
            }
        }
        await expect(failures).toEqual([]);
    });
