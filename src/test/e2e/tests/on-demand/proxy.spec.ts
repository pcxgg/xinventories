import { expect, joinViaProxy, poll, proxyOf, sleep, test } from '@plugwright/runner';
import type { TestContext } from '@plugwright/runner';
import * as fs from 'node:fs';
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
