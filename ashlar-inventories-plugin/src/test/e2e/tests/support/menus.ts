import type { ExpectedGain, NeverClick, PlayerWrapper, ServerWrapper } from '@plugwright/runner';
import { expect, sleep } from '@plugwright/runner';
import { NETHER_GROUP, spawnPos, toNether, toOverworld } from './worlds.js';

// The menus of xInventories for the test kit's menu crawler (menus.spec.ts) and GUI fuzzer
// (on-demand/fuzz.spec.ts): the commands that open them, the buttons neither may click, and what
// the crawl leaves alone so that the map is the same from run to run.

/**
 * The commands that open a menu, for a bot named `name` (op: every admin menu needs a permission
 * of its own, and op grants them all). `/xinv gui` reaches most menus by clicking; the others
 * are opened by their own subcommands. `/xinv mine view nether` needs a nether inventory stored
 * for the bot: run {@link prepareMenuPlayer} first.
 */
export function menuEntries(name: string): string[] {
    return [
        'xinv gui',
        'xinv gui templates',
        'xinv gui groups',
        'xinv gui bulk',
        'xinv gui search',
        'xinv gui lookup',
        `xinv gui editor ${name} ${NETHER_GROUP}`,
        `xinv gui versions ${name}`,
        `xinv gui deaths ${name}`,
        `xinv gui compare ${name} ${name}`,
        'xinv vault',
        `xinv mine view ${NETHER_GROUP}`,
        'xinv mine',
    ];
}

/** The player's own menus: what anyone with the permission (not only staff) can open. */
export function playerMenuEntries(): string[] {
    return ['xinv vault', `xinv mine view ${NETHER_GROUP}`, 'xinv mine'];
}

/**
 * The entries of the version and death lists. Never clicked by the fuzzer (a right click restores,
 * shift-right deletes); the crawler, whose clicks are left clicks, opens the first one, which
 * previews it (Version: and Death:, fuzzed with the menus that show stored items).
 */
const HISTORY_ENTRIES: NeverClick = { menu: /^(Versions|Deaths): /, item: /^(Version|Death) #/ };

/** The menus that edit group configuration: a click there changes groups.yml or config.yml. */
const CONFIG_MENUS = /^(Worlds|Patterns|Settings|Conditions|Item Restrictions): |^Shared Slots Editor$|^World Management$/;

/**
 * Buttons neither the crawler nor the fuzzer may click, each for its reason:
 * - they delete or overwrite stored data, or act on every player of a group (the crawl must not
 *   change what the next run sees, and nothing here may touch other tests' players);
 * - they replace the clicking bot's own inventory on purpose (a restore, Force Load, a template
 *   applied), which the fuzzer would rightly see as items appearing or vanishing;
 * - they edit group configuration: assigning the bot's world to another group switches its
 *   inventory, by design.
 */
export const NEVER_CLICK: NeverClick[] = [
    // Confirmation dialogs: what deletes a group, a template, a backup or a version, applies a
    // template, or runs a bulk operation on every player of a group.
    { item: /^Confirm( Delete)?$/ },
    // Backups: creating one writes a file the next run lists; cleanup, restore and delete replace
    // data, and a backup entry restores on a left click and is deleted on a right click.
    { menu: /^Backup Manager$/, item: /Create New Backup|Cleanup Old Backups|Restore|Delete|^(minecraft:)?chest_minecart$/ },
    // Bulk operations and the group browser's quick actions act on every player of a group.
    { menu: /^Bulk Operations$|^Group: |^Select Group - |^Select Template - /, item: /Clear Inventories|Apply Template|Reset Stats|Export Data/ },
    // The import wizard's start button imports into storage.
    { menu: /^Import \d+\/\d+: /, item: /Start Import/ },
    // Version and death entries: a right click restores over the bot's inventory, shift-right
    // deletes; the preview menus restore with their own button. Covered by their own specs.
    HISTORY_ENTRIES,
    { menu: /^(Versions|Deaths): /, item: /^Create Snapshot$/ },
    { menu: /^(Version|Death): /, item: /^Restore This (Version|Death)$/ },
    // The group editor's delete, the template manager's create (from the bot's inventory), apply and delete.
    { item: /^Delete Group$|^Delete Template$|^Apply to Player$|^Create New Template$|^Create Template$/ },
    // Locks hold a player's inventory until an admin unlocks it.
    { menu: /^Lock Manager$/, item: /Create New Lock|Bulk Unlock/ },
    // Player details: Force Load puts the stored inventory over the bot's, Force Save writes it.
    { item: /^Force (Load|Save)$/ },
    // The inventory editor saves into the edited player's record.
    { item: /^Save Changes$|^Clear Inventory$/ },
    // Group configuration menus.
    { menu: CONFIG_MENUS },
    // A player's own menu: Go Back teleports them into another group's inventory, the restore gives
    // back what a death took. (Reset is not shown without a template.)
    { menu: /^My Inventories$/, item: /^(Go Back|Restore Last Death|Reset Inventory)$/ },
];

/**
 * {@link NEVER_CLICK}, and on Spigot the two buttons that open a menu holding a sign item: the
 * inventory search's material button (every sign in the material list) and the group editor's
 * Conditions button (its Placeholder Conditions button is an oak sign). The bots cannot read
 * those menus on Spigot, a limit of their protocol library, not of the plugin or the server:
 *
 * - Spigot (not Paper or Folia) gives a sign item the components sign_text_front and
 *   sign_text_back (ids 118 and 119), empty. Captured from Spigot 26.3 build 4665, the window
 *   items packet of the Conditions menu (11634 bytes) carries for the oak sign
 *   `76 080000 080000 080000 080000 00 0f 00  77 ...`: four messages (empty text), the absent
 *   filtered messages (00), the colour (15) and no glow (00), the vanilla encoding.
 * - The bots' minecraft-data for 26.3 reads the filtered messages as four more messages, not as
 *   an optional, so it loses its place in the packet ("array size is abnormally large", "Invalid
 *   tag: 117 > 20", "Unexpected buffer end while reading VarInt": where it stops depends on what
 *   follows) and drops the whole packet. The server logs nothing; a vanilla client reads the
 *   same encoding.
 * - The dropped packet leaves the bot's window state behind: the next menu it opens can fail to
 *   arrive. That was the "could not reopen Compare ... after left click slot 2" of the Spigot
 *   fuzz: the admin crawl had opened Conditions just before, and the first reopen of the
 *   comparison after it failed (reproduced on seed 1; without the Conditions menu opened first,
 *   or on Paper and Folia, the comparison reopens every time).
 *
 * Both menus are crawled and fuzzed on Paper and Folia. The real Minecraft 26.3 client opens
 * and shows both on Spigot 26.3 without a warning (the screenshot kit: `e2eClientSmoke` opens
 * them, `e2eClientVisual` photographs them), so on Spigot they are left out for the bots only:
 * {@link SPIGOT_SIGN_MENUS_NOTE}, written into the Spigot map.
 */
export const SPIGOT_SIGN_MENUS_NOTE =
    'Spigot: "Search by Material" (Inventory Search) and "Conditions" (Edit Group) are never clicked, so ' +
    'conditions-nether and select-material are not in this map: bot protocol library limit; real client ' +
    'verified (the real-client smoke test opens and shows both on Spigot).';

export function neverClickOn(platform: string | null | undefined): NeverClick[] {
    return platform === 'spigot'
        ? [...NEVER_CLICK,
            { menu: /^Inventory Search$/, item: /^Search by Material$/ },
            { menu: /^Edit Group: /, item: /^Conditions$/ }]
        : NEVER_CLICK;
}

/**
 * What the crawler leaves alone besides {@link NEVER_CLICK}, so the map is the same from run to
 * run, takes minutes rather than an hour, and changes no data:
 * - the filler panes around the buttons (a click on one does nothing; the fuzzer still clicks
 *   them, as a filler a player can take is a finding);
 * - the inventory editor, where a click moves a stored item (the crawl emptied the bot's own
 *   nether record that way before `/xinv mine view nether` was mapped); editor.spec.ts covers it;
 * - toggles and filters whose every state the crawler would map as a menu of its own (the
 *   comparison's and the export's options, the audit log's filters and its export to a file);
 * - all but the first entry of long lists (materials, enchantments: one leads where the others
 *   do), the second group and the second stored inventory (the same menus again), and every
 *   other bot a list shows (which ones depends on the tests that ran before).
 */
export function crawlSkip(botName: string, platform?: string | null): NeverClick[] {
    const listed: NeverClick[] = [];
    for (let slot = 1; slot < 54; slot++) listed.push({ menu: /^Select (Material|Enchantment)$/, slot });
    // Of the version and death entries (from slot 10 on) only the first: the others lead to the
    // same preview menu.
    for (let slot = 11; slot < 45; slot++) listed.push({ menu: /^(Versions|Deaths): /, slot });
    return [
        ...neverClickOn(platform).filter(rule => rule !== HISTORY_ENTRIES),
        { item: /^(minecraft:)?(gray|black|light_gray)_stained_glass_pane$/ },
        { menu: /^Editing: / },
        { menu: /^Compare: / },
        { menu: /^Export/ },
        { menu: /^Audit Log/ },
        ...listed,
        { menu: /^(Inventory Groups|Group Browser)$/, item: /^survival$/ },
        { menu: /^Player: /, item: /^survival$/ },
        { item: new RegExp(`^pw_(?!${botName.slice(3)}$)[0-9a-f]{4}$`) },
    ];
}

/**
 * Menu slots that legitimately give the player an item. None: the vault's "Claim All Items"
 * gives back what was confiscated from the player, and the bot has nothing confiscated; the
 * inventory editor, the one menu that moves real items by design, is fuzzed on its own
 * (editor.spec.ts).
 */
export const EXPECTED_GAINS: ExpectedGain[] = [];

/**
 * Gives the bot what the entry commands need: op, a stored nether inventory (for `/xinv mine
 * view nether`), by walking it into the nether with an item and back, and a death on record (so
 * the death list has an entry whose preview the crawler opens), with nothing in the inventory, so
 * nothing drops that the bot could pick up again later.
 */
export async function prepareMenuPlayer(ctx: { player: PlayerWrapper; server: ServerWrapper }): Promise<void> {
    const { player, server } = ctx;
    await player.makeOp();
    await sleep(1000);
    const home = spawnPos({ player });
    await toNether({ player, server });
    await expect(player).toHaveReceivedMessage('Inventory switched', { timeout: 10000 });
    await player.giveItem('netherrack', 3);
    await sleep(700);
    await toOverworld({ player, server }, home);
    await expect(player).toHaveReceivedMessage('→ survival', { timeout: 10000 });
    await recordDeath({ player, server });
}

/** Kills the bot with nothing in its inventory and waits until it has respawned. */
async function recordDeath(ctx: { player: PlayerWrapper; server: ServerWrapper }): Promise<void> {
    const { player, server } = ctx;
    // Not while the switch back to the overworld may still hold the player (a death then is not
    // recorded: it drops nothing).
    await sleep(2000);
    await server.execute(`clear ${player.username}`);
    await server.execute(`kill ${player.username}`);
    await server.execute('kill @e[type=item]');
    // Respawned: @e (unlike @a) selects only living players.
    const respawnBy = Date.now() + 15000;
    await sleep(500);
    while (!/passed/i.test(await server.execute(`execute if entity @e[type=player,name=${player.username}]`))) {
        if (Date.now() > respawnBy) throw new Error('bot did not respawn');
        await sleep(200);
    }
    // No second death while the menus are crawled: it would become the first entry of the death
    // list, and the preview the crawl mapped could no longer be reopened by its title (a zombie
    // killed the bot on Folia, where it respawned at night away from the spawn). Taken after the
    // death, so the recorded death and the version carry no effect.
    await server.execute(`effect give ${player.username} minecraft:resistance infinite 255 true`);
    await sleep(1000);
}

/** The menus whose slots list what other tests left behind (players, audit entries, backups). */
const LIST_MENUS = /^(Online Players|All Players|Player Lookup|Audit Log.*|Backup Manager|Template Manager|Lock Manager|Group Browser|Inventory Groups)$/;
/** The search menus: their results depend on what other tests stored. */
const SEARCH_MENUS = /^Select (Search Scope|Group)$/;
/** What a search that found nothing says when it is done. */
const SEARCH_ANSWER = 'No results found.';
/** Of the list menus, the ones whose whole list area (slots 9-44) depends on what ran before. */
const LIST_AREA = /^(Audit Log.*|Backup Manager|Template Manager|Lock Manager)$/;

interface MapLike { menus: Array<{ title: string; slots: Array<{ slot: number; name?: string; lore?: string[] }> }> }

/**
 * A menu map with what changes from run to run taken out, so it can be compared with the
 * committed snapshot: each name in `names` (this bot's) becomes PLAYER (and its id form `player`); a list slot about any
 * other bot (pw_xxxx), and the audit log's entries, are left out, since they depend on which tests
 * ran before on the same server; UUIDs become UUID, durations ("3s", "1m 20s") T, every other
 * number N (counts, sizes, times and dates), a location's signs go, and a preview's time is AGE.
 */
export function stableMenuMap<T>(map: T, names: string[]): T {
    let text = JSON.stringify(map);
    for (const name of names) {
        const id = name.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '');
        text = text.replace(new RegExp(name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'), 'gi'), 'PLAYER');
        if (id) text = text.replace(new RegExp(`\\b${id}\\b`, 'g'), 'player');
    }
    const stable = JSON.parse(text) as MapLike;
    for (const menu of stable.menus) {
        if (LIST_MENUS.test(menu.title)) {
            // A list's fillers stand where entries do not: how many depends on the entries.
            menu.slots = menu.slots.filter(slot => {
                const words = JSON.stringify(slot);
                const filler = slot.slot < 45 && /stained_glass_pane/.test((slot as { type?: string }).type ?? '');
                // Whether there is a next page, too.
                const next = /^(All Players|Audit Log.*)$/.test(menu.title) && slot.slot === 50;
                return !filler && !next && !/\bpw_[0-9a-f]{4}\b/.test(words) && !(LIST_AREA.test(menu.title) && slot.slot >= 9 && slot.slot <= 44);
            });
        }
        if (SEARCH_MENUS.test(menu.title)) {
            // A search answers in chat when it is done, which can be after the crawler's next click
            // in the same menu, and what it finds depends on what other tests stored: the chat
            // of these menus is left out.
            for (const slot of menu.slots) {
                const outcome = (slot as { leadsTo?: { messages?: string[] } }).leadsTo;
                if (outcome?.messages) delete outcome.messages;
            }
        }
        // On Folia the answer takes up to six seconds, and arrives when the crawler is in the next
        // menu: that one line is no answer to a click there. Any other line still counts.
        for (const slot of menu.slots) {
            const outcome = (slot as { leadsTo?: { messages?: string[] } }).leadsTo;
            if (!outcome?.messages?.includes(SEARCH_ANSWER)) continue;
            outcome.messages = outcome.messages.filter(line => line !== SEARCH_ANSWER);
            if (outcome.messages.length === 0) delete outcome.messages;
        }
    }
    const normalise = (value: unknown): unknown => {
        if (typeof value === 'string') {
            return value
                // A preview's title says when the version or death was taken.
                .replace(/^(Version|Death): .+$/, '$1: AGE')
                .replace(/\bpw_[0-9a-f]{4}\b/g, 'OTHER')
                .replace(/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/gi, 'UUID')
                .replace(/\b\d+[smhd](?: \d+[smhd])*\b/g, 'T')
                .replace(/\d+(?:[.,]\d+)? ?(?:B|KB|MB|GB)\b/g, 'N SIZE')
                .replace(/\d+(?:[.,]\d+)?/g, 'N')
                // A death's location: the bot respawns at a random point near spawn.
                .replace(/\(-?N, -?N, -?N\)/g, '(N, N, N)');
        }
        if (Array.isArray(value)) return value.map(normalise);
        if (value && typeof value === 'object') {
            return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, k === 'slot' || k === 'size' || k === 'depth' || k === 'count' ? v : normalise(v)]));
        }
        return value;
    };
    return normalise(stable) as T;
}
