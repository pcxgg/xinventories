import { expect, test } from '@plugwright/runner';
import { EVERY_PLATFORM, PLATFORMS, SMOKE } from './support/environments.js';

/** RCON responses carry legacy § colour codes; tests assert on the plain text. */
const plain = (s: string) => s.replace(/§[0-9a-fk-orx]/gi, '');

// Server-side checks: the plugin enabled cleanly with the staged groups.yml and its console
// commands behave. Console commands go over RCON, so their output is the execute() response.

test('plugin enables with every service and the staged groups', SMOKE, async ({ server }) => {
    // Startup lines were logged before this test began, so read the log from the start.
    const fromStart = { since: 0, timeout: 15000 };
    await expect(server).toHaveReceivedMessage('[Ashlar-Inventories] Loaded 2 inventory groups', fromStart);
    await expect(server).toHaveReceivedMessage('[Ashlar-Inventories] YAML storage initialized successfully', fromStart);
    await expect(server).toHaveReceivedMessage('[Ashlar-Inventories] All services initialized', fromStart);
    await expect(server).not.toHaveReceivedMessage(/\[Ashlar-Inventories\].*(Failed to|Exception)/, { since: 0, timeout: 1000 });
});

// Every server and every row of the version matrix: the platform the plugin detected must be the
// one the environment runs (server.platform, from the environment's config), whatever the
// environment is called.
test('the plugin detects the platform the server runs', SMOKE, async ({ server }) => {
    const platform = server.platform;
    if (!platform || !(platform in PLATFORMS)) {
        throw new Error(`no platform known for this environment: ${platform}`);
    }
    await expect(server).toHaveReceivedMessage(`[Ashlar-Inventories] Running on ${PLATFORMS[platform]}`, { since: 0, timeout: 15000 });
});

test('console world list shows the nether in its own group', EVERY_PLATFORM, async ({ server }) => {
    const out = plain(await server.execute('ashinv world list'));
    expect(out).toContain('World Assignments');
    expect(out).toMatch(/world_nether → nether/);
    expect(out).toMatch(/world_the_end → survival/);
    expect(out).toMatch(/world → survival/);
});

test('console group info reports the configured worlds', EVERY_PLATFORM, async ({ server }) => {
    const out = plain(await server.execute('ashinv group info nether'));
    expect(out).toContain('Group: nether');
    expect(out).toContain('Worlds: world_nether');
});

test('player-only subcommand from console is rejected instead of crashing', EVERY_PLATFORM, async ({ server }) => {
    const out = plain(await server.execute('ashinv whoami'));
    expect(out).toContain('This command can only be run by players.');
    expect(out).not.toContain('An error occurred while executing the command.');
    await expect(server).not.toHaveReceivedMessage(/Error executing command whoami|ClassCastException/, { timeout: 1500 });
});
