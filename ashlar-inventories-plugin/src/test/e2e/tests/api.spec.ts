import * as fs from 'node:fs';
import { describe, expect, sleep, test, type TestContext } from '@plugwright/runner';
import { API_CONSUMER } from './support/environments.js';
import { offlineUuid, runFile, waitFor, xinvPlayerFile } from './support/run-dir.js';
import { spawnPos, toNether, toOverworld } from './support/worlds.js';

// The public API as another plugin sees it: api-consumer (compiled against ashlar-inventories-api
// only) makes the calls and writes answers and events to plugins/ApiConsumer/log.txt. Items are
// counted by the server.
type Ctx = Pick<TestContext, 'player' | 'server'>;

let calls = 0;

function environment(server: TestContext['server']): string {
    return server.platform === 'folia' || server.platform === 'spigot' ? server.platform : 'local';
}

function log(server: TestContext['server']): string[] {
    const file = runFile(environment(server), 'plugins', 'ApiConsumer', 'log.txt');
    return fs.existsSync(file) ? fs.readFileSync(file, 'utf8').split('\n').filter(Boolean) : [];
}

/** One API call from the console (Folia: the global thread) or, with asPlayer, from the bot; its answer. */
async function call({ player, server }: Ctx, what: string, asPlayer = false): Promise<string> {
    const id = `c${Date.now().toString(36)}-${++calls}`;
    if (asPlayer) player.chat(`/apiconsumer ${id} ${what}`);
    else await server.execute(`apiconsumer ${id} ${what}`);
    await waitFor(() => log(server).some(l => l.startsWith(`${id} `)), `an answer to '${what}'`, 15000);
    return log(server).find(l => l.startsWith(`${id} `))!.slice(id.length + 1);
}

/** The bot's events since line `from` of the log, without the player's name. */
function events({ player, server }: Ctx, from: number): string[] {
    const mine = `event ${player.username} `;
    return log(server).slice(from).filter(l => l.startsWith(mine)).map(l => l.slice(mine.length));
}

/** How many of a material the player has, counted on the server (Folia's /clear counts differently). */
async function has(ctx: Ctx, material: string): Promise<number> {
    return Number(await call(ctx, `has ${ctx.player.username} ${material.toUpperCase()}`, true));
}

describe.serial('the public API, called by another plugin', API_CONSUMER, () => {
    let home = { x: 0.5, y: 80, z: 0.5 };

    test('it is there when a depending plugin enables, and names the groups', async ({ player, server }) => {
        await sleep(1000);
        await player.makeOp();
        home = spawnPos({ player });
        expect(log(server)).toContain('available 2.0.0 same=true');
        expect(await call({ player, server }, 'groups')).toBe('2.0.0 nether,survival');
        expect(await call({ player, server }, `current ${player.username}`)).toBe('survival held=false');
    });

    test('a switch stores, exchanges and tells other plugins, on the player\'s thread and in order', async ({ player, server }) => {
        const ctx = { player, server };
        await player.giveItem('diamond', 5);
        expect(await has(ctx, 'diamond')).toBe(5);
        expect(await call(ctx, 'carried', true)).toBe('DIAMOND=5');

        const from = log(server).length;
        expect(await call(ctx, `switch ${player.username} nether`)).toBe('SWITCHED -');
        expect(await has(ctx, 'diamond')).toBe(0);
        expect(await call(ctx, `current ${player.username}`)).toBe('nether held=false');
        const heard = events(ctx, from);
        expect(heard.filter(e => /^(switch|save|change)/.test(e))).toEqual([
            'switch survival>nether PLUGIN DIAMOND=5 owner=true',
            'change survival>nether owner=true',
        ]);
        expect(heard.filter(e => e.includes('owner=false'))).toEqual([]);
        // The record another plugin reads, off the server threads.
        expect(await call(ctx, `stored ${player.username} survival`)).toBe('DIAMOND=5 main=false');

        await player.giveItem('netherrack', 3);
        expect(await has(ctx, 'netherrack')).toBe(3);
        expect(await call(ctx, `switch ${player.username} survival`)).toBe('SWITCHED -');
        expect([await has(ctx, 'diamond'), await has(ctx, 'netherrack')]).toEqual([5, 0]);
        expect(await call(ctx, `stored ${player.username} nether`)).toBe('NETHERRACK=3 main=false');
        expect(await call(ctx, `storedGroups ${player.username}`)).toBe('nether,survival');
    });

    test('a switch another plugin refuses moves nothing and says why', async ({ player, server }) => {
        const ctx = { player, server };
        await call(ctx, `veto ${player.username} on`);
        expect(await call(ctx, `switch ${player.username} nether`)).toBe('REFUSED vetoed');
        expect([await has(ctx, 'diamond'), await has(ctx, 'netherrack')]).toEqual([5, 0]);
        expect(await call(ctx, `current ${player.username}`)).toBe('survival held=false');
        await call(ctx, `veto ${player.username} off`);
        expect(await call(ctx, `switch ${player.username} nowhere`)).toBe('UNKNOWN_GROUP -');
        expect(await call(ctx, `switch ${player.username} survival`)).toBe('ALREADY_THERE -');
    });

    test('what a group takes away on leaving stays with the player when the switch is refused', async ({ player, server }) => {
        const ctx = { player, server };
        await server.execute('ashinv restrict survival strip add COBBLESTONE');
        try {
            await player.giveItem('cobblestone', 7);
            await call(ctx, `veto ${player.username} on`);
            expect(await call(ctx, `switch ${player.username} nether`)).toBe('REFUSED vetoed');
            expect([await has(ctx, 'cobblestone'), await has(ctx, 'diamond')]).toEqual([7, 5]);

            await call(ctx, `veto ${player.username} off`);
            expect(await call(ctx, `switch ${player.username} nether`)).toBe('SWITCHED -');
            expect(await call(ctx, `stored ${player.username} survival`)).toBe('DIAMOND=5 main=false');
            expect(await call(ctx, `switch ${player.username} survival`)).toBe('SWITCHED -');
            expect([await has(ctx, 'cobblestone'), await has(ctx, 'diamond')]).toEqual([0, 5]);
        } finally {
            await call(ctx, `veto ${player.username} off`);
            await server.execute('ashinv restrict survival strip remove COBBLESTONE');
        }
    });

    test('a call for a player from a thread that does not own them is refused (Folia)', async ({ player, server }) => {
        const answer = await call({ player, server }, `carriedOf ${player.username}`);
        expect(answer).toBe(server.platform === 'folia' ? 'threw IllegalStateException' : 'DIAMOND=5');
    });

    test('a lock and its end are told', async ({ player, server }) => {
        const ctx = { player, server };
        const from = log(server).length;
        expect(await call(ctx, `lock ${player.username}`)).toBe('true true');
        expect(await call(ctx, `unlock ${player.username}`)).toBe('true false');
        await waitFor(() => events(ctx, from).length >= 2, 'both lock events');
        expect(events(ctx, from).map(e => e.replace(/ owner=.*/, ''))).toEqual(['lock for the test', 'unlock PLUGIN']);
    });

    test('bulk clear leaves the inventory an online player holds, and asks other plugins first', async ({ player, server }) => {
        const ctx = { player, server };
        const id = offlineUuid(player.username);
        const nether = xinvPlayerFile(environment(server), id, 'nether');
        await waitFor(() => fs.existsSync(nether), 'the nether record on disk', 15000);

        await server.execute('ashinv bulk clear survival --confirm');
        await sleep(2000);
        expect(await has(ctx, 'diamond')).toBe(5);
        expect(await call(ctx, `stored ${player.username} survival`)).toBe('DIAMOND=5 main=false');

        await call(ctx, `veto ${player.username} on`);
        const from = log(server).length;
        await server.execute('ashinv bulk clear nether --confirm');
        await waitFor(() => log(server).slice(from).some(l => l.startsWith(`event modify ${id} nether async=true`) && l.endsWith('cancelled')), 'the refused change', 15000);
        await sleep(500);
        expect(await call(ctx, `stored ${player.username} nether`)).toBe('NETHERRACK=3 main=false');

        await call(ctx, `veto ${player.username} off`);
        await server.execute('ashinv bulk clear nether --confirm');
        await waitFor(() => !fs.existsSync(nether), 'the cleared record gone from disk', 15000);
        expect(await call(ctx, `stored ${player.username} nether`)).toBe('none main=false');
    });

    test('PlaceholderAPI answers under the new and the old identifier', async ({ player, server }) => {
        const ctx = { player, server };
        const ask = (text: string) => call(ctx, `placeholders ${player.username} ${text}`, true);
        expect(await ask('%ashinv_group%,%xinventories_group%,%ashinv_item_count%,%ashinv_locked%,%xinventories_version%'))
            .toMatch(/^survival,survival,[15],(false|no),2\.0\.0/i);
        await toNether(ctx);
        await expect(player).toHaveReceivedMessage('Inventory switched: survival → nether', { timeout: 10000 });
        expect(await ask('%ashinv_group%,%xinventories_group%')).toBe('nether,nether');
        await sleep(600);
        await toOverworld(ctx, home);
        await expect(player).toHaveReceivedMessage('Inventory switched: nether → survival', { timeout: 10000 });
        expect(await has(ctx, 'diamond')).toBe(5);
    });

    test('the audit log names the plugin that switched them', { timeoutMs: 60000 }, async ({ player }) => {
        // Entries are written out every 30 seconds.
        await sleep(31000);
        const marker = player.getMessageBufferIndex();
        player.chat(`/ashinv audit ${player.username}`);
        await expect(player).toHaveReceivedMessage(/ApiConsumer/, { since: marker, timeout: 10000 });
    });
});
