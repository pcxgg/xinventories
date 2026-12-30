import * as fs from 'node:fs';
import { runFile } from './run-dir.js';

/**
 * The ports of this plugin's block (gradle/e2e.gradle, e2eBlock) that the specs need besides the
 * servers' own: gradle/e2e.gradle stages them in every environment's run directory as
 * xinv-e2e-ports.json, so moving the block (-Pe2eBlock) moves the specs with it.
 */
export interface E2ePorts {
    block: number;
    /** The PCX service stand-in service.spec.ts starts for each platform's server, which asks it. */
    service: Record<string, number>;
    /** The relay to the mysql environment's database that mysql.spec.ts cuts. */
    mysqlRelay: number;
    /** The proxy environment's throwaway Redis. */
    redis: number;
}

/** The ports staged in [environment]'s run directory (a proxy backend's: `<proxy>/<backend>`). */
export function e2ePorts(environment: string): E2ePorts {
    const file = runFile(environment, 'xinv-e2e-ports.json');
    if (!fs.existsSync(file)) throw new Error(`${file} is missing: gradle/e2e.gradle stages it in every environment`);
    return JSON.parse(fs.readFileSync(file, 'utf8')) as E2ePorts;
}
