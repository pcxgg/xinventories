import * as fs from 'node:fs';
import type { TestContext } from '@plugwright/runner';
import { ENVIRONMENT, runFile, waitFor } from './run-dir.js';

/**
 * The api-consumer plugin: it calls the public API, and it answers what the server itself has where the
 * game's own commands cannot (Folia runs /data, /fill and /clear's count for no player of another region).
 * It writes its answers to plugins/ApiConsumer/log.txt.
 */
type Ctx = Pick<TestContext, 'player' | 'server'>;

let calls = 0;

export function apiLog(): string[] {
    const file = runFile(ENVIRONMENT, 'plugins', 'ApiConsumer', 'log.txt');
    return fs.existsSync(file) ? fs.readFileSync(file, 'utf8').split('\n').filter(Boolean) : [];
}

/** One call from the console (Folia: the global thread) or, with asPlayer, from the bot; its answer. */
export async function call({ player, server }: Ctx, what: string, asPlayer = false): Promise<string> {
    const id = `c${Date.now().toString(36)}-${++calls}`;
    if (asPlayer) player.chat(`/apiconsumer ${id} ${what}`);
    else await server.execute(`apiconsumer ${id} ${what}`);
    await waitFor(() => apiLog().some(l => l.startsWith(`${id} `)), `an answer to '${what}'`, 15000);
    return apiLog().find(l => l.startsWith(`${id} `))!.slice(id.length + 1);
}

/** How many of a material the player has, counted on the server. */
export async function has(ctx: Ctx, material: string): Promise<number> {
    return Number(await call(ctx, `has ${ctx.player.username} ${material.toUpperCase()}`, true));
}

/** How many of a material lie on the ground within 64 blocks of the player, counted on the server. */
export async function onTheGround(ctx: Ctx, material: string): Promise<number> {
    return Number(await call(ctx, `ground ${ctx.player.username} ${material.toUpperCase()}`, true));
}

/** The item in the player's offhand as the server has it, e.g. 'SHIELD', or 'AIR'; [put] is put there first. */
export function offhand(ctx: Ctx, put = ''): Promise<string> {
    return call(ctx, `offhand ${ctx.player.username} ${put}`.trim(), true);
}

/** Where and how the player is, on the server. */
export async function state(ctx: Ctx): Promise<{ gameMode: string; dead: boolean; onGround: boolean; world: string; x: number; y: number; z: number }> {
    return JSON.parse(await call(ctx, `state ${ctx.player.username}`, true));
}
