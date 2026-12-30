/**
 * Every LocalMode environment in gradle/e2e.gradle runs every spec file. These options pin a test (or a
 * describe.serial block) to the server it was written for:
 * - local:    plain server, xInventories with server-files/groups.yml (survival + nether)
 * - imports:  + Multiverse-Core/Multiverse-Inventories and a PerWorldInventory data folder
 * - myworlds: + BKCommonLib/MyWorlds and a Multiverse-Inventories data folder (no plugin)
 * - folia, spigot: the 'local' setup on a Folia or Spigot server jar (platform smoke runs)
 * - outage:   the 'local' setup with MySQL settings pointing at a closed port (protected mode)
 * - mysql:    the 'local' setup on MySQL storage (a throwaway MariaDB)
 * - proxyVelocity: Velocity with the companion in front of a Paper and a Folia backend
 * - the version matrix rows (MATRIX): the 'local' setup on every server the plugin claims
 */
export const LOCAL_ONLY = { environments: ['local'] };
export const IMPORTS_ONLY = { environments: ['imports'] };
export const MYWORLDS_ONLY = { environments: ['myworlds'] };
export const OUTAGE_ONLY = { environments: ['outage'] };
export const MYSQL_ONLY = { environments: ['mysql'] };
/**
 * The version matrix rows (e2eMatrix), named `<platform>-<version with _ for .>` as gradle/e2e.gradle
 * names them; keep the two lists in step. A row whose server jar was not given is simply not run.
 */
export const MATRIX = [
    'paper-1_20_5', 'paper-1_20_6', 'paper-1_21_1', 'paper-1_21_4', 'paper-1_21_11', 'paper-26_1_2', 'paper-26_2', 'paper-26_3',
    'folia-1_20_6', 'folia-1_21_4', 'folia-1_21_11', 'folia-26_1_2', 'folia-26_2', 'folia-26_3',
    'spigot-1_20_6', 'spigot-1_21_1', 'spigot-1_21_4', 'spigot-1_21_11', 'spigot-26_1_2', 'spigot-26_2', 'spigot-26_3',
];
/**
 * The platform smoke subset: the plugin loads and names the platform, a world switch separates
 * inventories, a relog restores. On Folia and Spigot 26.3 and on every row of the version matrix.
 */
export const SMOKE = { environments: ['local', 'folia', 'spigot', ...MATRIX] };
/** What the plugin's start-up line ("Running on <name>") calls each platform (`server.platform`). */
export const PLATFORMS: Record<string, string> = { paper: 'Paper', folia: 'Folia', spigot: 'Spigot' };
/** The servers that carry the test plugin on the public API (api-consumer) and PlaceholderAPI. */
export const API_CONSUMER = { environments: ['local', 'folia', 'spigot'] };
