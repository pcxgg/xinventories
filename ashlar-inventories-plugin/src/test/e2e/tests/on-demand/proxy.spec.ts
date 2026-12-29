import { expect, joinViaProxy, poll, proxyOf, sleep, test } from '@plugwright/runner';
import type { TestContext } from '@plugwright/runner';
import * as fs from 'node:fs';
import { redisUp, startRedis, stopRedis } from '../support/redis.js';
import { countItem, runFile, waitFor } from '../support/run-dir.js';

// Proxy specs (plugwright test kit), run by ./gradlew plugwrightTestProxy: a real Velocity with the
// xInventories companion (velocity-companion) in front of two backends, lobby (Paper 26.3) and
// survival (Folia 26.3), that keep inventories in one MySQL database (a throwaway MariaDB) and hand
// players over through network sync on a throwaway Redis, with sync.proxy-companion on.
const PROXY = { environments: ['proxyVelocity'], timeoutMs: 120_000 };

const plain = (text: string) => text.replace(/§[0-9a-fk-orx]/gi, '');

/** Runs [command] on [backend]'s console until its reply contains [expected]. */
async function backendSays(ctx: TestContext, backend: string, command: string, expected: string): Promise<string> {
    let last = '';
    return poll(async () => {
        last = plain(await proxyOf(ctx).backend(backend).execute(command));
        return last.includes(expected) ? last : undefined;
    }, { timeout: 30_000, interval: 1_000, message: () => `${backend}: /${command} never said "${expected}"; last: ${last}` });
}

test('Velocity runs the companion and both backends run xInventories on the shared database with sync', PROXY, async ctx => {
    const proxy = proxyOf(ctx);
    // The proxy's own log, not `velocity plugins`: Velocity 3.4.0 answers that with "Plugins: <arg:0>".
    const log = runFile('proxyVelocity', '..', 'proxy', 'logs', 'latest.log');
    await waitFor(() => fs.existsSync(log) && /Loaded plugin xinventories-companion /.test(fs.readFileSync(log, 'utf8')),
        'Velocity loaded the companion');
    for (const backend of proxy.backends) {
        await backendSays(ctx, backend, 'xinv status', 'MYSQL, connected');
        await backendSays(ctx, backend, 'xinv sync status', `Server ID: ${backend}`);
    }
});

test('a player who switches servers through the proxy takes their inventory along, both ways', PROXY, async ctx => {
        const proxy = proxyOf(ctx);
        const [lobby, survival] = proxy.backends;
        const { player, backend } = await joinViaProxy(ctx);
        await expect(backend).toBe(lobby);
        await sleep(1500);
        await proxy.backend(lobby).execute(`give ${player.username} diamond 5`);
        await waitFor(() => countItem(player, 'diamond') === 5, 'five diamonds on the lobby');

        await proxy.switchServer(player, survival);
        await proxy.expectOn(player, survival);
        // The server left was told by the companion and saved the player as the switch started.
        await waitFor(() => countItem(player, 'diamond') === 5, 'the five diamonds on survival, from the shared database', 20_000);

        await proxy.backend(survival).execute(`give ${player.username} emerald 2`);
        await waitFor(() => countItem(player, 'emerald') === 2, 'two emeralds on survival');
        await sleep(1000);

        await proxy.switchServer(player, lobby, { via: 'console' });
        await proxy.expectOn(player, lobby);
        await waitFor(() => countItem(player, 'diamond') === 5 && countItem(player, 'emerald') === 2,
            'diamonds and emeralds back on the lobby', 20_000);
        await sleep(1000);
        expect(countItem(player, 'diamond')).toBe(5);
        expect(countItem(player, 'emerald')).toBe(2);
    });

// The paths where network sync could lose or double an inventory, each on the real network: two
// servers saving and loading one player at the same moment, Redis going away and coming back, and
// a server stopping while a player switches away from it. Each checks the exact item counts after
// the player has crossed over, and again after a further switch, so nothing is lost or doubled.

/** Waits until the bot holds exactly [counts] (item to amount), then checks they stay so for a second. */
async function holdsExactly(player: TestContext['player'], counts: Record<string, number>, what: string, timeoutMs = 20_000): Promise<void> {
    const matches = () => Object.entries(counts).every(([item, n]) => countItem(player, item) === n);
    await waitFor(matches, `${what}: ${JSON.stringify(counts)}`, timeoutMs);
    await sleep(1000);
    for (const [item, n] of Object.entries(counts)) expect(countItem(player, item)).toBe(n);
}

test('switching back and forth at once, so that both servers save and load the player together, loses and doubles nothing',
    { ...PROXY, timeoutMs: 240_000 }, async ctx => {
        const proxy = proxyOf(ctx);
        const [lobby, survival] = proxy.backends;
        const { player } = await joinViaProxy(ctx);
        await sleep(1500);
        // Each crossing starts right after an item was given on the server left, so its save on
        // the way out runs while the other server loads and saves the player on the way in.
        for (let round = 1; round <= 6; round++) {
            const from = round % 2 === 1 ? lobby : survival;
            const to = from === lobby ? survival : lobby;
            await proxy.backend(from).execute(`give ${player.username} gold_nugget 3`);
            await waitFor(() => countItem(player, 'gold_nugget') === 3 * round, `${3 * round} gold nuggets on ${from}`);
            await proxy.switchServer(player, to);
            await holdsExactly(player, { gold_nugget: 3 * round }, `round ${round}, on ${to}`);
        }
    });

// Inventory saves write the group's balance as the server has it in memory. A balance changed on
// the other server (earned there, or set there by staff while the player is here) must not be put
// back to the older one by a save here. Balance changes are written a second after they are made.
test('a balance changed on the other server is never written back to the older one by a save here',
    { ...PROXY, timeoutMs: 180_000 }, async ctx => {
        const proxy = proxyOf(ctx);
        const [lobby, survival] = proxy.backends;
        const { player } = await joinViaProxy(ctx);
        const name = player.username;
        await sleep(1500);
        await backendSays(ctx, lobby, `xinv balance set ${name} survival 100`, 'to $100.00');
        await sleep(2500);

        // On survival the balance becomes 250; the lobby still remembers 100.
        await proxy.switchServer(player, survival);
        await proxy.expectOn(player, survival);
        await backendSays(ctx, survival, `xinv balance ${name} survival`, ': $100.00');
        await backendSays(ctx, survival, `xinv balance set ${name} survival 250`, 'to $250.00');
        await sleep(2500);
        await proxy.switchServer(player, lobby);
        await proxy.expectOn(player, lobby);
        await backendSays(ctx, lobby, `xinv balance ${name} survival`, ': $250.00');

        // Staff on survival set the balance of the player, who is on the lobby; then the lobby saves them.
        await backendSays(ctx, survival, `xinv balance set ${name} survival 400`, 'to $400.00');
        await sleep(2500);
        await proxy.backend(lobby).execute(`xinv save ${name}`);
        await sleep(1500);
        await backendSays(ctx, lobby, `xinv balance ${name} survival`, ': $400.00');
        // Survival hears of the lobby's save and reads the balance again: still 400.
        await backendSays(ctx, survival, `xinv balance ${name} survival`, ': $400.00');
        await proxy.switchServer(player, survival);
        await proxy.expectOn(player, survival);
        await sleep(1500);
        await backendSays(ctx, survival, `xinv balance ${name} survival`, ': $400.00');
    });

/** Waits until [backend] has had a heartbeat from [other] within the last few seconds. */
async function hearsFrom(ctx: TestContext, backend: string, other: string): Promise<void> {
    let last = '';
    await poll(async () => {
        last = plain(await proxyOf(ctx).backend(backend).execute('xinv sync servers'));
        const seen = new RegExp(`${other} - \\d+ players, last seen (\\d+)s ago`).exec(last);
        return seen && Number(seen[1]) <= 8 ? true : undefined;
    }, { timeout: 60_000, interval: 1_000, message: () => `${backend} never heard from ${other} again; last: ${last}` });
}

// Redis away means no server can take a player's network lock, so none can tell whether the
// server they left has finished saving them: a switch is refused (the player is kicked from the
// server they tried, and Velocity puts them back where they were, whose lock they still hold),
// rather than loading an inventory that may be older. Players stay where they are and keep
// playing. Once Redis is back, sync resumes by itself and switches work again. Each server says
// once, at WARNING, that it lost Redis and once that it is back; nothing from xInventories may be
// logged at ERROR meanwhile. The one line allowed is Jedis's own warning about its broken pooled
// connection, with its stack trace: since 2.0 the libraries log straight to the server's logger.
test('Redis goes away and comes back: nothing is lost or doubled, a switch meanwhile is refused, and sync resumes by itself',
    { ...PROXY, timeoutMs: 300_000, allowErrors: [
        /\[redis\.clients\.jedis\.JedisFactory\] Error while validating pooled Jedis object\./,
    ] }, async ctx => {
        const proxy = proxyOf(ctx);
        const [lobby, survival] = proxy.backends;
        let { player } = await joinViaProxy(ctx);
        await sleep(1500);
        // On both servers once before the outage, so each has the player's records cached.
        await proxy.backend(lobby).execute(`give ${player.username} diamond 4`);
        await waitFor(() => countItem(player, 'diamond') === 4, 'four diamonds on the lobby');
        await proxy.switchServer(player, survival);
        await holdsExactly(player, { diamond: 4 }, 'on survival before the outage');
        await proxy.backend(survival).execute(`give ${player.username} iron_ingot 5`);
        await waitFor(() => countItem(player, 'iron_ingot') === 5, 'five iron ingots on survival');
        await proxy.switchServer(player, lobby);
        await holdsExactly(player, { diamond: 4, iron_ingot: 5 }, 'on the lobby before the outage');

        await stopRedis();
        await proxy.backend(lobby).execute(`give ${player.username} emerald 2`);
        await waitFor(() => countItem(player, 'emerald') === 2, 'two emeralds on the lobby, Redis down');
        // The switch is refused: survival cannot take the lock (it waits its 10 s for it).
        const name = player.username;
        player.bot.chat(`/server ${survival}`);
        await sleep(15_000);
        // Back on the lobby (Velocity's fallback) or disconnected: either way, on the lobby again
        // with exactly what they had.
        if (!player.bot.entity || (await proxy.whereIs(name)) !== lobby) {
            if ((await proxy.whereIs(name)) === null) {
                player = await ctx.createPlayer({ username: name });
            }
            await proxy.expectOn(name, lobby, 30_000);
        }
        await holdsExactly(player, { diamond: 4, iron_ingot: 5, emerald: 2 }, 'on the lobby after the refused switch', 40_000);

        await startRedis();
        expect(await redisUp()).toBe(true);
        // Sync resumes by itself: each server hears the other's heartbeat again, which only
        // arrives through a working subscription.
        await hearsFrom(ctx, lobby, survival);
        await hearsFrom(ctx, survival, lobby);
        await proxy.backend(lobby).execute(`give ${name} coal 7`);
        await waitFor(() => countItem(player, 'coal') === 7, 'seven coal on the lobby, Redis back');
        await proxy.switchServer(player, survival);
        await holdsExactly(player, { diamond: 4, iron_ingot: 5, emerald: 2, coal: 7 }, 'on survival after the outage');
        await proxy.backend(survival).execute(`give ${name} quartz 1`);
        await waitFor(() => countItem(player, 'quartz') === 1, 'a quartz on survival');
        await proxy.switchServer(player, lobby);
        await holdsExactly(player, { diamond: 4, iron_ingot: 5, emerald: 2, coal: 7, quartz: 1 }, 'on the lobby after the outage');
    });

// Last in the file: the lobby does not come back. The lobby stops while the player is switching
// away from it to survival: its save on the way out races its own shutdown.
test('a server that stops while the player switches away from it loses and doubles nothing',
    { ...PROXY, timeoutMs: 180_000 }, async ctx => {
        const proxy = proxyOf(ctx);
        const [lobby, survival] = proxy.backends;
        const { player } = await joinViaProxy(ctx);
        await sleep(1500);
        await proxy.backend(lobby).execute(`give ${player.username} lapis_lazuli 9`);
        await waitFor(() => countItem(player, 'lapis_lazuli') === 9, 'nine lapis on the lobby');
        await proxy.switchServer(player, survival);
        await holdsExactly(player, { lapis_lazuli: 9 }, 'on survival');
        await proxy.switchServer(player, lobby);
        await holdsExactly(player, { lapis_lazuli: 9 }, 'back on the lobby');
        await proxy.backend(lobby).execute(`give ${player.username} redstone 6`);
        await waitFor(() => countItem(player, 'redstone') === 6, 'six redstone on the lobby');

        // The lobby's console is gone once it stops, so where the player is, is asked of survival.
        const onSurvival = (name: string) => poll(async () =>
            plain(await proxy.backend(survival).execute('list')).includes(name) ? true : undefined,
        { timeout: 40_000, interval: 250, message: `${name} never reached survival` });
        player.bot.chat(`/server ${survival}`);
        await sleep(50);
        await proxy.backend(lobby).execute('stop').catch(() => '');
        await onSurvival(player.username);
        await holdsExactly(player, { lapis_lazuli: 9, redstone: 6 }, 'on survival after the lobby stopped', 40_000);
        // And from the database, not only from what survival had cached on the way in.
        await proxy.backend(survival).execute('xinv cache clear');
        player.bot.quit();
        await sleep(2000);
        const again = await ctx.createPlayer({ username: player.username });
        await onSurvival(again.username);
        await holdsExactly(again, { lapis_lazuli: 9, redstone: 6 }, 'after a relog onto survival', 40_000);
    });
