// A real server and bots that can be stopped, killed and started again between two looks at what a
// player has. Used by crash.mjs, upgrade.mjs and network.mjs; everything is counted on the server.
import { spawn } from 'node:child_process';
import { createRequire } from 'node:module';
import * as fs from 'node:fs';
import * as path from 'node:path';

const require = createRequire(path.resolve(import.meta.dirname, '../package.json'));
const mineflayer = require('mineflayer');

export const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

export function readArgs() {
    const args = {};
    for (let i = 2; i < process.argv.length; i++) {
        const next = process.argv[i + 1];
        args[process.argv[i].replace(/^--/, '')] = next === undefined || next.startsWith('--') ? true : process.argv[++i];
    }
    return args;
}

/** The `storage:` section for --storage, --db host:port/name, --db-user, --db-password and --prefix. */
export function storageConfig(args) {
    const type = args.storage ?? 'sqlite';
    let text = `storage:\n  type: ${type}\n`;
    if (args.db) {
        const [, host, port, name] = /^(.+):(\d+)\/(.+)$/.exec(args.db);
        const section = type === 'postgresql' ? 'postgresql' : 'mysql';
        text += `  table-prefix: "${args.prefix ?? 'xinventories_'}"\n  ${section}:\n    host: "${host}"\n    port: ${port}\n    database: "${name}"\n` +
            `    username: "${args['db-user']}"\n    password: "${args['db-password']}"\n`;
    }
    return text;
}

export const OTHER = { world: 'world_nether', world_nether: 'world' };

export class Server {
    /** options: dir, port, jar, java, heap, protocol */
    constructor(options) {
        Object.assign(this, options);
        this.lines = [];
        this.bots = new Map();
    }

    file(...parts) { return path.join(this.dir, ...parts); }

    prepare() {
        if (fs.existsSync(this.dir)) throw new Error(`${this.dir} exists: give a new folder`);
        fs.mkdirSync(this.file('plugins', 'bStats'), { recursive: true });
        fs.writeFileSync(this.file('plugins/bStats/config.yml'), 'enabled: false\n');
        fs.copyFileSync(this.jar, this.file('server.jar'));
        // For the slim jar: a plugins/.mortar/cache with the libraries, so that nothing is downloaded.
        if (process.env.MORTAR_CACHE) fs.cpSync(process.env.MORTAR_CACHE, this.file('plugins/.mortar/cache'), { recursive: true });
        fs.writeFileSync(this.file('eula.txt'), 'eula=true\n');
        fs.writeFileSync(this.file('server.properties'), [
            `server-port=${this.port}`, 'server-ip=127.0.0.1', 'online-mode=false', 'level-type=minecraft\\:flat', 'spawn-protection=0',
            'view-distance=3', 'simulation-distance=3', 'difficulty=peaceful', 'enforce-secure-profile=false', 'max-players=20',
            'pause-when-empty-seconds=0', 'white-list=false', 'enforce-whitelist=false', '',
        ].join('\n'));
    }

    plugin(jar, as) { fs.copyFileSync(jar, this.file('plugins', as)); }

    /** The plugin's folder with the survival and nether groups and [config]. */
    configure(folder, config) {
        fs.mkdirSync(this.file('plugins', folder), { recursive: true });
        fs.copyFileSync(path.resolve(import.meta.dirname, '../server-files/groups.yml'), this.file('plugins', folder, 'groups.yml'));
        fs.writeFileSync(this.file('plugins', folder, 'config.yml'), config);
    }

    async start() {
        this.lines = [];
        this.exited = false;
        this.process = spawn(this.java ?? 'java', [
            `-Xmx${this.heap ?? '1500M'}`, '-Dashinv.service.url=http://127.0.0.1:1', '-DIReallyKnowWhatIAmDoingISwear=true',
            '-jar', 'server.jar', 'nogui',
        ], { cwd: this.dir, stdio: ['pipe', 'pipe', 'pipe'] });
        const log = fs.createWriteStream(this.file('console.log'), { flags: 'a' });
        let rest = '';
        const take = (chunk) => {
            log.write(chunk);
            const parts = (rest + chunk).split('\n');
            rest = parts.pop();
            this.lines.push(...parts);
        };
        this.process.stdout.setEncoding('utf8').on('data', take);
        this.process.stderr.setEncoding('utf8').on('data', take);
        this.process.stdin.on('error', () => {});
        this.process.on('exit', () => { this.exited = true; });
        await this.line(/Done \(/, 0, 180000);
        await sleep(1000);
    }

    async line(pattern, since = 0, timeout = 20000) {
        const end = Date.now() + timeout;
        for (;;) {
            const found = this.lines.slice(since).find((line) => pattern.test(line));
            if (found) return found;
            if (this.exited) throw new Error(`the server ended while waiting for ${pattern}`);
            if (Date.now() > end) throw new Error(`no ${pattern} within ${timeout} ms`);
            await sleep(25);
        }
    }

    send(command) { this.process.stdin.write(`${command}\n`); }

    /** A console command and the first line that answers it. */
    async ask(command, pattern) {
        const since = this.lines.length;
        this.send(command);
        return this.line(pattern, since);
    }

    /** A helper command, until it says it is done. */
    async ck(command) {
        const since = this.lines.length;
        this.send(`ck ${command}`);
        const [verb, player] = command.split(' ');
        const answer = await this.line(verb === 'arm' ? /CK armed/ : new RegExp(`CK (done ${verb}|nobody) ${player}`), since);
        if (answer.includes('nobody')) throw new Error(`${player} is not on the server`);
        return this.lines.slice(since);
    }

    async count(player) {
        const lines = await this.ck(`count ${player}`);
        const [, world, diamonds, emeralds] = /CK count \S+ (\S+) (\d+) (\d+)/.exec(lines.find((l) => l.includes('CK count')));
        return { world, diamonds: Number(diamonds), emeralds: Number(emeralds) };
    }

    async ended() {
        const end = Date.now() + 60000;
        while (!this.exited) {
            if (Date.now() > end) throw new Error('the server was not killed');
            await sleep(25);
        }
    }

    kill() { this.process.kill('SIGKILL'); return this.ended(); }

    async stop() { this.send('stop'); await this.ended(); }

    async join(name) {
        const since = this.lines.length;
        const bot = mineflayer.createBot({
            host: '127.0.0.1', port: this.port, username: name, auth: 'offline', version: this.protocol ?? '26.3',
            viewDistance: 'tiny', hideErrors: true,
        });
        bot.on('error', () => {});
        bot.on('kicked', (reason) => console.log(`  ${name} was kicked: ${JSON.stringify(reason).slice(0, 200)}`));
        this.bots.set(name, bot);
        await this.line(new RegExp(`${name}.*logged in with entity id|${name} joined the game`), since, 30000);
        await sleep(1500);
    }

    leave(name) {
        this.bots.get(name)?.end();
        this.bots.delete(name);
    }

    async switchTo(name, world) {
        await sleep(700); // quicker ones count as rapid switching
        await this.ck(`tp ${name} ${world}`);
        const end = Date.now() + 15000;
        while ((await this.count(name)).world !== world) {
            if (Date.now() > end) throw new Error(`${name} did not get to ${world}`);
        }
        await sleep(800);
    }

    /** Joins [name] with 5 diamonds in the overworld and 3 emeralds in the nether; ends in [world]. */
    async outfit(name, world) {
        await this.join(name);
        if ((await this.count(name)).world !== 'world') await this.switchTo(name, 'world');
        await this.ck(`give ${name} DIAMOND 5`);
        await this.switchTo(name, 'world_nether');
        await this.ck(`give ${name} EMERALD 3`);
        if (world === 'world') await this.switchTo(name, 'world');
        await this.ck(`savefile ${name}`);
        await sleep(300);
    }
}
