import { expect, test } from '@plugwright/runner';
import { EVERY_PLATFORM } from './support/environments.js';

test('/ashinv help lists what the reader may run, by page', EVERY_PLATFORM, async ({ player }) => {
    player.chat('/ashinv help');
    await expect(player).toHaveReceivedMessage(/\/ashinv help, page 1 of \d+/);
    // reload is the first subcommand; admin-only entries are filtered out of a regular player's help.
    await expect(player).not.toHaveReceivedMessage('Reload configuration files', { timeout: 1000 });
});

test('an op sees admin subcommands in /ashinv help', EVERY_PLATFORM, async ({ player }) => {
    await player.makeOp();
    player.chat('/ashinv help');
    await expect(player).toHaveReceivedMessage('Reload configuration files');
});

// The names of xInventories 1.x stay for one major version.
for (const name of ['ashinv', 'xinventories', 'xinv', 'xi']) {
    test(`/${name} runs the command`, EVERY_PLATFORM, async ({ player }) => {
        player.chat(`/${name} whoami`);
        await expect(player).toHaveReceivedMessage('Group: survival', { strict: true });
    });
}

test('unknown subcommand points the player back to the help', EVERY_PLATFORM, async ({ player }) => {
    player.chat('/ashinv definitelynotacommand');
    await expect(player).toHaveReceivedMessage(/Unknown subcommand\. Type \/ashinv help for the list\.|Incorrect argument for command/);
});

test('non-op is denied /ashinv reload', EVERY_PLATFORM, async ({ player, server }) => {
    player.chat('/ashinv reload');
    await expect(player).toHaveReceivedMessage("You don't have permission to do this.");
    await expect(player).not.toHaveReceivedMessage('Configuration reloaded successfully!', { timeout: 1500 });
});

test('op can /ashinv reload and groups survive the reload', EVERY_PLATFORM, async ({ player }) => {
    await player.makeOp();
    player.chat('/ashinv reload');
    await expect(player).toHaveReceivedMessage('Configuration reloaded successfully!', { timeout: 10000 });

    const marker = player.getMessageBufferIndex();
    player.chat('/ashinv group list');
    await expect(player).toHaveReceivedMessage('Inventory Groups', { since: marker });
    await expect(player).toHaveReceivedMessage('nether (1 worlds)', { since: marker });
    await expect(player).toHaveReceivedMessage('survival (2 worlds)', { since: marker });
});

test('/ashinv whoami reports the overworld group', EVERY_PLATFORM, async ({ player }) => {
    player.chat('/ashinv whoami');
    await expect(player).toHaveReceivedMessage('Inventory Status');
    await expect(player).toHaveReceivedMessage('World: world', { strict: true });
    await expect(player).toHaveReceivedMessage('Group: survival', { strict: true });
});
