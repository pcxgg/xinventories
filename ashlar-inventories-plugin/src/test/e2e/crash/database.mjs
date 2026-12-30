// A database that stops answering in the middle of a switch: its table locked, or the whole server
// frozen (SIGSTOP), with and without the Minecraft server being killed meanwhile.
//
//   node database.mjs --server <jar> --plugin <jar> --helper <jar from helper/build.sh> --dir <new folder> --port <port>
//        --storage mysql|mariadb --db host:port/name --db-user u --db-password p --db-pid <pid of that mariadbd>
//
// Needs the `mariadb` client. The database must be a throwaway one that only this run uses.
import { spawn } from 'node:child_process';
import * as path from 'node:path';
import { OTHER, Server, readArgs, sleep, storageConfig } from './harness.mjs';

const args = readArgs();
const pid = Number(args['db-pid']);
const [, host, dbPort, name] = /^(.+):(\d+)\/(.+)$/.exec(args.db);
const table = `${args.prefix ?? 'xinventories_'}player_data`;
const server = new Server({ dir: path.resolve(args.dir), port: Number(args.port), jar: args.server });

/** Holds the players' table for [seconds]; resolves once the lock is taken, with a promise of its end. */
async function lockTable(seconds) {
    const client = spawn('mariadb', ['--no-defaults', '-h', host, '-P', dbPort, '-u', args['db-user'], `-p${args['db-password']}`, '-N', '-n', name],
        { stdio: ['pipe', 'pipe', 'inherit'] });
    const over = new Promise((resolve) => client.on('exit', resolve));
    const locked = new Promise((resolve) => client.stdout.once('data', resolve));
    client.stdin.end(`LOCK TABLES ${table} WRITE; SELECT 'locked'; SELECT SLEEP(${seconds}); UNLOCK TABLES;\n`);
    await locked;
    return { over };
}

let failed = 0;
async function judge(what, player) {
    const first = await server.count(player);
    await server.switchTo(player, OTHER[first.world]);
    const second = await server.count(player);
    const at = { [first.world]: first, [second.world]: second };
    const right = at.world.diamonds === 5 && at.world.emeralds === 0 && at.world_nether.emeralds === 3 && at.world_nether.diamonds === 0;
    if (!right) failed++;
    console.log(`${right ? 'ok    ' : 'WRONG '} ${what}: world ${at.world.diamonds}d ${at.world.emeralds}e, nether ${at.world_nether.diamonds}d ${at.world_nether.emeralds}e`);
}

let stopped = false;
const freeze = (yes) => { process.kill(pid, yes ? 'SIGSTOP' : 'SIGCONT'); stopped = yes; };
try {
    server.prepare();
    server.configure('Ashlar-Inventories', `config-version: 5\nmetrics: false\n${storageConfig(args)}`);
    server.plugin(args.plugin, 'plugin.jar');
    server.plugin(args.helper, 'helper.jar');
    await server.start();

    await server.outfit('Waits', 'world');
    const lock = await lockTable(5);
    await server.ck('tp Waits world_nether');
    await sleep(1500);
    const held = await server.count('Waits');
    console.log(`       while the table is locked: ${held.world}, ${held.diamonds}d ${held.emeralds}e`);
    await lock.over;
    await sleep(2500);
    await judge('the table was locked during a switch', 'Waits');
    server.leave('Waits');

    await server.outfit('Killed', 'world');
    const second = await lockTable(6);
    await server.ck('tp Killed world_nether');
    await sleep(1500);
    await server.kill();
    server.leave('Killed');
    await second.over;
    await server.start();
    await server.join('Killed');
    await judge('killed while the write waited for the lock', 'Killed');
    server.leave('Killed');

    await server.outfit('Frozen', 'world_nether');
    freeze(true);
    await server.ck('tp Frozen world');
    await sleep(12000);
    const away = await server.count('Frozen');
    console.log(`       while the database is frozen: ${away.world}, ${away.diamonds}d ${away.emeralds}e`);
    freeze(false);
    await server.line(/Connected to \S+ storage after|bringing online players up to date/, 0, 90000).catch(() => console.log('       (it was never marked as lost)'));
    await sleep(3000);
    await judge('the database was frozen during a switch', 'Frozen');
    server.leave('Frozen');

    await server.outfit('Both', 'world');
    freeze(true);
    await server.ck('tp Both world_nether');
    await sleep(9000);
    await server.kill();
    server.leave('Both');
    freeze(false);
    await server.start();
    await server.join('Both');
    await judge('killed while the database was frozen', 'Both');
    await server.stop();
} catch (error) {
    failed++;
    console.log(`BROKEN ${error.stack}`);
}
if (stopped) freeze(false);
if (server.process && !server.exited) await server.kill();
console.log(`database: ${failed} failed`);
process.exit(failed ? 1 : 0);
