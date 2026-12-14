/*
 * Generates proxy/src/main/resources/privacy/progress-vars.txt, the varps and varbit bits that the
 * recording privacy filter zeroes for the quest and account-progress settings.
 *
 * Inputs (none are part of this repository):
 *   QH_DIR       Quest Helper's questinfo folder (QuestVarbits.java, QuestVarPlayer.java),
 *                https://github.com/Zoinkwiz/quest-helper/tree/master/src/main/java/com/questhelper/questinfo
 *   GAMEVAL_DIR  RuneLite gameval names as TypeScript (VarbitID.ts, VarPlayerID.ts), one
 *                `export const NAME = id;` per line, generated from RuneLite's gameval classes.
 *   TSPS_SERVER  A server checkout whose CacheDefinitions can load varbit types, used for each
 *                varbit's base varp and bit range.
 *
 * Run from TSPS_SERVER:  npx tsx <this file> <output path>
 */
import * as fs from "node:fs";
import * as path from "node:path";

const QH_DIR = process.env.QH_DIR!;
const GAMEVAL_DIR = process.env.GAMEVAL_DIR!;
const TSPS_SERVER = process.env.TSPS_SERVER ?? process.cwd();
const output = process.argv[2];
if (!QH_DIR || !GAMEVAL_DIR || !output) {
    throw new Error("Set QH_DIR and GAMEVAL_DIR and pass the output path.");
}

function readGameVals(file: string): Map<string, number> {
    const names = new Map<string, number>();
    for (const match of fs.readFileSync(file, "utf8").matchAll(/^export const ([A-Z0-9_]+) = (\d+);/gm)) {
        names.set(match[1], Number(match[2]));
    }
    return names;
}

const varbitIds = readGameVals(path.join(GAMEVAL_DIR, "VarbitID.ts"));
const varpIds = readGameVals(path.join(GAMEVAL_DIR, "VarPlayerID.ts"));

type Category = "quests" | "boss_progress" | "pets" | "pets_collection";
const varps = new Map<Category, Map<string, number>>();
const varbits = new Map<Category, Map<string, number>>();
function add(target: Map<Category, Map<string, number>>, category: Category, name: string, id: number) {
    if (!target.has(category)) target.set(category, new Map());
    target.get(category)!.set(name, id);
}

// Quest and achievement diary progress, as Quest Helper tracks it.
const NOT_PROGRESS = new Set(["QUEST_TAB", "CUTSCENE", "DIALOG_CHOICE"]);
const unresolvedQuestVarbits: string[] = [];
const questVarbits = fs.readFileSync(path.join(QH_DIR, "QuestVarbits.java"), "utf8");
for (const match of questVarbits.matchAll(/^\s*([A-Z0-9_]+)\(VarbitID\.([A-Z0-9_]+)\)/gm)) {
    if (NOT_PROGRESS.has(match[1])) continue;
    const id = varbitIds.get(match[2]);
    if (id === undefined) {
        // Newer than the RuneLite list: resolved through the cache's own gameval names below.
        unresolvedQuestVarbits.push(match[2]);
        continue;
    }
    add(varbits, "quests", match[2], id);
}
const questVarps = fs.readFileSync(path.join(QH_DIR, "QuestVarPlayer.java"), "utf8");
for (const match of questVarps.matchAll(/^\s*([A-Z0-9_]+)\((?:VarPlayerID\.([A-Z0-9_]+)|(\d+))\)/gm)) {
    const id = match[2] ? varpIds.get(match[2]) : Number(match[3]);
    if (id === undefined) {
        console.warn(`Skipping ${match[2]}: not in this gameval list (newer than the cache?)`);
        continue;
    }
    add(varps, "quests", match[1], id);
}
for (const name of ["QP", "QP_TOTAL", "QP_TOTAL2", "QP_TOTAL3"]) {
    const id = varpIds.get(name);
    if (id !== undefined) add(varps, "quests", name, id);
}

// Names that are settings or toggles about a feature, not the account's own progress.
const SETTING = /TOGGLE|FILTER|TRANSMIT|SETTING|OPTION|NOTIF|POPUP|HPBAR|THRESHOLD|DEPRECATED|LAST_TAB|LAST_CATEGORY|^LEAGUE_|BOOKCASE/;
const PATTERNS: [Category, RegExp][] = [
    // Kill counts and personal bests.
    ["boss_progress", /(^|_)(KC|KILLCOUNT|KILL_COUNT|KILLS)(_|$)/],
    ["boss_progress", /(^|_)PB(_|$)|PERSONAL_BEST|BEST_TIME/],
    // Combat achievements: task bitfields, totals, tier, points and their timers.
    ["boss_progress", /^CA_(TASK_|TOTAL_TASKS_COMPLETED|GENERAL|BOSS_TASKS|POINTS|TIER|PMOON_TIME)/],
    // Raid, boss and minigame totals, clue counts and kill times: all on the hiscores or close to them.
    ["boss_progress", /^TOTAL_|^COMPLETED_CLUES|_KILLTIME/],
    // Slayer task, tasks completed, points, unlocks and blocks.
    ["boss_progress", /^SLAYER_(COUNT|TARGET|TASKS_COMPLETED|MORTIMER_TASKS|REWARDS_|STORED|MISC_PERM|POINTS)/],
    // Pets owned or insured.
    ["pets", /^(POH_MENAGERIE_|PET_INSURANCE|PET_MENAGERIE_)/],
    // The collection log, including its last items obtained and their dates.
    ["pets_collection", /^COLLECTION_(ITEM_|COUNT|TOTAL|OVERVIEW_)|^COLLECTION_.*_COMPLETED$/],
];
for (const [category, pattern] of PATTERNS) {
    for (const [name, id] of varbitIds) {
        if (pattern.test(name) && !SETTING.test(name)) add(varbits, category, name, id);
    }
    for (const [name, id] of varpIds) {
        if (pattern.test(name) && !SETTING.test(name)) add(varps, category, name, id);
    }
}

(async () => {
    const { CachePipeline } = require(path.join(TSPS_SERVER, "src/main/typescript/elvarg/game/cache/CachePipeline"));
    const { CacheDefinitions } = require(path.join(TSPS_SERVER, "src/main/typescript/elvarg/game/cache/CacheDefinitions"));
    await CachePipeline.initialize(TSPS_SERVER);
    for (const name of unresolvedQuestVarbits) {
        const id = CacheDefinitions.getVarbitId(name.toLowerCase());
        if (id === null) {
            console.warn(`Skipping ${name}: not in this cache either.`);
            continue;
        }
        add(varbits, "quests", name, id);
    }

    // category -> varp -> mask, names for the comment
    const masks = new Map<string, { mask: bigint; names: string[] }>();
    const put = (category: Category, varp: number, mask: bigint, name: string) => {
        const key = `${category} ${varp}`;
        const entry = masks.get(key) ?? { mask: 0n, names: [] };
        entry.mask |= mask;
        entry.names.push(name);
        masks.set(key, entry);
    };
    for (const [category, entries] of varps) {
        for (const [name, id] of entries) put(category, id, 0xffffffffn, name);
    }
    let missing = 0;
    for (const [category, entries] of varbits) {
        for (const [name, id] of entries) {
            const type = CacheDefinitions.getVarbit(id);
            // A varbit newer than the cache loads as an empty definition rather than null.
            if (!type || type.baseVar === undefined) {
                missing++;
                continue;
            }
            const bits = BigInt(type.endBit - type.startBit + 1);
            put(category, type.baseVar, ((1n << bits) - 1n) << BigInt(type.startBit), name);
        }
    }

    const lines = [
        "# Generated by scripts/privacy/gen-progress-vars.ts. Do not edit.",
        "# <category> <varp> <mask of bits to zero, hex> # <gameval names>",
    ];
    const sorted = [...masks.entries()].sort(([a], [b]) => {
        const [ca, va] = a.split(" ");
        const [cb, vb] = b.split(" ");
        return ca === cb ? Number(va) - Number(vb) : ca.localeCompare(cb);
    });
    for (const [key, { mask, names }] of sorted) {
        lines.push(`${key} ${mask.toString(16)} # ${names.sort().join(" ")}`);
    }
    fs.mkdirSync(path.dirname(output), { recursive: true });
    fs.writeFileSync(output, lines.join("\n") + "\n");
    console.log(`${sorted.length} varp entries written; ${missing} varbits missing from the cache.`);
    process.exit(0);
})();
