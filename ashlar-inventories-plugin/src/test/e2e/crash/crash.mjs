// Kills a real server at every step of an inventory switch and counts, on the server, what each
// player has after the restart. See docs/TESTING.md, "Crash tests".
//
//   node crash.mjs --server <jar> --plugin <jar> --helper <jar from helper/build.sh> --dir <new folder> --port <port>
//        [--storage sqlite|mysql|mariadb|postgresql --db host:port/name --db-user u --db-password p]
//        [--java <java>] [--heap 1500M] [--folia] [--only <case,...>] [--old]
//
// --old: --plugin is xInventories 1.x; only the control case runs, to show what it does.
// Every case: a player with 5 diamonds in "survival" and 3 emeralds in "nether". After the kill and
// the restart there must be exactly 5 and 3, each in its own group (or where the player had put them).
import * as fs from 'node:fs';
import * as path from 'node:path';
import { OTHER, Server, readArgs, sleep, storageConfig } from './harness.mjs';

const args = readArgs();
const server = new Server({ dir: path.resolve(args.dir), port: Number(args.port), jar: args.server, java: args.java, heap: args.heap, protocol: args.protocol });
const folder = args.old ? 'xInventories' : 'Ashlar-Inventories';

function moved(name) {
    const file = server.file('moved.txt');
    const totals = { diamond: 0, emerald: 0 };
    if (fs.existsSync(file)) {
        for (const line of fs.readFileSync(file, 'utf8').split('\n')) {
            const [who, what, amount] = line.split(' ');
            if (who === name) totals[what] += Number(amount);
        }
    }
    return totals;
}

/** What is wrong with [name]'s items, null when all 5 and 3 are there once, each in its group. */
async function judge(name) {
    await server.join(name);
    const first = await server.count(name);
    await server.switchTo(name, OTHER[first.world]);
    const second = await server.count(name);
    server.leave(name);
    const at = { [first.world]: first, [second.world]: second };
    const away = moved(name);
    const text = `world ${at.world.diamonds}d ${at.world.emeralds}e, nether ${at.world_nether.diamonds}d ${at.world_nether.emeralds}e, ` +
        `put away ${away.diamond}d ${away.emerald}e`;
    const right = at.world.diamonds + away.diamond === 5 && at.world_nether.diamonds === 0 &&
        at.world_nether.emeralds + away.emerald === 3 && at.world.emeralds === 0;
    return { right, text };
}

// Each: the players it needs, what happens before the server dies, and how it dies.
const cases = {};

cases['moved-after-the-save'] = {
    players: { MovedA: 'world', MovedB: 'world_nether' },
    run: async () => {
        await server.ck('move MovedA DIAMOND');
        await server.ck('move MovedB EMERALD');
        await server.kill();
    },
};
if (!args.old) {
    cases['moved-then-rejoined'] = {
        players: { Rejoin: 'world' },
        run: async () => {
            server.leave('Rejoin');
            await sleep(1500);
            await server.join('Rejoin');
            await server.ck('move Rejoin DIAMOND');
            await server.kill();
        },
    };
    // Folia has no PlayerChangedWorldEvent; the plugin notices the change a tick or more later there.
    const steps = ['world-change', 'tick-after-world-change', 'teleport', 'tick-after-teleport', 'InventorySwitchEvent',
        'GroupChangeEvent', 'tick-after-GroupChangeEvent', 'ticks-after-GroupChangeEvent', 'ms-3', 'ms-15', 'ms-40', 'ms-90',
    ].filter((step) => !(args.folia && step.includes('world-change')));
    let n = 0;
    for (const step of steps) {
        for (const file of step.startsWith('ms-') ? ['nosave'] : ['nosave', 'save']) {
            const name = `Step${n}`;
            const from = n++ % 2 === 0 ? 'world' : 'world_nether';
            cases[`${step}/${file}`] = {
                // The bystander put their items away in the same run: a kill during someone else's switch.
                players: { [name]: from, [`By${name}`]: 'world' },
                run: async () => {
                    await server.ck(`move By${name} DIAMOND`);
                    await server.ck(`arm ${name} ${step} ${file}`);
                    server.send(`ck tp ${name} ${OTHER[from]}`);
                    await server.ended();
                },
            };
        }
    }
    cases.quit = {
        players: { Quitter: 'world' },
        run: async () => {
            await server.ck('arm Quitter quit nosave');
            server.leave('Quitter');
            await server.ended();
        },
    };
    // Players in the middle of a switch leave in the moment the server stops: the disable must finish
    // their switch and save, not wait for a task the server will not run any more.
    for (const ms of [0, 15, 30, 50, 80, 120]) {
        const names = ['A', 'B', 'C', 'D'].map((letter) => `Exit${ms}${letter}`);
        cases[`stop-while-leaving/${ms}`] = {
            players: Object.fromEntries(names.map((name, i) => [name, i % 2 ? 'world' : 'world_nether'])),
            run: async () => {
                names.forEach((name, i) => server.send(`ck tp ${name} ${i % 2 ? 'world_nether' : 'world'}`));
                await sleep(ms);
                names.forEach((name) => server.leave(name));
                await server.stop();
                const hung = server.lines.find((line) => line.includes('Still saving or switching'));
                if (hung) { failed++; console.log(`WRONG  stop-while-leaving/${ms}: ${hung.slice(0, 200)}`); }
            },
        };
    }
    cases['clean-stop'] = { players: { Stopper: 'world_nether' }, run: () => server.stop() };
}

const wanted = args.only ? args.only.split(',') : Object.keys(cases);
let failed = 0;
try {
    server.prepare();
    server.configure(folder, `config-version: ${args.old ? 1 : 5}\nmetrics: false\n${storageConfig(args)}`);
    server.plugin(args.plugin, 'plugin.jar');
    server.plugin(args.helper, 'helper.jar');
    await server.start();
    for (const name of wanted) {
        const test = cases[name];
        for (const [player, world] of Object.entries(test.players)) await server.outfit(player, world);
        await test.run(server);
        for (const player of Object.keys(test.players)) server.leave(player);
        await server.start();
        for (const player of Object.keys(test.players)) {
            const { right, text } = await judge(player);
            if (!right) failed++;
            console.log(`${right ? 'ok    ' : 'WRONG '} ${name} ${player}: ${text}`);
        }
    }
    await server.stop();
} catch (error) {
    failed++;
    console.log(`BROKEN ${error.stack}`);
    if (server.process && !server.exited) await server.kill();
}
console.log(`${path.basename(args.server)} ${args.storage ?? 'sqlite'}: ${wanted.length} cases, ${failed} failed`);
process.exit(failed ? 1 : 0);
