import { loadTimeoutMs, runLoad, test } from '@plugwright/runner';
import { loadActions } from '../support/load.js';

// Load run (plugwright test kit), run by ./gradlew e2eLoad: 25 bots (-Pplugwright.loadBots), each
// parked on a walled platform high above the spawn and made invulnerable as it joins, for 2
// minutes (-Pplugwright.loadDuration=<seconds>), while the PlugwrightKit helper samples tick rate,
// tick times (average and p95), heap and threads. The bots walk, look around, switch slots, run
// the commands players and staff use most (support/load.ts), and keep switching inventories:
// into the nether's group and back, and between gamemodes. It fails on the thresholds (at least
// 18 TPS, average tick under 50 ms, p95 under 100 ms, no disconnect, no bot death) and reports to
// build/reports/plugwright/kit/<environment>/load.md.
test('the bots keep the server healthy', { environments: ['local', 'folia', 'spigot'], timeoutMs: loadTimeoutMs('load') },
    async ctx => {
        await runLoad(ctx, { actions: loadActions(ctx.server) });
    });
