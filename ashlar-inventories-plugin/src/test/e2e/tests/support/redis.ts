import { spawn } from 'node:child_process';
import * as fs from 'node:fs';
import * as net from 'node:net';
import * as path from 'node:path';
import { fileURLToPath } from 'node:url';

/**
 * The proxy environment's throwaway Redis (gradle/e2e.gradle, e2eRedisStart), stopped and started
 * again by the network specs for a real outage: connections refused while it is down, and an empty
 * Redis afterwards (no persistence), as after a Redis restart. e2eRedisStart describes it in
 * build/e2e-redis/redis.json; a Redis started here writes its pid where e2eRedisStop finds it.
 * Compiled to dist/tests/support, six levels below the project.
 */
const PROJECT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..', '..', '..', '..', '..');

interface RedisInfo { binary: string; port: number; args: string[]; log: string; pidFile: string }

function info(): RedisInfo {
    const file = path.join(PROJECT, 'build', 'e2e-redis', 'redis.json');
    if (!fs.existsSync(file)) throw new Error(`${file} is missing: e2eRedisStart writes it`);
    return JSON.parse(fs.readFileSync(file, 'utf8')) as RedisInfo;
}

/** Sends one command (RESP) and resolves with the first reply line, or '' when Redis closed. */
function command(port: number, ...words: string[]): Promise<string> {
    return new Promise((resolve, reject) => {
        const socket = net.connect(port, '127.0.0.1');
        let reply = '';
        socket.on('connect', () => socket.write(`*${words.length}\r\n${words.map(w => `$${Buffer.byteLength(w)}\r\n${w}\r\n`).join('')}`));
        socket.on('data', d => { reply += d.toString(); if (reply.includes('\r\n')) socket.end(); });
        socket.on('close', () => resolve(reply.split('\r\n')[0]));
        socket.on('error', reject);
    });
}

/** Whether something answers PING on the Redis port. */
export async function redisUp(): Promise<boolean> {
    try {
        return (await command(info().port, 'PING')) === '+PONG';
    } catch {
        return false;
    }
}

/** Stops the Redis (SHUTDOWN NOSAVE) and waits until its port refuses connections. */
export async function stopRedis(): Promise<void> {
    await command(info().port, 'SHUTDOWN', 'NOSAVE').catch(() => '');
    const deadline = Date.now() + 10_000;
    while (await redisUp()) {
        if (Date.now() > deadline) throw new Error('Redis still answers after SHUTDOWN NOSAVE');
        await new Promise(r => setTimeout(r, 200));
    }
}

/** Starts the same Redis binary again on the same port, empty, and waits until it answers. */
export async function startRedis(): Promise<void> {
    const { binary, args, log, pidFile } = info();
    const out = fs.openSync(log, 'a');
    const child = spawn(binary, args, { detached: true, stdio: ['ignore', out, out] });
    child.unref();
    fs.writeFileSync(pidFile, String(child.pid));
    const deadline = Date.now() + 10_000;
    while (!await redisUp()) {
        if (Date.now() > deadline) throw new Error(`Redis did not start again; see ${log}`);
        await new Promise(r => setTimeout(r, 200));
    }
}
