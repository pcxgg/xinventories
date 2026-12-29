import { execFileSync } from 'node:child_process';
import * as fs from 'node:fs';
import * as net from 'node:net';
import { runFile, writeRunFile } from './run-dir.js';

/**
 * The MySQL environment's database, as the staged config.yml names it (plugins/Ashlar-Inventories/
 * config.yml in the run directory): a throwaway MariaDB, see `e2eDatabase` in gradle/e2e.gradle.
 */
export interface Database {
    host: string;
    port: number;
    database: string;
    user: string;
    password: string;
}

const CONFIG = 'plugins/Ashlar-Inventories/config.yml';

/** The `storage.mysql` settings of [environment]'s config.yml. */
export function databaseOf(environment: string): Database {
    const text = fs.readFileSync(runFile(environment, CONFIG), 'utf8');
    const section = /^ {2}mysql:\n((?: {4}.*\n)+)/m.exec(text);
    if (!section) throw new Error(`no storage.mysql section in ${environment}'s config.yml`);
    const value = (key: string) => {
        const m = new RegExp(`^ {4}${key}:\\s*"?([^"\\n]*)"?\\s*$`, 'm').exec(section[1]);
        if (!m) throw new Error(`no storage.mysql.${key} in ${environment}'s config.yml`);
        return m[1];
    };
    return { host: value('host'), port: Number(value('port')), database: value('database'), user: value('username'), password: value('password') };
}

/**
 * Runs [sql] against the database with the `mariadb` client (installed with MariaDB) and returns
 * the rows, tab-separated, without the header.
 */
export function query(db: Database, sql: string): string[] {
    const out = execFileSync('mariadb', [
        '--no-defaults', '-h', db.host, '-P', String(db.port), '-u', db.user, `-p${db.password}`,
        '--batch', '--skip-column-names', db.database, '-e', sql,
    ], { encoding: 'utf8', timeout: 15_000 });
    return out.split('\n').filter(line => line.length > 0);
}

/** Points [environment]'s config.yml at another database port (takes effect on /xinv reload). */
export function useDatabasePort(environment: string, port: number): void {
    const file = runFile(environment, CONFIG);
    const text = fs.readFileSync(file, 'utf8');
    const updated = text.replace(/^( {2}mysql:\n(?: {4}.*\n)*? {4}port:\s*)\d+/m, `$1${port}`);
    if (updated === text) throw new Error(`could not set storage.mysql.port in ${environment}'s config.yml`);
    writeRunFile(environment, CONFIG, updated);
}

/**
 * A TCP relay to the database that a spec can cut and restore: the plugin is pointed at the
 * relay's port, and [cut] closes every connection through it and stops listening, as a database
 * that went away does; [restore] listens again.
 */
export class DatabaseRelay {
    private server: net.Server | null = null;
    private readonly sockets = new Set<net.Socket>();

    constructor(readonly port: number, private readonly target: Database) {}

    async restore(): Promise<void> {
        if (this.server) return;
        const server = net.createServer(client => {
            const upstream = net.connect(this.target.port, this.target.host);
            for (const socket of [client, upstream]) {
                this.sockets.add(socket);
                socket.on('close', () => this.sockets.delete(socket));
                socket.on('error', () => socket.destroy());
            }
            client.pipe(upstream);
            upstream.pipe(client);
            client.on('close', () => upstream.destroy());
            upstream.on('close', () => client.destroy());
        });
        await new Promise<void>((resolve, reject) => {
            server.once('error', reject);
            server.listen(this.port, '127.0.0.1', () => resolve());
        });
        this.server = server;
    }

    async cut(): Promise<void> {
        const server = this.server;
        this.server = null;
        for (const socket of this.sockets) socket.destroy();
        this.sockets.clear();
        if (server) await new Promise<void>(resolve => server.close(() => resolve()));
    }

    /** Connections open through the relay now. */
    get connections(): number {
        return this.sockets.size;
    }
}
