import { describe, expect, sleep, test } from '@plugwright/runner';
import { MYSQL_ONLY } from './support/environments.js';
import { type Database, DatabaseRelay, databaseOf, query, useDatabasePort } from './support/mysql.js';
import { e2ePorts } from './support/ports.js';
import { countItem, offlineUuid, reloadXinv, waitFor } from './support/run-dir.js';
import { NETHER_GROUP, OVERWORLD_GROUP, spawnPos, toNether, toOverworld } from './support/worlds.js';

// Real players on MySQL storage: the 'mysql' server keeps inventories in a throwaway MariaDB
// (gradle/e2e.gradle, e2eDatabase). An inventory saved by a world change and a relog must be in the
// database's own table, and come back from there once the plugin's cache no longer holds it.
//
// Then the database goes away while a player is online, and comes back: the server is pointed
// (by /xinv reload) at a relay to its database that this spec cuts and restores. While it is cut
// the player keeps what they carry and is not switched; once it is back the plugin reconnects by
// itself (no reload), brings the player up to date and makes the held switch, and nothing carried
// during the outage is lost or doubled. One file, so the outage runs after the save and load.
const ENV = 'mysql';

/** Rows of the player in the player data table: `group_name gamemode` per record. */
function storedRecords(uuid: string): string[] {
    return query(databaseOf(ENV), `SELECT group_name, gamemode FROM xinventories_player_data WHERE uuid = '${uuid}' ORDER BY group_name, gamemode`);
}

describe.serial('real players on MySQL storage', MYSQL_ONLY, () => {
    let home = { x: 0.5, y: 80, z: 0.5 };

    test('the plugin starts on MySQL and says it is connected', async ({ player, server }) => {
        await expect(server).toHaveReceivedMessage('[Ashlar-Inventories] MySQL storage initialized successfully', { since: 0, timeout: 15000 });
        await player.makeOp();
        player.chat('/xinv status');
        await expect(player).toHaveReceivedMessage('MYSQL, connected', { timeout: 10000 });
    });

    test('an inventory saved on a world change is in the database and comes back from it', async ({ player, server }) => {
        await sleep(1000);
        await player.makeOp();
        home = spawnPos({ player });
        const uuid = offlineUuid(player.username);
        await player.giveItem('diamond', 5);
        await expect(player).toContainItem('diamond');

        await toNether({ player, server });
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { timeout: 10000 });
        await waitFor(() => countItem(player, 'diamond') === 0, 'the empty nether inventory');
        await player.giveItem('netherrack', 2);
        await expect(player).toContainItem('netherrack');

        // The save of the survival inventory reaches the database (write-behind, a few seconds).
        await waitFor(() => storedRecords(uuid).some(row => row.startsWith(`${OVERWORLD_GROUP}\t`)),
            'a survival record in xinventories_player_data', 20000);

        // Nothing left in the plugin's cache: the next load has to read the database.
        const cleared = await server.execute('xinv cache clear');
        expect(cleared.replace(/§[0-9a-fk-orx]/gi, '')).toContain('Cache cleared');

        await sleep(600); // anti-dupe treats sub-500ms group switches as suspicious
        await toOverworld({ player, server }, home);
        await expect(player).toHaveReceivedMessage(`Inventory switched: ${NETHER_GROUP} → ${OVERWORLD_GROUP}`, { timeout: 10000 });
        await waitFor(() => countItem(player, 'diamond') === 5, 'five diamonds back from the database');
        expect(countItem(player, 'netherrack')).toBe(0);
    });

    test('a relog loads the inventory from the database again, and both groups are stored', async ({ player, server }) => {
        const uuid = offlineUuid(player.username);
        await player.makeOp();
        await player.giveItem('emerald', 3);
        await expect(player).toContainItem('emerald');
        await player.rejoin();
        await sleep(500);
        await waitFor(() => storedRecords(uuid).some(row => row.startsWith(`${OVERWORLD_GROUP}\t`)), 'the quit saved to the database', 20000);
        await server.execute('xinv cache clear');
        await player.rejoin();
        await waitFor(() => countItem(player, 'emerald') === 3, 'three emeralds after the second relog, read from the database');
    });
});

// Provoked on purpose, and only these lines: the plugin says once that it lost the connection
// and is in protected mode, and a version (the history entry of a switch or a save) that could
// not be written logs its failure; StorageService keeps that version in pending-history.yml and
// writes it once storage is back (the last test reads the database). A failed save of a player,
// a failed read reported as unreadable, or any other xInventories error still fails the test.
// With the read that waits for the database given up as soon as storage is marked lost, the
// first world change is held within seconds (see that test).
// HikariCP's own warning about the connection that broke, with its stack trace: since 2.0 the
// libraries log straight to the server's logger (Mortar), no longer through the plugin's.
const OUTAGE_ERRORS = { timeoutMs: 180_000, allowErrors: [
    /\[com\.zaxxer\.hikari\.pool\.ProxyConnection\] Ashlar Inventories - Connection .+ marked as broken because of SQLSTATE\(08S01\)/,
    /\[Ashlar-Inventories\] Lost the connection to MYSQL storage \(.+\)\. Ashlar Inventories is in protected mode: /,
    /\[Ashlar-Inventories\] Failed to save version [0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/,
] };

describe.serial('the database goes away while a player is online, and comes back', MYSQL_ONLY, () => {
    // Read when the first test runs: the file is loaded in every environment, and only this one
    // has the database.
    let db: Database;
    let relay: DatabaseRelay;
    let home = { x: 0.5, y: 80, z: 0.5 };

    test('the plugin reconnects through the relay on a reload', async ({ player }) => {
        db = databaseOf(ENV);
        const relayPort = e2ePorts(ENV).mysqlRelay;
        relay = new DatabaseRelay(relayPort, db);
        await relay.restore();
        useDatabasePort(ENV, relayPort);
        await player.makeOp();
        await reloadXinv(player);
        await waitFor(() => relay.connections > 0, 'the plugin connected through the relay', 20000);
        const status = player.getMessageBufferIndex();
        player.chat('/xinv status');
        await expect(player).toHaveReceivedMessage('MYSQL, connected', { since: status, timeout: 10000 });
    });

    test('while the database is away the player keeps what they carry and is not switched', OUTAGE_ERRORS, async ({ player, server }) => {
        await sleep(1000);
        await player.makeOp();
        home = spawnPos({ player });
        await player.giveItem('emerald', 4);
        await expect(player).toContainItem('emerald');
        // Let the save that holds the emeralds reach the database before it goes away.
        await server.execute(`xinv save ${player.username}`);
        await waitFor(() => query(db, `SELECT COUNT(*) FROM xinventories_player_data WHERE uuid = '${offlineUuid(player.username)}'`)[0] !== '0',
            'the emeralds saved', 20000);

        await relay.cut();
        const cutAt = Date.now();
        await toNether({ player, server });
        // Held within seconds: the load that waits for the database gives up as soon as the
        // health check (at most 5 s for a connection) finds it gone, not after the pool's 30 s.
        await expect(player).toHaveReceivedMessage('so your inventory was not switched', { timeout: 20000 });
        console.log(`[mysql] the world change was held ${Date.now() - cutAt} ms after the database went away`);
        await expect(player).not.toHaveReceivedMessage('Inventory switched', { timeout: 1500 });
        expect(countItem(player, 'emerald')).toBe(4);

        const status = player.getMessageBufferIndex();
        player.chat('/xinv status');
        await expect(player).toHaveReceivedMessage('connection lost', { since: status, timeout: 10000 });

        // What the player picks up meanwhile stays with what they carry.
        await player.giveItem('gold_ingot', 1);
        await expect(player).toContainItem('gold_ingot');
    });

    test('once the database is back the player is caught up and the held switch is made, without a reload',
        OUTAGE_ERRORS, async ({ player, server }) => {
            const marker = player.getMessageBufferIndex();
            await relay.restore();
            // The background reconnect: 5 s after the failure, then twice as long each time.
            await expect(player).toHaveReceivedMessage('Inventory storage is back; your inventory is up to date.', { since: marker, timeout: 90000 });
            await expect(player).toHaveReceivedMessage(`Inventory switched: ${OVERWORLD_GROUP} → ${NETHER_GROUP}`, { since: marker, timeout: 15000 });
            await waitFor(() => countItem(player, 'emerald') === 0 && countItem(player, 'gold_ingot') === 0, 'the nether inventory');

            await sleep(600); // anti-dupe treats sub-500ms group switches as suspicious
            await toOverworld({ player, server }, home);
            await expect(player).toHaveReceivedMessage(`Inventory switched: ${NETHER_GROUP} → ${OVERWORLD_GROUP}`, { timeout: 15000 });
            await waitFor(() => countItem(player, 'emerald') === 4 && countItem(player, 'gold_ingot') === 1,
                'the four emeralds and the gold ingot carried through the outage');
            await sleep(1000);
            expect(countItem(player, 'emerald')).toBe(4);
            expect(countItem(player, 'gold_ingot')).toBe(1);
        });

    test('the relay is left and the plugin is pointed at the database again', async ({ player }) => {
        useDatabasePort(ENV, db.port);
        await player.makeOp();
        await reloadXinv(player);
        // The switch to the direct connection writes the waiting saves through the old one first
        // and then closes it: cut the relay only once nothing uses it any more.
        await waitFor(() => relay.connections === 0, 'the old connection pool closed', 30000);
        await relay.cut();
        const status = player.getMessageBufferIndex();
        player.chat('/xinv status');
        await expect(player).toHaveReceivedMessage('MYSQL, connected', { since: status, timeout: 10000 });
    });
});
