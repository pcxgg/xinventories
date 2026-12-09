import { test } from '@plugwright/runner';
import { ADMIN_SHARDS, fuzzAdminShard } from '../support/fuzz.js';

// The GUI fuzzer on the admin menus of shard b (support/fuzz.ts, ADMIN_SHARDS.b), every action of
// every menu to the end: an unfinished menu fails. ./gradlew e2eFuzzAdmin runs the three shards on
// Paper one after another; docs/TESTING.md shows how to run them at the same time on three servers.
test(`no click sequence takes an item out of an admin menu or puts one in (shard b: ${ADMIN_SHARDS.b.length} menus)`,
    { environments: ['local', 'paper2', 'paper3', 'folia', 'folia2', 'folia3', 'spigot'], timeoutMs: 170 * 60_000 },
    ctx => fuzzAdminShard(ctx, 'b'));
