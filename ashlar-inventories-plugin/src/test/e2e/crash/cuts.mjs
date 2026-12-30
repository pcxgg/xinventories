// Two servers on one database and one Redis while the connections of one of them are cut: players cross at once,
// switch groups and gamemodes on arrival, and come back before the server has let go of them.
//
//   node cuts.mjs --server <jar> [--server-b <jar>] --plugin <jar> --helper <jar from helper/build.sh> --dir <new folder>
//        --port <first of six ports> --redis-port <port> --db 127.0.0.1:<port>/<name> --db-user u --db-password p [--rounds 6] [--b-cannot-read]
//
// Every player has a number of diamonds in one group and of emeralds in the other. After each round both servers
// are asked for all of them: nothing may be missing, doubled or in the wrong group. Use an empty database and Redis.
import * as fs from 'node:fs';
import * as net from 'node:net';
import * as path from 'node:path';
import { Server, readArgs, sleep } from './harness.mjs';

const args = readArgs();
const dir = path.resolve(args.dir);
if (fs.existsSync(dir)) throw new Error(`${dir} exists: give a new folder`);
const [dbHost, dbPort, dbName] = args.db.split(/[:/]/);
if (dbHost !== '127.0.0.1') throw new Error('the database must be on 127.0.0.1');
const port = Number(args.port);
const rounds = Number(args.rounds ?? 6);
const t = {
    ok: 0, failed: 0,
    check(what, right, detail) {
        if (right) this.ok++; else this.failed++;
        console.log(`${right ? 'ok    ' : 'WRONG '} ${what}${right ? '' : ` ${detail}`}`);
    },
};
const relays = {};
function relay(name, listen, to) {
    const r = relays[name] = { cut: false, sockets: new Set() };
    r.server = net.createServer((a) => {
        if (r.cut) return a.destroy();
        const b = net.connect(to, '127.0.0.1');
        for (const s of [a, b]) { r.sockets.add(s); s.on('error', () => {}); s.on('close', () => { r.sockets.delete(s); a.destroy(); b.destroy(); }); }
        a.pipe(b); b.pipe(a);
    }).listen(listen, '127.0.0.1');
}
const cut = (n) => { relays[n].cut = true; for (const s of relays[n].sockets) s.destroy(); };
const uncut = (n) => { relays[n].cut = false; };
relay('dbA', port + 2, Number(dbPort)); relay('dbB', port + 3, Number(dbPort));
relay('redisA', port + 4, Number(args['redis-port'])); relay('redisB', port + 5, Number(args['redis-port']));

const config = (id, db, redis) => `metrics:\n  enabled: false\nservice:\n  enabled: false\nanti-dupe:\n  min-switch-interval-ms: 0\ndebug: true\nstorage:\n  type: mysql\n  mysql:\n    host: "127.0.0.1"\n    port: ${db}\n    database: "${dbName}"\n    username: "${args['db-user']}"\n    password: "${args['db-password']}"\n    ssl: false\nsync:\n  enabled: true\n  server-id: "${id}"\n  redis:\n    host: "127.0.0.1"\n    port: ${redis}\n    channel: "cuts:sync"\nconfig-version: 5\n`;
const mk = (id, jar, at, db, redis) => {
    const server = new Server({ dir: path.join(dir, id), port: at, jar });
    server.prepare();
    server.configure('Ashlar-Inventories', config(id, db, redis));
    server.plugin(args.plugin, 'Ashlar-Inventories.jar');
    server.plugin(args.helper, 'helper.jar');
    return server;
};
const A = mk('a', args.server, port, port + 2, port + 4);
const B = mk('b', args['server-b'] ?? args.server, port + 1, port + 3, port + 5);
const N = 4;
const players = [...Array(N).keys()].map((i) => ({ name: `Cut${i}`, D: 30 + i, E: 50 + i, at: A }));
const PLACES = [['world', 'survival'], ['world_nether', 'survival'], ['world', 'creative'], ['world_nether', 'creative']];

async function join(s, p) {
    for (let i = 0; i < 6; i++) {
        try {
            await s.join(p.name);
            const bot = s.bots.get(p.name);
            await sleep(500);
            if (bot.player && s.bots.has(p.name) && !bot._client.ended) return true;
        } catch (e) { /* refused */ }
        s.leave(p.name); await sleep(3000);
    }
    throw new Error(`${p.name} cannot join`);
}
const count = async (s, name) => {
    const since = s.lines.length;
    s.send(`ck count ${name}`);
    const line = await s.line(new RegExp(`CK (count ${name}|nobody ${name})`), since, 15000);
    const m = /CK count \S+ (\S+) (\d+) (\d+)/.exec(line);
    return m ? { world: m[1], d: Number(m[2]), e: Number(m[3]) } : null;
};
async function goto(s, name, world) {
    for (let i = 0; i < 5; i++) {
        const c = await count(s, name);
        if (c?.world === world) { await sleep(900); return true; }
        s.send(`ck tp ${name} ${world}`); await sleep(1300);
    }
    return false;
}
async function census(s, p) {
    const seen = {};
    for (const [world, mode] of PLACES) {
        s.send(`gamemode survival ${p.name}`); await sleep(900);
        if (!(await goto(s, p.name, world))) throw new Error(`${p.name} cannot get to ${world}`);
        s.send(`gamemode ${mode} ${p.name}`); await sleep(1400);
        const c = await count(s, p.name);
        seen[`${world}/${mode}`] = [c.d, c.e];
    }
    s.send(`gamemode survival ${p.name}`); await sleep(900);
    await goto(s, p.name, 'world');
    return seen;
}
function judge(label, p, seen) {
    // --b-cannot-read: B is a Spigot beside a Paper. It must hand out nothing, and A must have everything again.
    if (args['b-cannot-read'] && label.includes('(B)')) {
        t.check(`${label} ${p.name} gets nothing here`, Object.values(seen).every((v) => v[0] === 0 && v[1] === 0), JSON.stringify(seen));
        return;
    }
    const d = Object.values(seen).reduce((a, v) => a + v[0], 0), e = Object.values(seen).reduce((a, v) => a + v[1], 0);
    const right = seen['world/survival'][0] === p.D && seen['world_nether/survival'][1] === p.E && d === p.D && e === p.E;
    t.check(`${label} ${p.name} D=${p.D} E=${p.E}`, right, JSON.stringify(seen));
    if (!right) { p.D = d; p.E = e; }
}
async function checkAll(label, s) {
    for (const p of players) {
        if (!s.bots.has(p.name)) await join(s, p);
        judge(`${label} (${s === A ? 'A' : 'B'})`, p, await census(s, p));
        s.leave(p.name); await sleep(300);
    }
}
/** Leaves one server and joins the other at once, switching there and back a few times. */
async function hop(p, rounds, midway) {
    for (let i = 0; i < rounds; i++) {
        const s = p.at, other = s === A ? B : A;
        if (s.exited) { p.at = other; continue; }
        s.send(`ck tp ${p.name} ${Math.random() < 0.5 ? 'world' : 'world_nether'}`);
        await sleep(Math.random() * 400);
        if (Math.random() < 0.3) { s.send(`gamemode creative ${p.name}`); await sleep(Math.random() * 300); }
        s.leave(p.name);
        await sleep(Math.random() * 250);
        if (other.exited) continue;
        try { await join(other, p); p.at = other; } catch (e) { console.log(`  ${p.name} could not join: ${e.message}`); continue; }
        other.send(`ck tp ${p.name} ${Math.random() < 0.5 ? 'world' : 'world_nether'}`);
        await sleep(200 + Math.random() * 800);
        other.send(`gamemode survival ${p.name}`);
        await sleep(Math.random() * 500);
    }
}

try {
    await A.start(); await B.start();
    for (const s of [A, B]) for (const r of ['keep_inventory false', 'spawn_mobs false', 'fall_damage false']) s.send(`gamerule ${r}`);
    for (const p of players) {
        await join(A, p);
        A.send(`gamemode survival ${p.name}`); await sleep(500);
        await goto(A, p.name, 'world'); await A.ck(`give ${p.name} DIAMOND ${p.D}`);
        await goto(A, p.name, 'world_nether'); await A.ck(`give ${p.name} EMERALD ${p.E}`);
        await goto(A, p.name, 'world');
        A.leave(p.name); await sleep(1200);
    }
    await checkAll('start', A);
    await checkAll('start', B);
    const scenarios = ['db-hop', 'db', 'db-hop', 'redis-hop', 'db-hop', 'db'];
    for (let r = 0; r < rounds; r++) {
        const sc = scenarios[r % scenarios.length];
        for (const p of players) { p.at = Math.random() < 0.5 ? A : B; await join(p.at, p); }
        const victim = Math.random() < 0.5 ? A : B;
        const v = victim === A ? 'A' : 'B';
        const hops = Promise.all(players.map((p) => hop(p, 5)));
        await sleep(3000 + Math.random() * 4000);
        if (sc.startsWith('redis')) { cut(`redis${v}`); await sleep(6000); uncut(`redis${v}`); }
        if (sc.startsWith('db')) { cut(`db${v}`); await sleep(7000); uncut(`db${v}`); }
        if (sc === 'kill-redis') { cut(`redis${v}`); await sleep(2500); }
        if (sc.startsWith('kill')) { await victim.kill(); }
        await hops;
        uncut(`redis${v}`); uncut(`db${v}`);
        console.log(`round ${r + 1} ${sc} victim ${v}`);
        for (const s of [A, B]) { for (const b of s.bots.values()) b.end(); s.bots.clear(); }
        if (victim.exited) await victim.start();
        await sleep(15000);
        const first = Math.random() < 0.5 ? A : B;
        await checkAll(`round ${r + 1} ${sc}:`, first);
        await checkAll(`round ${r + 1} ${sc}, then the other:`, first === A ? B : A);
    }
    await A.stop(); await B.stop();
} catch (e) {
    t.failed++;
    console.log('BROKEN', e.stack);
    for (const s of [A, B]) { console.log(s.lines.slice(-15).join('\n')); if (s.process && !s.exited) await s.kill(); }
}
console.log(`cuts: ${t.ok} ok, ${t.failed} failed`);
for (const r of Object.values(relays)) r.server.close();
process.exit(t.failed ? 1 : 0);
