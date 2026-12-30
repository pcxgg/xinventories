import { createHash } from 'node:crypto';
import * as fs from 'node:fs';
import * as http from 'node:http';
import { expect, test } from '@plugwright/runner';
import { EVERY_PLATFORM } from './support/environments.js';
import { e2ePorts } from './support/ports.js';
import { ENVIRONMENT, runFile } from './support/run-dir.js';

/**
 * The PCX service commands against a stand-in for api.pcx.sh. gradle/e2e.gradle starts the local server
 * with -Dxinventories.service.url=http://127.0.0.1:<port> (e2eServicePort, block + 25), and each
 * test listens there only while it runs. The start-up check found nothing listening, so the plugin
 * started without an answer, which is what the first command here relies on: it asks the stand-in.
 */
// Read when a test runs: the file is loaded in every environment, also those that do not run it.
const port = (): number => e2ePorts(ENVIRONMENT).service[ENVIRONMENT];

const RECORD = JSON.stringify({
    name: 'xInventories',
    latest: '9.9.9',
    latest_url: 'https://example.org/xinventories/9.9.9',
    announcements: [],
    compatibility: { minecraft: {} },
    unsafe_versions: [],
    changelog: [{ version: '9.9.9', date: '2027-01-01', notes: ['A note from the stand-in.'] }],
});

const TRANSLATION = 'no-permission: "<red>Sem permissao."\n';

interface Seen {
    method: string;
    path: string;
    body: string;
}

/** Runs [fn] while a stand-in service answers on its port; returns what it was asked. */
async function withStandIn(fn: (seen: Seen[]) => Promise<void>): Promise<Seen[]> {
    const seen: Seen[] = [];
    const server = http.createServer((req, res) => {
        let body = '';
        req.on('data', (chunk) => (body += chunk));
        req.on('end', () => {
            const path = req.url ?? '';
            seen.push({ method: req.method ?? '', path, body });
            if (req.method === 'GET' && path === '/v1/plugins/xinventories') {
                res.writeHead(200, { 'Content-Type': 'application/json' }).end(RECORD);
            } else if (req.method === 'GET' && path === '/v1/plugins/xinventories/translations/pt_br') {
                const sha = createHash('sha256').update(TRANSLATION, 'utf8').digest('hex');
                res.writeHead(200, { 'Content-Type': 'text/yaml', 'X-Pcx-Sha256': sha }).end(TRANSLATION);
            } else if (req.method === 'POST' && path === '/v1/reports') {
                res.writeHead(201, { 'Content-Type': 'application/json' })
                    .end(JSON.stringify({ id: 'e2e', url: 'https://paste.pcx.sh/e2e', expires: '2027-01-01T00:00:00Z' }));
            } else {
                res.writeHead(404, { 'Content-Type': 'application/json' }).end('{"error":{"code":"not_found"}}');
            }
        });
    });
    await new Promise<void>((resolve) => server.listen(port(), '127.0.0.1', resolve));
    try {
        await fn(seen);
    } finally {
        await new Promise<void>((resolve) => server.close(() => resolve()));
    }
    return seen;
}

test('/xinv changelog asks the service and lists its releases', EVERY_PLATFORM, async ({ player }) => {
    await player.makeOp();
    const seen = await withStandIn(async () => {
        player.chat('/xinv changelog');
        await expect(player).toHaveReceivedMessage('Ashlar Inventories releases (this server runs ', { timeout: 10000 });
        await expect(player).toHaveReceivedMessage('9.9.9 2027-01-01');
        await expect(player).toHaveReceivedMessage('A note from the stand-in.');
    });
    expect(seen.map((s) => `${s.method} ${s.path}`)).toContain('GET /v1/plugins/xinventories');
    expect(seen.every((s) => s.body === '')).toBe(true);
});

test('/xinv language download saves a checked translation', EVERY_PLATFORM, async ({ player }) => {
    await player.makeOp();
    const file = runFile(ENVIRONMENT, 'plugins', 'Ashlar-Inventories', 'lang', 'pt_br.yml');
    fs.rmSync(file, { force: true });
    try {
        await withStandIn(async () => {
            player.chat('/xinv language download pt_br');
            await expect(player).toHaveReceivedMessage('Saved lang/pt_br.yml', { timeout: 10000 });
        });
        const text = fs.readFileSync(file, 'utf8');
        expect(text.startsWith('# Downloaded with /ashinv language download.')).toBe(true);
        expect(text.endsWith(TRANSLATION)).toBe(true);
    } finally {
        fs.rmSync(file, { force: true });
    }
});

test('/xinv report shows the report first and sends it only on confirm', EVERY_PLATFORM, async ({ player }) => {
    await player.makeOp();
    const seen = await withStandIn(async (asked) => {
        player.chat('/xinv report e2e notes');
        await expect(player).toHaveReceivedMessage('This error report would be sent to the Ashlar Inventories author:', { timeout: 10000 });
        await expect(player).toHaveReceivedMessage('Run /ashinv report confirm within 5 minutes to send it.');
        const preview = fs.readFileSync(runFile(ENVIRONMENT, 'plugins', 'Ashlar-Inventories', 'report-preview.txt'), 'utf8');
        expect(preview).toContain('e2e notes');
        expect(asked.length).toBe(0);

        player.chat('/xinv report confirm');
        await expect(player).toHaveReceivedMessage('Report sent: https://paste.pcx.sh/e2e', { timeout: 10000 });
    });
    const posts = seen.filter((s) => s.method === 'POST');
    expect(posts.length).toBe(1);
    const body = JSON.parse(posts[0].body);
    expect(body.plugin).toBe('xinventories');
    expect(body.minecraft_version).toBe('26.3');
    expect(body.notes).toBe('e2e notes');
    expect(body.config).toContain('storage:');
});
