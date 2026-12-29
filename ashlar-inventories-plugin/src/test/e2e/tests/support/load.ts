import { defaultActions, sleep } from '@plugwright/runner';
import type { LoadAction, ServerWrapper } from '@plugwright/runner';

/**
 * The commands players and staff use most, for the load and soak runs: the help, where they are
 * (`whoami`), saving their inventory, their history and the storage status. The bots are made op
 * on their first action, as the staff who run these are.
 */
export const LOAD_COMMANDS = ['/xinv', '/xinv whoami', '/xinv save', '/xinv history', '/xinv status'];

/**
 * The load run's loop: the default actions (walking, looking, hotbar, swinging, sneaking) and
 * the commands, plus what xInventories does most, an inventory switch: a round trip into the
 * nether's group and back, and a gamemode change (the survival group keeps one inventory per
 * gamemode). Each bot comes back to the spot it was parked on, invulnerable.
 */
export function loadActions(server: ServerWrapper): LoadAction[] {
    const opped = new Set<string>();
    const actions = defaultActions(LOAD_COMMANDS);
    const withOp = actions.map(action => (async (player, turn) => {
        if (!opped.has(player.username)) {
            opped.add(player.username);
            await server.execute(`op ${player.username}`);
        }
        await action(player, turn);
    }) as LoadAction);
    withOp.push(async player => {
        const p = player.bot.entity.position;
        const back = `${Math.floor(p.x) + 0.5} ${Math.ceil(p.y)} ${Math.floor(p.z) + 0.5}`;
        await server.execute(`execute in minecraft:the_nether run tp ${player.username} ${Math.floor(p.x) + 0.5} 128 ${Math.floor(p.z) + 0.5}`);
        await sleep(2000);
        await server.execute(`execute in minecraft:overworld run tp ${player.username} ${back}`);
        await sleep(1000);
    });
    withOp.push(async player => {
        await server.execute(`gamemode creative ${player.username}`);
        await sleep(1500);
        await server.execute(`gamemode survival ${player.username}`);
        await sleep(1000);
    });
    return withOp;
}
