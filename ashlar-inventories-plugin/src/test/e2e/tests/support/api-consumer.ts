import * as fs from 'node:fs';
import type { TestContext } from '@plugwright/runner';
import { ENVIRONMENT, runFile } from './run-dir.js';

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

/**
 * One call from the console (Folia: the global thread) or, with asPlayer, from the bot; its answer. Folia
 * refuses what a player says while they respawn or change region: the call was not made then, so it is sent again.
 */
export async function call({ player, server }: Ctx, what: string, asPlayer = false): Promise<string> {
    const id = `c${Date.now().toString(36)}-${++calls}`;
    const answer = () => apiLog().find(l => l.startsWith(`${id} `));
    if (!asPlayer) await server.execute(`apiconsumer ${id} ${what}`);
    let refused = asPlayer;
    const heard = (message: { toString(): string }) => { refused ||= message.toString().includes('Chat disabled in client options'); };
    player.bot.on('message', heard);
    try {
        const deadline = Date.now() + 15000;
        while (!answer()) {
            if (Date.now() > deadline) throw new Error(`Timed out after 15000ms: an answer to '${what}'`);
            if (refused) {
                refused = false;
                player.chat(`/apiconsumer ${id} ${what}`);
            }
            await new Promise(r => setTimeout(r, 200));
        }
        return answer()!.slice(id.length + 1);
    } finally {
        player.bot.off('message', heard);
    }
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
