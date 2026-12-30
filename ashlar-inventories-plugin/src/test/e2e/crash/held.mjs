// Ashlar Worlds set the world groups and is gone at the next start: nobody may be switched until an
// admin says which groups count, and nothing may be lost.
//
//   node held.mjs --server <jar> --plugin <jar> --helper <jar from helper/build.sh> --worlds <standin-worlds jar> --dir <new folder> --port <port>
import * as fs from 'node:fs';
import * as path from 'node:path';
import { Server, readArgs, sleep, storageConfig } from './harness.mjs';

const args = readArgs();
const server = new Server({ dir: path.resolve(args.dir), port: Number(args.port), jar: args.server });
let failed = 0;

async function expect(what, world, diamonds, emeralds) {
    const now = await server.count('Holder');
    const right = now.world === world && now.diamonds === diamonds && now.emeralds === emeralds;
    if (!right) failed++;
    console.log(`${right ? 'ok    ' : 'WRONG '} ${what}: ${now.diamonds}d ${now.emeralds}e in ${now.world}`);
}

server.prepare();
server.configure('Ashlar-Inventories', `metrics: false\n${storageConfig(args)}`);
server.plugin(args.plugin, 'plugin.jar');
server.plugin(args.helper, 'helper.jar');
server.plugin(args.worlds, 'worlds.jar');
try {
    await server.start();
    await server.outfit('Holder', 'world');
    await expect('groups.yml decides', 'world', 5, 0);
    await server.ask('standinworlds a define nether=world,world_nether', /Ashlar Worlds decides which worlds share an inventory/);
    await sleep(2000);
    await expect('Ashlar Worlds put both worlds into one group', 'world', 0, 3);
    server.leave('Holder');
    await sleep(1500);
    await server.stop();

    fs.rmSync(server.file('plugins', 'worlds.jar'));
    await server.start();
    await server.line(/Ashlar Worlds set the world groups and is not running/, 0, 30000);
    await server.join('Holder');
    await expect('without it, after a restart', 'world', 0, 3);
    await server.switchTo('Holder', 'world_nether');
    await expect('in the nether', 'world_nether', 0, 3);
    await server.switchTo('Holder', 'world');
    await expect('and back', 'world', 0, 3);
    await server.ask('ashinv group confirm file', /groups\.yml decides/);
    await sleep(2000);
    await expect('an admin chose groups.yml', 'world', 5, 0);
    await server.switchTo('Holder', 'world_nether');
    await expect('the nether is a group of its own again', 'world_nether', 0, 3);
    server.leave('Holder');
    await server.stop();

    await server.start();
    await server.join('Holder');
    await server.switchTo('Holder', 'world');
    await expect('the choice holds after a restart', 'world', 5, 0);
    await server.stop();
} catch (e) {
    failed++;
    console.log(`WRONG  ${e.stack}`);
} finally {
    for (const name of [...server.bots.keys()]) server.leave(name);
    if (server.process && !server.exited) await server.kill();
}
console.log(`${failed} failed`);
process.exit(failed ? 1 : 0);
