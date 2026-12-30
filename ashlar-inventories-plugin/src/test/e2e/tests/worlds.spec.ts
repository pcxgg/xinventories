import * as fs from 'node:fs';
import { afterAll, describe, expect, sleep, test, type TestContext } from '@plugwright/runner';
import { EVERY_PLATFORM } from './support/environments.js';
import { call as api, has, state } from './support/api-consumer.js';
import { ENVIRONMENT, reloadXinv, runFile, serverFile, useXinvGroups, waitFor, writeRunFile } from './support/run-dir.js';
import { toNether, toOverworld } from './support/worlds.js';

// Together with Ashlar Worlds: it sets the world groups, says who may enter a world and has inventories
// stored before a teleport. standin-worlds stands in for it: it uses the same cross-plugin interface,
// from the console, and writes the answers to plugins/Ashlar-Worlds/log.txt. Items are counted by the
// server (api-consumer).
type Ctx = Pick<TestContext, 'player' | 'server'>;

const OVERWORLD = 'minecraft:overworld';
const NETHER = 'minecraft:the_nether';
let calls = 0;

function worldsLog(): string[] {
    const file = runFile(ENVIRONMENT, 'plugins', 'Ashlar-Worlds', 'log.txt');
    return fs.existsSync(file) ? fs.readFileSync(file, 'utf8').split('\n').filter(Boolean) : [];
}

async function worlds({ server }: Pick<Ctx, 'server'>, what: string): Promise<string> {
    const id = `w${Date.now().toString(36)}-${++calls}`;
    await server.execute(`standinworlds ${id} ${what}`);
    await waitFor(() => worldsLog().some(l => l.startsWith(`${id} `)), `an answer to '${what}'`, 15000);
    return worldsLog().find(l => l.startsWith(`${id} `))!.slice(id.length + 1);
}

/** The group whose inventory the player carries, once it is `group` and nothing is being switched. */
async function carries(ctx: Ctx, group: string): Promise<void> {
    const deadline = Date.now() + 15000;
    for (;;) {
        const now = await api(ctx, `current ${ctx.player.username}`);
        if (now === `${group} held=false`) return;
        if (Date.now() > deadline) throw new Error(`carries '${now}', not ${group}`);
        await sleep(250);
    }
}

const items = async (ctx: Ctx) => [await has(ctx, 'diamond'), await has(ctx, 'netherrack')];

/**
 * Waits until the player is in that world, for the client and then for the server. The client comes first:
 * Folia drops what a player says while a teleport takes them to another region.
 */
async function inWorld(ctx: Ctx, world: string): Promise<void> {
    const dimension = world === 'world_nether' ? 'the_nether' : 'overworld';
    await waitFor(() => ctx.player.bot.game.dimension.endsWith(dimension), `the client in ${dimension}`);
    await sleep(300);
    expect((await state(ctx)).world).toBe(world);
}

/** A stone platform at x,z of the overworld with the player on it; its centre. */
async function platform(ctx: Ctx, x: number, z: number): Promise<{ x: number; y: number; z: number }> {
    const centre = { x: x + 0.5, y: 100, z: z + 0.5 };
    await toOverworld(ctx, { ...centre, y: 110 });
    const near = () => Math.hypot(ctx.player.bot.entity.position.x - centre.x, ctx.player.bot.entity.position.z - centre.z) < 1.5;
    await waitFor(near, `bot above ${x} ${z}`);
    await api(ctx, `platform ${ctx.player.username} ${x},${z}`, true);
    await toOverworld(ctx, centre);
    await waitFor(() => near() && Math.abs(ctx.player.bot.entity.position.y - 100) < 0.6, `bot on the platform at ${x} ${z}`);
    await sleep(500);
    return centre;
}

/** groups.yml counts again and Ashlar Worlds asks nothing. */
async function alone(ctx: Ctx): Promise<void> {
    await worlds(ctx, 'gone');
    await worlds(ctx, 'withdraw');
    await sleep(1000);
    await ctx.server.execute('ashinv group confirm file');
    await sleep(500);
    useXinvGroups(ENVIRONMENT, 'split');
    await reloadXinv(ctx.player);
    await ctx.server.execute(`gamemode survival ${ctx.player.username}`);
}

describe.serial('world groups set by Ashlar Worlds', EVERY_PLATFORM, () => {
    let home = { x: 0, y: 0, z: 0 };
    afterAll(async ({ player, server }) => alone({ player, server }));

    test('groups.yml decides until Ashlar Worlds sets groups', async ({ player, server }) => {
        const ctx = { player, server };
        await sleep(1000);
        await player.makeOp();
        home = await platform(ctx, 80, 80);
        await carries(ctx, 'survival');
        await player.giveItem('diamond', 5);
        expect(await items(ctx)).toEqual([5, 0]);
        await toNether(ctx);
        await carries(ctx, 'nether');
        await player.giveItem('netherrack', 3);
        expect(await items(ctx)).toEqual([0, 3]);
        await sleep(600);
        await toOverworld(ctx, home);
        await carries(ctx, 'survival');
        expect(await items(ctx)).toEqual([5, 0]);
    });

    test('its groups count at once, for players who are online too, and nothing is lost', async ({ player, server }) => {
        const ctx = { player, server };
        expect(await worlds(ctx, 'define nether=world,world_nether')).toBe('ok');
        await carries(ctx, 'nether');
        expect(await items(ctx)).toEqual([0, 3]);
        expect(await api(ctx, `stored ${player.username} survival`)).toBe('DIAMOND=5 main=false');
        // One group now: the nether trip exchanges nothing.
        await toNether(ctx);
        await inWorld(ctx, 'world_nether');
        await sleep(1000);
        await carries(ctx, 'nether');
        expect(await items(ctx)).toEqual([0, 3]);
        await toOverworld(ctx, home);
        await inWorld(ctx, 'world');
    });

    test('which worlds a group has is changed in Ashlar Worlds only', async ({ player }) => {
        const before = fs.readFileSync(runFile(ENVIRONMENT, 'plugins', 'Ashlar-Inventories', 'groups.yml'), 'utf8');
        const marker = player.getMessageBufferIndex();
        player.chat('/ashinv world assign world survival');
        await expect(player).toHaveReceivedMessage('Ashlar Worlds decides which worlds share an inventory', { since: marker, timeout: 10000 });
        expect(fs.readFileSync(runFile(ENVIRONMENT, 'plugins', 'Ashlar-Inventories', 'groups.yml'), 'utf8')).toBe(before);
    });

    test('when it is gone, everybody keeps what they carry until an admin decides', async ({ player, server }) => {
        const ctx = { player, server };
        await worlds(ctx, 'withdraw');
        await sleep(1500);
        await carries(ctx, 'nether');
        expect(await items(ctx)).toEqual([0, 3]);
        await toNether(ctx);
        await inWorld(ctx, 'world_nether');
        await sleep(600);
        await toOverworld(ctx, home);
        await inWorld(ctx, 'world');
        await sleep(1000);
        await carries(ctx, 'nether');
        expect(await items(ctx)).toEqual([0, 3]);

        const marker = player.getMessageBufferIndex();
        player.chat('/ashinv group list');
        await expect(player).toHaveReceivedMessage('Held: Ashlar Worlds set the world groups and is not running', { since: marker, timeout: 10000 });
        player.chat('/ashinv group confirm file');
        await expect(player).toHaveReceivedMessage('groups.yml decides from now on', { since: marker, timeout: 10000 });
        await carries(ctx, 'survival');
        expect(await items(ctx)).toEqual([5, 0]);
        expect(await api(ctx, `stored ${player.username} nether`)).toBe('NETHERRACK=3 main=false');
    });

    test('its last groups can be kept instead, in groups.yml', async ({ player, server }) => {
        const ctx = { player, server };
        await worlds(ctx, 'define nether=world,world_nether');
        await carries(ctx, 'nether');
        await worlds(ctx, 'withdraw');
        await sleep(1500);
        const marker = player.getMessageBufferIndex();
        player.chat('/ashinv group confirm last');
        await expect(player).toHaveReceivedMessage('The last groups of Ashlar Worlds are in groups.yml', { since: marker, timeout: 10000 });
        await reloadXinv(player);
        await sleep(1000);
        await carries(ctx, 'nether');
        expect(await items(ctx)).toEqual([0, 3]);
    });

    test('a gamemode it takes care of is not enforced here as well', async ({ player, server }) => {
        const ctx = { player, server };
        useXinvGroups(ENVIRONMENT, 'state'); // the nether enforces creative
        await reloadXinv(player);
        await server.execute(`gamemode survival ${player.username}`);
        await worlds(ctx, 'define survival=world;nether=world_nether gamemode');
        await carries(ctx, 'survival');
        await toNether(ctx);
        await inWorld(ctx, 'world_nether');
        await carries(ctx, 'nether');
        await sleep(500);
        expect((await state(ctx)).gameMode).toBe('SURVIVAL');
        await toOverworld(ctx, home);
        await carries(ctx, 'survival');
        expect(await items(ctx)).toEqual([5, 0]);
    });
});

describe.serial('operations other PCX plugins use', EVERY_PLATFORM, () => {
    let first = { x: 0, y: 0, z: 0 };
    let elsewhere = first;
    afterAll(async ({ player, server }) => alone({ player, server }));

    test('whose inventory a player carries, and would carry elsewhere', async ({ player, server }) => {
        const ctx = { player, server };
        await sleep(1000);
        await player.makeOp();
        await alone(ctx);
        // Survival puts players back where they left it. Without the enforced creative, which has items of its own.
        writeRunFile(ENVIRONMENT, 'plugins/Ashlar-Inventories/groups.yml',
            fs.readFileSync(serverFile('groups-state.yml'), 'utf8').replace(/ *enforce-gamemode: CREATIVE\n/, ''));
        await reloadXinv(player);
        elsewhere = await platform(ctx, 100, 120);
        first = await platform(ctx, 120, 120);
        await carries(ctx, 'survival');
        await player.giveItem('diamond', 7);
        expect(await worlds(ctx, `of ${player.username}`)).toBe('{held=false, inventoryGroup=survival}');
        expect(await worlds(ctx, `wouldHold ${player.username} ${NETHER}`)).toBe('{inventoryGroup=nether}');
        expect(await worlds(ctx, `balance ${player.username} survival`)).toMatch(/^\{(balance=0(\.0+)?)?\}$/);
    });

    test('a hand-off stores what the player carries before they move', async ({ player, server }) => {
        const ctx = { player, server };
        await worlds(ctx, 'listen');
        const from = worldsLog().length;
        expect(await worlds(ctx, `prepare ${player.username} ${OVERWORLD} ${NETHER} true`)).toContain('ok=true');
        expect(await api(ctx, `stored ${player.username} survival`)).toBe('DIAMOND=7 main=false');
        expect(await items(ctx)).toEqual([7, 0]);
        expect(await worlds(ctx, `prepare ${player.username} ${OVERWORLD} minecraft:nowhere true`)).toContain('reason=unknown-world');

        await toNether(ctx);
        await carries(ctx, 'nether');
        expect(await has(ctx, 'diamond')).toBe(0);
        await waitFor(() => worldsLog().slice(from).some(l => l.startsWith('group ')), 'the change told');
        const told = worldsLog().slice(from).filter(l => l.startsWith('group '));
        expect(told.length).toBe(1);
        expect(told[0]).toMatch(/^group \{from=survival, player=[0-9a-f-]{36}, to=nether\}$/);
        const last = await worlds(ctx, `lastLocation ${player.username} survival`);
        expect(last).toContain('world=minecraft:overworld');
        expect(last).toContain('x=120.');
    });

    test('an exact arrival is not moved to the last location, the next one is', async ({ player, server }) => {
        const ctx = { player, server };
        expect(await worlds(ctx, `prepare ${player.username} ${NETHER} ${OVERWORLD} true`)).toContain('ok=true');
        await toOverworld(ctx, elsewhere);
        await carries(ctx, 'survival');
        await sleep(2000);
        expect(Math.abs((await state(ctx)).x - elsewhere.x)).toBeLessThan(1.5);
        expect(await items(ctx)).toEqual([7, 0]);

        const left = await platform(ctx, 150, 120);
        await toNether(ctx);
        await carries(ctx, 'nether');
        await sleep(600);
        await toOverworld(ctx, first);
        await carries(ctx, 'survival');
        await waitFor(() => Math.abs(player.bot.entity.position.x - left.x) < 1.5, 'back where they left the group');
        expect(await items(ctx)).toEqual([7, 0]);
    });

    test('/ashinv return asks whether the player may enter, and a no leaves them and their items where they are', async ({ player, server }) => {
        const ctx = { player, server };
        const left = await platform(ctx, 180, 120);
        await toNether(ctx);
        await carries(ctx, 'nether');
        await worlds(ctx, 'entry closed');
        await sleep(600);
        let marker = player.getMessageBufferIndex();
        player.chat('/ashinv return');
        await expect(player).toHaveReceivedMessage('This world is closed for the test', { since: marker, timeout: 10000 });
        expect(await worlds(ctx, 'entries')).toBe(`1 ${OVERWORLD} command`);
        expect((await state(ctx)).world).toBe('world_nether');
        await carries(ctx, 'nether');
        expect(await has(ctx, 'diamond')).toBe(0);
        expect(await api(ctx, `stored ${player.username} survival`)).toBe('DIAMOND=7 main=false');

        await worlds(ctx, 'entry open');
        marker = player.getMessageBufferIndex();
        player.chat('/ashinv return');
        await expect(player).toHaveReceivedMessage('Back at your last location in survival', { since: marker, timeout: 10000 });
        await carries(ctx, 'survival');
        expect(Math.abs((await state(ctx)).x - left.x)).toBeLessThan(1.5);
        expect(await items(ctx)).toEqual([7, 0]);
    });
});
