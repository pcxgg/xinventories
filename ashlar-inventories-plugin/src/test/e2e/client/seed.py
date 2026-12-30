#!/usr/bin/env python3
"""Sample data for the real-client shots of xInventories (shots.json next to this file).

    seed.py make SEED_DIR --kit KIT --plugin xInventories.jar --port N --display :N [--paper-jar JAR]
    seed.py copy SEED_DIR SERVER_DIR [JAR...]

`make` seeds a new server folder once. xInventories keeps what players carry, so the data is made by
playing: the script starts the server itself and joins it with the real client of the screenshot
kit (KIT/scripts/shoot.sh --no-server) once per player. Gradle runs it as e2eClientSeed.

`copy` is the kit's --before-start command of e2eClientSmoke and e2eClientVisual: it copies the
seeded world and plugin data into the server folder the kit prepared, and moves every stored time
so that the newest seeded event was AGE ago. Ages ("2 hours ago") and countdowns are then the same
in every run; the dates themselves still change and are masked in shots.json.

- Worlds: a data pack adds two flat dimensions, which Paper loads as the worlds
  world_creative_plots (assigned to the creative group) and world_arena_1 (minigames).
- groups.yml: a conditional group winter_event (permission, schedule and cron), blacklists for
  creative and minigames, minigames confiscates to the vault (MOVE_TO_VAULT).
- config.yml: self-service view and death restore on, one shared slot (a locked compass in
  hotbar slot 9), no automatic backups (they would be made at every start).
- Alex, Steve and Jonas: items in survival and creative, a manual snapshot, a death (lava, fall),
  and Alex and Steve a visit to the arena (Steve's elytra, ender pearls and Sharpness V sword
  go to his vault). Jonas makes the templates starter and arena_kit.
- Mira, the shot player: items in creative for /xinv mine view, two staff edits for the audit log.
- From the console: balances, locks on Steve and Jonas, a backup, exports and bulk operations.
"""

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.request
from pathlib import Path

KIT = Path(os.environ.get("SCREENSHOT_KIT", Path(__file__).resolve().parents[5] / "screenshot-kit"))
PAPER_VERSION, PAPER_BUILD = "26.3", 273
PAPER_SHA256 = "2279e4e07120679c8847eee24565b37494b8189b7fd9f33767a3757f2f041364"
PAPER_URL = f"https://fill-data.papermc.io/v1/objects/{PAPER_SHA256}/paper-{PAPER_VERSION}-{PAPER_BUILD}.jar"
PLAYERS = ["Alex", "Steve", "Jonas", "Mira"]

FLAT = {"type": "minecraft:overworld", "generator": {"type": "minecraft:flat", "settings": {
    "biome": "minecraft:plains", "lakes": False, "features": False, "structure_overrides": [],
    "layers": [{"block": "minecraft:bedrock", "height": 1}, {"block": "minecraft:dirt", "height": 2},
               {"block": "minecraft:grass_block", "height": 1}]}}}

WINTER_EVENT = """  winter_event:
    worlds: []
    patterns: []
    priority: 40
    parent: survival
    settings:
      save-ender-chest: false
    conditions:
      require-all: true
      permission: "xinventories.group.winter_event"
      schedule:
        - start: "2026-12-20T18:00:00"
          end: "2027-01-06T23:59:00"
          timezone: "Europe/Berlin"
      cron: "* 18-23 * * *"
"""

SHARED_SLOTS = """shared-slots:
  enabled: true
  slots:
    - slot: 8
      mode: LOCK
      item:
        type: COMPASS
        display-name: "&6Server Menu"
        lore:
          - "&7Right-click to open"
"""

WAIT = "xinv whoami"  # a harmless command: each setup command is followed by half a second


def armor(head, chest, legs, feet):
    return [f"item replace entity @s armor.head with {head}", f"item replace entity @s armor.chest with {chest}",
            f"item replace entity @s armor.legs with {legs}", f"item replace entity @s armor.feet with {feet}"]


def give(*items):
    return [f"give @s {item}" for item in items]


def to_creative_and_back(creative_items):
    return (["xinv save", WAIT, "execute in creative:plots run tp @s 0 -60 0", WAIT, WAIT, "gamemode creative", "clear @s"]
            + give(*creative_items)
            + ["xinv save", WAIT, "execute in minecraft:overworld run tp @s 0 -60 0", WAIT, WAIT, "gamemode survival", WAIT])


def player_life(name, kit, death, after_death, creative_items):
    """A survival kit and a snapshot, a death away from spawn, a smaller kit, then a creative visit."""
    return (["gamemode survival", "clear @s", "experience set @s 0 levels"] + kit
            + [f"xinv snapshot {name} Before the nether trip", WAIT, "tp @s 300 -60 300", WAIT,
               f"damage @s 200 {death}", WAIT, WAIT, "clear @s"]
            + after_death + to_creative_and_back(creative_items))


def arena_visit(name, before, arena_items, after):
    return (["gamemode survival"] + before + [f"xinv snapshot {name} Before the arena event", WAIT,
            "execute in arena:1 run tp @s 0 -60 0", WAIT, WAIT, WAIT] + arena_items
            + ["xinv save", WAIT, "execute in minecraft:overworld run tp @s 0 -60 0", WAIT, WAIT] + after + [WAIT])


SESSIONS = [
    ("Alex", player_life("Alex",
        give("diamond_sword[enchantments={sharpness:5,unbreaking:3}]", "diamond_pickaxe[enchantments={efficiency:4,fortune:3}]",
             "bow[enchantments={power:3}]", "cooked_beef 24", "torch 64", "oak_log 32", "cobblestone 64", "iron_ingot 18",
             "arrow 48", "golden_apple 3", "water_bucket")
        + armor("iron_helmet", "diamond_chestplate", "iron_leggings", "iron_boots") + ["experience add @s 23 levels"],
        "minecraft:lava",
        give("stone_sword", "iron_pickaxe", "bread 12", "oak_planks 40", "torch 16", "crafting_table")
        + armor("leather_helmet", "iron_chestplate", "leather_leggings", "leather_boots") + ["experience add @s 4 levels"],
        ["quartz_block 64", "glass 64", "spruce_planks 64", "spruce_stairs 32", "lantern 16", "white_concrete 64",
         "flower_pot 8", "oak_leaves 32", "sea_lantern 12"])),
    ("Steve", player_life("Steve",
        give("netherite_sword[enchantments={sharpness:4,looting:3}]", "netherite_pickaxe[enchantments={efficiency:5,silk_touch:1}]",
             "elytra", "firework_rocket 32", "ender_pearl 8", "golden_carrot 32", "obsidian 20", "diamond 9", "shulker_box",
             "totem_of_undying")
        + armor("diamond_helmet", "diamond_chestplate", "diamond_leggings", "diamond_boots") + ["experience add @s 41 levels"],
        "minecraft:fall",
        give("diamond_sword[enchantments={sharpness:3}]", "diamond_pickaxe[enchantments={efficiency:3}]", "cooked_porkchop 20",
             "stone 64", "ender_pearl 4", "torch 32", "diamond 3")
        + armor("iron_helmet", "iron_chestplate", "iron_leggings", "iron_boots") + ["experience add @s 12 levels"],
        ["stone_bricks 64", "mossy_stone_bricks 64", "oak_log 64", "glass_pane 32", "lantern 16", "cobblestone_wall 32",
         "vine 16", "birch_planks 64"])),
    ("Jonas", ["gamemode survival", "clear @s"]
        + give("stone_sword", "stone_pickaxe", "stone_axe", "bread 16", "torch 32", "oak_planks 32", "white_bed")
        + armor("leather_helmet", "leather_chestplate", "leather_leggings", "leather_boots")
        + ["xinv template create starter", WAIT, "clear @s"]
        + give("iron_sword", "bow", "arrow 32", "golden_apple 2", "cooked_beef 16", "shield")
        + armor("iron_helmet", "iron_chestplate", "iron_leggings", "iron_boots")
        + ["xinv template create arena_kit", WAIT, "clear @s"]
        + give("iron_axe", "iron_shovel", "wheat_seeds 40", "wheat 23", "bone_meal 18", "carrot 30", "potato 12",
               "oak_sapling 6", "composter")
        + armor("chainmail_helmet", "iron_chestplate", "leather_leggings", "iron_boots")
        + ["experience add @s 9 levels", "xinv snapshot Jonas Weekly snapshot", WAIT, "tp @s -250 -60 180", WAIT,
           "damage @s 200 minecraft:fall", WAIT, WAIT] + give("wooden_hoe", "bread 6") + ["xinv save", WAIT]),
    ("Mira", ["gamemode survival", "clear @s", "execute in creative:plots run tp @s 0 -60 0", WAIT, WAIT, "gamemode creative", "clear @s"]
        + give("cherry_planks 64", "cherry_log 48", "pink_petals 32", "lantern 20", "glass_pane 64", "cherry_stairs 32",
               "cherry_slab 32", "moss_block 24", "flowering_azalea 6", "chain 16", "lightning_rod 2", "copper_block 12")
        + ["xinv save", WAIT, "execute in minecraft:overworld run tp @s 0 -60 0", WAIT, WAIT, "gamemode survival",
           "clear @s", WAIT]),
    # Steve's elytra, ender pearls and Sharpness V sword are confiscated on entering the arena.
    ("Steve", arena_visit("Steve", give("elytra", "diamond_sword[enchantments={sharpness:5}]"),
        give("iron_sword", "bow", "arrow 32", "golden_apple 2", "cooked_beef 16", "shield"), [])),
    ("Alex", arena_visit("Alex", give("iron_axe", "cooked_salmon 9", "map", "lantern 4"),
        give("stone_sword", "bow", "arrow 16", "bread 8"), give("spyglass"))),
]

CONSOLE_BEFORE = [
    "xinv world assign world_creative_plots creative",
    "xinv world assign world_arena_1 minigames",
    "gamerule immediate_respawn true",
    "gamerule keep_inventory false",
    "xinv restrict minigames mode blacklist",
    "xinv restrict minigames add ELYTRA",
    "xinv restrict minigames add ENDER_PEARL",
    "xinv restrict minigames add *:SHARPNESS:5+",
    "xinv restrict minigames strip add TOTEM_OF_UNDYING",
    "xinv restrict creative mode blacklist",
    "xinv restrict creative add BEDROCK",
    "xinv restrict creative add COMMAND_BLOCK",
]

CONSOLE_AFTER = [
    # Written to storage since 1.3.1 (before, balances of offline players were lost at a restart).
    "xinv balance set Alex survival 1250.50",
    "xinv balance set Steve survival 3400",
    "xinv balance set Jonas survival 420",
    "xinv balance set Mira survival 980",
    "xinv balance set Steve creative 150",
    "xinv lock Steve 1d checking a dupe report",
    "xinv lock Jonas 12h reviewing a farm",
    "xinv backup create before-reset",
    "xinv export Alex survival",
    "xinv bulk export survival survival-2026-12",
    "xinv bulk apply-template minigames arena_kit --confirm",
    "xinv bulk export creative creative-2026-12",
    "xinv bulk reset-stats minigames --confirm",
]

# Two staff edits in the inventory editor (moving an item), for the audit log.
AUDIT_EDITS = {"setup": ["gamemode survival"], "shots": [
    {"name": "edit-jonas", "command": "/xinv gui editor Jonas survival", "steps": [{"click": 0}, {"click": 14}], "crop": False},
    {"name": "edit-alex", "command": "/xinv gui editor Alex survival", "steps": [{"click": 1}, {"click": 16}], "crop": False},
]}


class Server:
    def __init__(self, folder, paper_jar, log):
        self.folder, self.paper_jar, self.log = folder, paper_jar, log
        self.process = None

    def start(self):
        offset = self.log.stat().st_size if self.log.exists() else 0
        self.process = subprocess.Popen(["java", "-Xms1G", "-Xmx2G", "-jar", str(self.paper_jar), "--nogui"],
                                        cwd=self.folder, stdin=subprocess.PIPE, stdout=self.log.open("ab"),
                                        stderr=subprocess.STDOUT, text=True)
        for _ in range(300):
            with self.log.open() as f:
                f.seek(offset)
                if "Done (" in f.read():
                    return
            if self.process.poll() is not None:
                sys.exit(f"The server stopped, see {self.log}")
            time.sleep(1)
        sys.exit("The server did not start in 5 minutes")

    def command(self, line, pause=1.5):
        print("console>", line)
        self.process.stdin.write(line + "\n")
        self.process.stdin.flush()
        time.sleep(pause)

    def stop(self):
        if self.process and self.process.poll() is None:
            self.command("stop", 0)
            try:
                self.process.wait(90)
            except subprocess.TimeoutExpired:
                self.process.kill()


def paper(path):
    if path:
        return Path(path).resolve()
    cache = Path(os.environ.get("SHOTS_CACHE_DIR", Path.home() / ".cache" / "screenshot-kit"))
    jar = cache / f"paper-{PAPER_VERSION}-{PAPER_BUILD}.jar"
    if not jar.exists():
        cache.mkdir(parents=True, exist_ok=True)
        data = urllib.request.urlopen(PAPER_URL).read()
        if hashlib.sha256(data).hexdigest() != PAPER_SHA256:
            sys.exit("The Paper download does not match its SHA-256")
        jar.write_bytes(data)
    return jar


def client(name, shot_list, port, display, work, label=None):
    out = work / (label or name.lower())
    if out.exists():
        out = Path(tempfile.mkdtemp(prefix=out.name + "-", dir=work))
    out.mkdir(parents=True, exist_ok=True)
    list_file = out / "seed.json"
    list_file.write_text(json.dumps(shot_list, indent=1))
    print(f"Playing as {name}")
    result = subprocess.run([str(KIT / "scripts" / "shoot.sh"), "--no-server", "--port", str(port), "--display", display,
                             "--username", name, "--shots", str(list_file), "--out", str(out),
                             "--game-dir", str(work / "client")], cwd=KIT)
    if result.returncode != 0:
        sys.exit(f"The session as {name} failed, see {out}/logs")


def edit_files(folder):
    plugin = folder / "plugins" / "Ashlar-Inventories"
    config = plugin / "config.yml"
    text = config.read_text(encoding="utf-8")
    text = re.sub(r"(\n  view:\n(?:\s*#.*\n)*\s*enabled:) false", r"\1 true", text, count=1)
    text = re.sub(r"(\n  death-restore:\n(?:\s*#.*\n)*\s*enabled:) false", r"\1 true", text, count=1)
    text, slots = re.subn(r"\nshared-slots:\n  enabled: true\n(?:\s*#.*\n)*  slots: \[\]\n", lambda _: "\n" + SHARED_SLOTS, text, count=1)
    if slots != 1:
        sys.exit("config.yml has no empty shared-slots section to fill")
    text = re.sub(r"(\nbackup:\n(?:\s*#.*\n)*\s*auto-backup:) true", r"\1 false", text, count=1)
    config.write_text(text, encoding="utf-8")

    groups = plugin / "groups.yml"
    text = groups.read_text(encoding="utf-8")
    minigames = text.index("  minigames:")
    text = text[:minigames] + text[minigames:].replace("on-violation: REMOVE", "on-violation: MOVE_TO_VAULT", 1)
    groups.write_text(text, encoding="utf-8")


def add_winter_event(folder):
    """After the players have played: they are operators, so on a winter evening the group would take their inventories."""
    groups = folder / "plugins" / "Ashlar-Inventories" / "groups.yml"
    text = groups.read_text(encoding="utf-8")
    index = text.index("default-group:")
    groups.write_text(text[:index] + WINTER_EVENT + text[index:], encoding="utf-8")


# How long before the copy the newest seeded event happened (see copy): ages read "2 hours ago".
AGE_MILLIS = (2 * 60 + 20) * 60 * 1000
# Stored times are epoch milliseconds; those within a day of the seed are moved.
DAY_MILLIS = 24 * 60 * 60 * 1000
EPOCH_MILLIS = re.compile(rb"(?<![0-9])1[0-9]{12}(?![0-9])")


def make(args):
    global KIT
    if args.kit:
        KIT = Path(args.kit).resolve()
    folder = Path(args.seed_dir).resolve()
    if folder.exists():
        shutil.rmtree(folder)
    (folder / "plugins").mkdir(parents=True)
    shutil.copy(args.plugin, folder / "plugins")
    for name in PLAYERS:
        subprocess.run([sys.executable, "-I", str(KIT / "scripts" / "prepare-server.py"), str(folder), str(args.port), name],
                       check=True)
    pack = folder / "world" / "datapacks" / "screenshot-worlds"
    (pack / "data" / "creative" / "dimension").mkdir(parents=True, exist_ok=True)
    (pack / "data" / "arena" / "dimension").mkdir(parents=True, exist_ok=True)
    (pack / "pack.mcmeta").write_text(json.dumps({"pack": {"description": "Flat worlds for the xInventories shots",
                                                           "min_format": 121, "max_format": 121}}))
    (pack / "data" / "creative" / "dimension" / "plots.json").write_text(json.dumps(FLAT))
    (pack / "data" / "arena" / "dimension" / "1.json").write_text(json.dumps(FLAT))

    started = int(time.time() * 1000)
    work = Path(tempfile.mkdtemp(prefix="seed-", dir=folder.parent))
    server = Server(folder, paper(args.paper_jar), work / "server.log")
    try:
        # First start: the plugin writes its files and loads the two new worlds.
        server.start()
        for line in CONSOLE_BEFORE:
            server.command(line)
        server.stop()
        edit_files(folder)
        server.start()
        for name, setup in SESSIONS:
            client(name, {"setup": setup, "shots": [{"name": "seed-done", "command": "/xinv gui", "crop": False}]},
                   args.port, args.display, work)
        for line in CONSOLE_AFTER:
            server.command(line, 3)
        client("Mira", AUDIT_EDITS, args.port, args.display, work, "mira-audit")
        time.sleep(35)  # the audit log is written every 30 seconds
    finally:
        server.stop()
    add_winter_event(folder)
    (folder / "seed.json").write_text(json.dumps({"started": started, "finished": int(time.time() * 1000)}))
    print(f"Seeded {folder} (logs in {work})")


def shift_bytes(data, low, high, delta):
    def moved(match):
        value = int(match.group(0))
        return str(value + delta).encode() if low <= value <= high else match.group(0)
    return EPOCH_MILLIS.sub(moved, data)


def shift_times(plugin_dir, low, high, delta):
    """Moves every stored time between low and high (epoch ms) by delta, wherever xInventories keeps it."""
    import gzip
    import sqlite3
    for path in sorted(plugin_dir.rglob("*")):
        if not path.is_file() or "libraries" in path.parts:
            continue
        if path.suffix in (".yml", ".json", ".txt"):
            path.write_bytes(shift_bytes(path.read_bytes(), low, high, delta))
        elif path.suffix == ".gz":
            with gzip.open(path, "rb") as f:
                data = shift_bytes(f.read(), low, high, delta)
            with open(path, "wb") as raw, gzip.GzipFile(fileobj=raw, mode="wb", mtime=0, filename="") as f:
                f.write(data)
        elif path.suffix == ".db":
            db = sqlite3.connect(path)
            for (table,) in db.execute("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'"):
                for column in db.execute(f'PRAGMA table_info("{table}")').fetchall():
                    if column[2].upper().startswith("INT"):
                        db.execute(f'UPDATE "{table}" SET "{column[1]}" = "{column[1]}" + ? WHERE "{column[1]}" BETWEEN ? AND ?',
                                   (delta, low, high))
            db.commit()
            db.close()
        name = EPOCH_MILLIS.sub(lambda m: str(int(m.group(0)) + delta).encode() if low <= int(m.group(0)) <= high
                                else m.group(0), path.name.encode()).decode()
        if name != path.name:
            path = path.rename(path.with_name(name))
        stat = path.stat()
        if low <= stat.st_mtime * 1000 <= high:
            seconds = stat.st_mtime + delta / 1000
            os.utime(path, (seconds, seconds))


def copy(args):
    seed = Path(args.seed_dir).resolve()
    target = Path(args.server_dir).resolve()
    times = json.loads((seed / "seed.json").read_text())
    # The worlds (with the data pack), the names of the seeded players and the plugin's data; not
    # the plugin jar, server.properties, ops.json or the whitelist, which the kit wrote for this run.
    for name in ("world", "world_nether", "world_the_end", "world_creative_plots", "world_arena_1"):
        if (seed / name).is_dir():
            shutil.rmtree(target / name, ignore_errors=True)
            shutil.copytree(seed / name, target / name, ignore=shutil.ignore_patterns("session.lock"))
    if (seed / "usercache.json").is_file():
        shutil.copy(seed / "usercache.json", target / "usercache.json")
    plugin_dir = target / "plugins" / "Ashlar-Inventories"
    shutil.rmtree(plugin_dir, ignore_errors=True)
    shutil.copytree(seed / "plugins" / "Ashlar-Inventories", plugin_dir, ignore=shutil.ignore_patterns("libraries"))

    newest = times["finished"]
    delta = int(time.time() * 1000) - AGE_MILLIS - newest
    shift_times(plugin_dir, times["started"] - DAY_MILLIS, times["finished"] + 2 * DAY_MILLIS, delta)
    print(f"Copied the seeded data from {seed} into {target}, its times moved by {delta / 3_600_000:.2f} h")


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    sub = parser.add_subparsers(dest="mode", required=True)
    m = sub.add_parser("make", help="seed a new server folder")
    m.add_argument("seed_dir")
    m.add_argument("--kit", help="the screenshot kit (default: $SCREENSHOT_KIT or ../screenshot-kit)")
    m.add_argument("--plugin", required=True)
    m.add_argument("--port", type=int, required=True)
    m.add_argument("--display", required=True)
    m.add_argument("--paper-jar")
    c = sub.add_parser("copy", help="copy a seeded folder into the kit's server folder (--before-start)")
    c.add_argument("seed_dir")
    c.add_argument("server_dir")
    c.add_argument("jars", nargs="*")
    args = parser.parse_args()
    make(args) if args.mode == "make" else copy(args)


if __name__ == "__main__":
    main()
