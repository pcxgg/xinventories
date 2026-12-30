// Two servers on one database and one Redis, the first on xInventories 1.3, the second on Ashlar
// Inventories, as while a network is upgraded server by server.
//
//   node network.mjs --server <jar> --old <xInventories 1.3 jar> --plugin <jar> --helper <jar from helper/build.sh> --dir <new folder>
//        --port <first of two ports> --redis-port <port> --storage mysql --db ... --db-user u --db-password p
//
// A player goes back and forth and spends an item on each server; what they carry must be exact on every arrival.
import * as fs from 'node:fs';
import * as path from 'node:path';
import { Server, readArgs, sleep, storageConfig } from './harness.mjs';

const args = readArgs();
const dir = path.resolve(args.dir);
if (fs.existsSync(dir)) throw new Error(`${dir} exists: give a new folder`);
const make = (name, port, jar, folder) => {
    const server = new Server({ dir: path.join(dir, name), port, jar: args.server });
    server.prepare();
    server.configure(folder, `metrics: false\n${storageConfig(args)}sync:\n  enabled: true\n  mode: REDIS\n  server-id: "${name}"\n` +
        `  redis:\n    host: "127.0.0.1"\n    port: ${args['redis-port']}\n`);
    server.plugin(jar, 'plugin.jar');
    server.plugin(args.helper, 'helper.jar');
    return server;
};
const servers = [
    make('old', Number(args.port), args.old, 'xInventories'),
    make('new', Number(args.port) + 1, args.plugin, 'Ashlar-Inventories'),
];
let failed = 0;
try {
    for (const server of servers) await server.start();
    let expected = 60;
    await servers[0].join('Rover');
    await servers[0].ck('give Rover DIAMOND 60');
    for (let crossing = 1; crossing <= 10; crossing++) {
        const from = servers[(crossing + 1) % 2];
        const to = servers[crossing % 2];
        from.leave('Rover');
        // Every other time at once, while the first server is still saving them.
        if (crossing % 3 === 0) await sleep(1500);
        await to.join('Rover');
        const { diamonds, world } = await to.count('Rover');
        const right = diamonds === expected;
        if (!right) failed++;
        console.log(`${right ? 'ok    ' : 'WRONG '} crossing ${crossing} to ${path.basename(to.dir)}: ${diamonds} of ${expected} diamonds in ${world}`);
        await to.ask(`clear Rover diamond 1`, /Removed 1|Cleared/);
        expected = diamonds - 1;
        await sleep(300);
    }
    for (const server of servers) await server.stop();
} catch (error) {
    failed++;
    console.log(`BROKEN ${error.stack}`);
}
for (const server of servers) if (server.process && !server.exited) await server.kill();
console.log(`mixed network: ${failed} failed`);
process.exit(failed ? 1 : 0);
