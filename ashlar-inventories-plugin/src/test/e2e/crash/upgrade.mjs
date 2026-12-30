// A server that ran xInventories 1.x, then runs Ashlar Inventories on the same folder and database.
//
//   node upgrade.mjs --server <jar> --old <xInventories jar> --plugin <jar> --helper <jar from helper/build.sh> --dir <new folder> --port <port>
//        [--storage yaml|sqlite|mysql|mariadb|postgresql --db ... --db-user u --db-password p] [--java <java>] [--protocol <version>] [--folia]
//
// Compares, as the server prints them (/data get; on Folia, which has no /data for players, the helper), the players' whole inventories, ender chests and
// experience in both groups and in two gamemodes, before and after; and checks the old folder is untouched.
import { createHash } from 'node:crypto';
import * as fs from 'node:fs';
import * as path from 'node:path';
import { OTHER, Server, readArgs, sleep, storageConfig } from './harness.mjs';

const args = readArgs();
const server = new Server({ dir: path.resolve(args.dir), port: Number(args.port), jar: args.server, java: args.java, heap: args.heap, protocol: args.protocol });

/** SNBT with the entries of every compound in one order: the game prints an item's components in any. */
function sorted(text) {
    const open = text[0];
    if (open !== '{' && open !== '[') return text;
    const parts = [];
    let depth = 0;
    let quoted = false;
    let from = 1;
    for (let i = 1; i < text.length; i++) {
        const c = text[i];
        if (quoted) {
            if (c === '\\') i++;
            else if (c === '"') quoted = false;
        } else if (c === '"') quoted = true;
        else if ('{['.includes(c)) depth++;
        else if ((c === ',' && depth === 0) || i === text.length - 1) {
            if (text.slice(from, i).trim()) parts.push(text.slice(from, i).trim());
            from = i + 1;
        } else if ('}]'.includes(c)) depth--;
    }
    const inner = parts.map((part) => {
        const [, key, value] = open === '{' ? /^("(?:[^"\\]|\\.)*"|[^:"]+): ?(.*)$/s.exec(part) : ['', '', part];
        return open === '{' ? `${key}: ${sorted(value)}` : sorted(value);
    });
    return open + (open === '{' ? inner.sort() : inner).join(', ') + text.at(-1);
}

/** Puts an item into a slot: inventory slot 0-40 (39 is the head) or ender chest slot. */
function put(name, where, slot, amount, item) {
    if (args.folia) server.send(`ck put ${name} ${where} ${slot} ${amount} minecraft:${item}`);
    else server.send(`item replace entity ${name} ${where === 'ender' ? 'enderchest.' + slot : slot === 39 ? 'armor.head' : 'container.' + slot} with ${item} ${amount}`);
}

async function look(name) {
    const seen = {};
    for (const what of ['Inventory', 'EnderItems', 'XpLevel', 'equipment']) {
        if (args.folia) {
            const line = await server.ask(`ck look ${name} ${what}`, new RegExp(`CK look ${name} ${what} `));
            seen[what] = line.slice(line.indexOf(` ${what} `) + what.length + 2).trim();
            continue;
        }
        const line = await server.ask(`data get entity ${name} ${what}`, new RegExp(`${name} has the following entity data|Found no elements matching`));
        seen[what] = sorted(line.replace(/\u001b\[[0-9;]*m/g, '').replace(/^.*(?:entity data:|Found no elements matching)/, '').trim());
    }
    return seen;
}

/** What [name] has in both worlds, and in creative in the overworld. */
async function everything(name) {
    const seen = {};
    for (let i = 0; i < 2; i++) {
        const { world } = await server.count(name);
        seen[world] = await look(name);
        await server.switchTo(name, OTHER[world]);
    }
    if ((await server.count(name)).world !== 'world') await server.switchTo(name, 'world');
    server.send(`gamemode creative ${name}`);
    await sleep(1500);
    seen['world, creative'] = await look(name);
    server.send(`gamemode survival ${name}`);
    await sleep(1500);
    return seen;
}

function hashes(folder) {
    const out = {};
    for (const entry of fs.readdirSync(folder, { recursive: true, withFileTypes: true })) {
        if (!entry.isFile()) continue;
        const file = path.join(entry.parentPath, entry.name);
        out[path.relative(folder, file)] = createHash('sha256').update(fs.readFileSync(file)).digest('hex');
    }
    return out;
}

let failed = 0;
const check = (what, right, detail = '') => {
    if (!right) failed++;
    console.log(`${right ? 'ok    ' : 'WRONG '} ${what}${right ? '' : ` ${detail}`}`);
};

const players = { Early: 'world', Later: 'world_nether' };
try {
    server.prepare();
    server.configure('xInventories', `metrics: false\n${storageConfig({ storage: 'yaml', ...args })}`);
    server.plugin(args.old, 'plugin.jar');
    server.plugin(args.helper, 'helper.jar');
    await server.start();
    const before = {};
    for (const [name, world] of Object.entries(players)) {
        await server.outfit(name, world);
        if (world !== 'world') await server.switchTo(name, 'world');
        put(name, 'inventory', 7, 1, `diamond_sword[custom_name="Zoë's \\"blade\\"",enchantments={"minecraft:sharpness":5},damage=17]`);
        put(name, 'inventory', 20, 1, 'bundle[bundle_contents=[{id:"minecraft:apple",count:3}]]');
        put(name, 'inventory', 39, 1, 'iron_helmet');
        put(name, 'ender', 4, 9, 'gold_ingot');
        server.send(`xp set ${name} 12 levels`);
        await sleep(500);
        server.send(`gamemode creative ${name}`);
        await sleep(1500);
        await server.ck(`give ${name} DIAMOND 40`);
        server.send(`gamemode survival ${name}`);
        await sleep(1500);
        before[name] = await everything(name);
        if ((await server.count(name)).world !== world) await server.switchTo(name, world);
    }
    check('the old plugin gave each group and gamemode its own', !Object.values(before.Early).some((a, i, all) => all.some((b, j) => i !== j && a.Inventory === b.Inventory)), JSON.stringify(before.Early));
    server.leave('Early'); // one player left before the stop, the other is on the server
    await sleep(1000);
    await server.stop();
    server.leave('Later');
    const folder = server.file('plugins/xInventories');
    const kept = hashes(folder);

    fs.unlinkSync(server.file('plugins/plugin.jar'));
    server.plugin(args.plugin, 'Ashlar-Inventories.jar');
    await server.start();
    for (const name of Object.keys(players)) {
        await server.join(name);
        const after = await everything(name);
        for (const place of Object.keys(before[name])) {
            for (const what of Object.keys(before[name][place])) {
                check(`${name} ${place} ${what}`, before[name][place][what] === after[place]?.[what],
                    `\n  before ${before[name][place][what]}\n  after  ${after[place]?.[what]}`);
            }
        }
        server.leave(name);
    }
    const errors = server.lines.filter((line) => /\[Ashlar-Inventories\].*(could not|failed)/i.test(line) && !/update|changelog|service/i.test(line));
    check('no complaint on the console', errors.length === 0, errors.join('\n'));
    await server.stop();
    check('the old folder is as it was', JSON.stringify(kept) === JSON.stringify(hashes(folder)));
} catch (error) {
    failed++;
    console.log(`BROKEN ${error.stack}`);
    if (server.process && !server.exited) await server.kill();
}
console.log(`${path.basename(args.old)} ${args.storage ?? 'yaml'} on ${path.basename(args.server)}: ${failed} failed`);
process.exit(failed ? 1 : 0);
