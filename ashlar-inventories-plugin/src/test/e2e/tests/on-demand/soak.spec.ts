import { loadTimeoutMs, runSoak, test } from '@plugwright/runner';
import { loadActions } from '../support/load.js';

// Soak run (plugwright test kit), run by ./gradlew e2eSoak: the load run's bots and loop
// (support/load.ts: the commands players and staff use most, and inventory switches between
// groups and gamemodes) for 30 minutes (-Pplugwright.soakDuration=<seconds>), sampled every 30 s
// after a full GC, ignoring the first minute. A run of 30 minutes or more with 20 samples judges
// the heap trend after GC: a steady climb (above 100 MB/hour, R² 0.5 or more, above zero with 95%
// confidence) fails it as a likely leak, anything else is flat. A shorter run checks the
// thresholds (TPS, tick times, disconnects, bot deaths) and reports the trend as INCONCLUSIVE.
test('the heap does not keep growing under load', { environments: ['local', 'folia', 'spigot'], timeoutMs: loadTimeoutMs('soak') },
    async ctx => {
        await runSoak(ctx, { actions: loadActions(ctx.server) });
    });
