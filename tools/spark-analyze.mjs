#!/usr/bin/env node

import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import process from 'node:process';

const SPARK_CONTENT_BASE = 'https://spark-usercontent.lucko.me';

function usage() {
    console.log(`Usage:
  node tools/spark-analyze.mjs <baseline-code-or-url> [candidate-code-or-url] [options]

Examples:
  node tools/spark-analyze.mjs q8Uo3MqMnh 5aRSHwahBW
  node tools/spark-analyze.mjs https://spark.lucko.me/q8Uo3MqMnh https://spark.lucko.me/5aRSHwahBW
  node tools/spark-analyze.mjs C:\\\\profiles\\\\disabled.sparkprofile C:\\\\profiles\\\\enabled.sparkprofile

Options:
  --out <file>       Write the full decoded comparison as JSON.
  --top <n>          Number of self-time deltas to print (default: 12).
  --cache <dir>      Profile download cache (default: <temp>/clusterlod-spark).
  --refresh          Re-download profiles even if cached.
  -h, --help         Show this help.`);
}

function parseArgs(argv) {
    const inputs = [];
    let out = null;
    let top = 12;
    let refresh = false;
    let cacheDir = path.join(os.tmpdir(), 'clusterlod-spark');

    for (let i = 0; i < argv.length; i++) {
        const arg = argv[i];
        if (arg === '--out') {
            out = argv[++i];
        } else if (arg === '--top') {
            top = Number(argv[++i]);
        } else if (arg === '--cache') {
            cacheDir = argv[++i];
        } else if (arg === '--refresh') {
            refresh = true;
        } else if (arg === '-h' || arg === '--help') {
            usage();
            process.exit(0);
        } else if (arg.startsWith('--')) {
            throw new Error(`Unknown option: ${arg}`);
        } else {
            inputs.push(arg);
        }
    }

    if (inputs.length < 1 || inputs.length > 2) {
        usage();
        throw new Error('Expected one or two spark codes, URLs, or .sparkprofile paths.');
    }
    if (!Number.isFinite(top) || top < 0) {
        throw new Error('--top must be a non-negative number.');
    }
    if (!cacheDir) {
        throw new Error('--cache requires a directory.');
    }
    return { inputs, out, top, refresh, cacheDir };
}

function resolveInput(input) {
    if (fs.existsSync(input) && fs.statSync(input).isFile()) {
        const absolute = path.resolve(input);
        return {
            code: path.basename(absolute).replace(/\.sparkprofile$/i, ''),
            filePath: absolute,
            local: true,
        };
    }

    let code = input.trim();
    try {
        const url = new URL(code);
        const segments = url.pathname.split('/').filter(Boolean);
        if (segments.length > 0) {
            code = segments[segments.length - 1];
        }
    } catch {
        // Not a URL; treat as a spark code.
    }
    code = code.replace(/\.sparkprofile$/i, '');
    if (!/^[A-Za-z0-9_-]+$/.test(code)) {
        throw new Error(`Invalid spark code or file: ${input}`);
    }
    return { code, filePath: null, local: false };
}

async function loadProfile(input, options) {
    const resolved = resolveInput(input);
    let filePath = resolved.filePath;

    if (!filePath) {
        fs.mkdirSync(options.cacheDir, { recursive: true });
        filePath = path.join(options.cacheDir, `${resolved.code}.sparkprofile`);
        const needsDownload = options.refresh
            || !fs.existsSync(filePath)
            || fs.statSync(filePath).size === 0;
        if (needsDownload) {
            const url = `${SPARK_CONTENT_BASE}/${encodeURIComponent(resolved.code)}`;
            const response = await fetch(url);
            if (!response.ok) {
                throw new Error(`Download failed (${response.status} ${response.statusText}): ${url}`);
            }
            const bytes = Buffer.from(await response.arrayBuffer());
            fs.writeFileSync(filePath, bytes);
        }
    }

    const bytes = fs.readFileSync(filePath);
    const decoded = decodeSamplerData(bytes);
    const analysis = analyzeRenderThread(decoded);
    return {
        code: resolved.code,
        filePath,
        metadata: decoded.metadata,
        analysis,
    };
}

class Reader {
    constructor(buffer) {
        this.buffer = buffer;
        this.position = 0;
        this.end = buffer.length;
    }

    eof() {
        return this.position >= this.end;
    }

    readVarintBig() {
        let result = 0n;
        let shift = 0n;
        while (true) {
            if (this.position >= this.end) {
                throw new Error('Unexpected end of protobuf varint.');
            }
            const byte = this.buffer[this.position++];
            result |= BigInt(byte & 0x7f) << shift;
            if ((byte & 0x80) === 0) {
                return result;
            }
            shift += 7n;
            if (shift > 70n) {
                throw new Error('Protobuf varint is too long.');
            }
        }
    }

    readVarint() {
        return Number(this.readVarintBig());
    }

    readInt32() {
        return Number(BigInt.asIntN(32, this.readVarintBig()));
    }

    readTag() {
        const tag = this.readVarint();
        return { field: Math.floor(tag / 8), wire: tag & 7 };
    }

    readDouble() {
        this.require(8);
        const value = this.buffer.readDoubleLE(this.position);
        this.position += 8;
        return value;
    }

    readBytes() {
        const length = this.readVarint();
        this.require(length);
        const start = this.position;
        this.position += length;
        return this.buffer.subarray(start, start + length);
    }

    readString() {
        return this.readBytes().toString('utf8');
    }

    subReader() {
        return new Reader(this.readBytes());
    }

    skip(wireType) {
        switch (wireType) {
            case 0:
                this.readVarintBig();
                break;
            case 1:
                this.require(8);
                this.position += 8;
                break;
            case 2: {
                const length = this.readVarint();
                this.require(length);
                this.position += length;
                break;
            }
            case 5:
                this.require(4);
                this.position += 4;
                break;
            default:
                throw new Error(`Unsupported protobuf wire type: ${wireType}`);
        }
    }

    require(count) {
        if (this.position + count > this.end) {
            throw new Error('Unexpected end of protobuf message.');
        }
    }
}

function readPackedDoubles(reader) {
    const length = reader.readVarint();
    reader.require(length);
    const end = reader.position + length;
    if (length % 8 !== 0) {
        throw new Error('Packed double field has an invalid length.');
    }
    const values = [];
    while (reader.position < end) {
        values.push(reader.readDouble());
    }
    return values;
}

function readPackedInt32s(reader) {
    const length = reader.readVarint();
    reader.require(length);
    const end = reader.position + length;
    const values = [];
    while (reader.position < end) {
        values.push(reader.readInt32());
    }
    return values;
}

function decodeSamplerData(buffer) {
    const reader = new Reader(buffer);
    const result = {
        metadata: null,
        threads: [],
        timeWindows: [],
    };
    while (!reader.eof()) {
        const { field, wire } = reader.readTag();
        if (field === 1 && wire === 2) {
            result.metadata = decodeSamplerMetadata(reader.subReader());
        } else if (field === 2 && wire === 2) {
            result.threads.push(decodeThreadNode(reader.subReader()));
        } else if (field === 6 && wire === 2) {
            result.timeWindows.push(...readPackedInt32s(reader));
        } else if (field === 6 && wire === 0) {
            result.timeWindows.push(reader.readInt32());
        } else {
            reader.skip(wire);
        }
    }
    return result;
}

function decodeSamplerMetadata(reader) {
    const metadata = {
        startTime: 0,
        endTime: 0,
        interval: 0,
        numberOfTicks: 0,
        platform: null,
        platformStatistics: null,
    };
    while (!reader.eof()) {
        const { field, wire } = reader.readTag();
        switch (field) {
            case 2:
                metadata.startTime = reader.readVarint();
                break;
            case 3:
                metadata.interval = reader.readVarint();
                break;
            case 7:
                metadata.platform = decodePlatform(reader.subReader());
                break;
            case 8:
                metadata.platformStatistics = decodePlatformStatistics(reader.subReader());
                break;
            case 11:
                metadata.endTime = reader.readVarint();
                break;
            case 12:
                metadata.numberOfTicks = reader.readVarint();
                break;
            default:
                reader.skip(wire);
        }
    }
    return metadata;
}

function decodePlatform(reader) {
    const platform = { name: '', version: '', minecraftVersion: '' };
    while (!reader.eof()) {
        const { field, wire } = reader.readTag();
        switch (field) {
            case 2:
                platform.name = reader.readString();
                break;
            case 3:
                platform.version = reader.readString();
                break;
            case 4:
                platform.minecraftVersion = reader.readString();
                break;
            default:
                reader.skip(wire);
        }
    }
    return platform;
}

function decodePlatformStatistics(reader) {
    const stats = {
        heapUsed: null,
        tps1m: null,
        mspt1mMean: null,
        mspt1mP95: null,
        totalEntities: null,
        entityCounts: {},
    };
    while (!reader.eof()) {
        const { field, wire } = reader.readTag();
        switch (field) {
            case 1:
                stats.heapUsed = decodeMemory(reader.subReader());
                break;
            case 4:
                stats.tps1m = decodeTps(reader.subReader());
                break;
            case 5: {
                const mspt = decodeMspt(reader.subReader());
                stats.mspt1mMean = mspt.mean;
                stats.mspt1mP95 = mspt.p95;
                break;
            }
            case 8: {
                const world = decodeWorldStatistics(reader.subReader());
                stats.totalEntities = world.totalEntities;
                stats.entityCounts = world.entityCounts;
                break;
            }
            default:
                reader.skip(wire);
        }
    }
    return stats;
}

function decodeMemory(reader) {
    let used = null;
    while (!reader.eof()) {
        const { field, wire } = reader.readTag();
        if (field === 1 && wire === 2) {
            used = decodeMemoryUsage(reader.subReader());
        } else {
            reader.skip(wire);
        }
    }
    return used;
}

function decodeMemoryUsage(reader) {
    let used = null;
    while (!reader.eof()) {
        const { field, wire } = reader.readTag();
        if (field === 1) {
            used = reader.readVarint();
        } else {
            reader.skip(wire);
        }
    }
    return used;
}

function decodeTps(reader) {
    let last1m = null;
    while (!reader.eof()) {
        const { field, wire } = reader.readTag();
        if (field === 1 && wire === 1) {
            last1m = reader.readDouble();
        } else {
            reader.skip(wire);
        }
    }
    return last1m;
}

function decodeMspt(reader) {
    const result = { mean: null, p95: null };
    while (!reader.eof()) {
        const { field, wire } = reader.readTag();
        if (field === 1 && wire === 2) {
            const rolling = decodeRollingAverage(reader.subReader());
            result.mean = rolling.mean;
            result.p95 = rolling.p95;
        } else {
            reader.skip(wire);
        }
    }
    return result;
}

function decodeRollingAverage(reader) {
    const result = { mean: null, max: null, min: null, median: null, p95: null };
    while (!reader.eof()) {
        const { field, wire } = reader.readTag();
        if (wire !== 1) {
            reader.skip(wire);
            continue;
        }
        switch (field) {
            case 1:
                result.mean = reader.readDouble();
                break;
            case 2:
                result.max = reader.readDouble();
                break;
            case 3:
                result.min = reader.readDouble();
                break;
            case 4:
                result.median = reader.readDouble();
                break;
            case 5:
                result.p95 = reader.readDouble();
                break;
            default:
                reader.skip(wire);
        }
    }
    return result;
}

function decodeWorldStatistics(reader) {
    const world = { totalEntities: null, entityCounts: {} };
    while (!reader.eof()) {
        const { field, wire } = reader.readTag();
        if (field === 1) {
            world.totalEntities = reader.readInt32();
        } else if (field === 2 && wire === 2) {
            const entry = reader.subReader();
            let key = '';
            let value = 0;
            while (!entry.eof()) {
                const tag = entry.readTag();
                if (tag.field === 1) {
                    key = entry.readString();
                } else if (tag.field === 2) {
                    value = entry.readInt32();
                } else {
                    entry.skip(tag.wire);
                }
            }
            if (key) {
                world.entityCounts[key] = value;
            }
        } else {
            reader.skip(wire);
        }
    }
    return world;
}

function decodeThreadNode(reader) {
    const node = {
        name: '',
        time: 0,
        times: [],
        children: [],
        childrenRefs: [],
    };
    while (!reader.eof()) {
        const { field, wire } = reader.readTag();
        switch (field) {
            case 1:
                node.name = reader.readString();
                break;
            case 2:
                if (wire === 1) {
                    node.time = reader.readDouble();
                } else {
                    reader.skip(wire);
                }
                break;
            case 3:
                if (wire === 2) {
                    node.children.push(decodeStackTraceNode(reader.subReader()));
                } else {
                    reader.skip(wire);
                }
                break;
            case 4:
                if (wire === 2) {
                    node.times.push(...readPackedDoubles(reader));
                } else if (wire === 1) {
                    node.times.push(reader.readDouble());
                } else {
                    reader.skip(wire);
                }
                break;
            case 5:
                if (wire === 2) {
                    node.childrenRefs.push(...readPackedInt32s(reader));
                } else if (wire === 0) {
                    node.childrenRefs.push(reader.readInt32());
                } else {
                    reader.skip(wire);
                }
                break;
            default:
                reader.skip(wire);
        }
    }
    return node;
}

function decodeStackTraceNode(reader) {
    const node = {
        time: 0,
        className: '',
        methodName: '',
        times: [],
        childrenRefs: [],
    };
    while (!reader.eof()) {
        const { field, wire } = reader.readTag();
        switch (field) {
            case 1:
                if (wire === 1) {
                    node.time = reader.readDouble();
                } else {
                    reader.skip(wire);
                }
                break;
            case 3:
                node.className = reader.readString();
                break;
            case 4:
                node.methodName = reader.readString();
                break;
            case 8:
                if (wire === 2) {
                    node.times.push(...readPackedDoubles(reader));
                } else if (wire === 1) {
                    node.times.push(reader.readDouble());
                } else {
                    reader.skip(wire);
                }
                break;
            case 9:
                if (wire === 2) {
                    node.childrenRefs.push(...readPackedInt32s(reader));
                } else if (wire === 0) {
                    node.childrenRefs.push(reader.readInt32());
                } else {
                    reader.skip(wire);
                }
                break;
            default:
                reader.skip(wire);
        }
    }
    return node;
}

function sumTimes(node) {
    if (node.times && node.times.length > 0) {
        return node.times.reduce((sum, value) => sum + value, 0);
    }
    return node.time || 0;
}

function analyzeRenderThread(profile) {
    const thread = profile.threads.find((candidate) => candidate.name === 'Render thread');
    if (!thread) {
        throw new Error('Render thread was not found in the profile.');
    }

    const nodes = thread.children || [];
    const inclusive = new Map();
    const self = new Map();
    const parent = new Array(nodes.length).fill(-1);
    for (let index = 0; index < nodes.length; index++) {
        for (const reference of nodes[index].childrenRefs || []) {
            if (reference >= 0 && reference < nodes.length) {
                parent[reference] = index;
            }
        }
    }

    for (let index = 0; index < nodes.length; index++) {
        const node = nodes[index];
        const key = `${node.className}.${node.methodName}`;
        const total = sumTimes(node);

        let ancestorIndex = parent[index];
        let nestedSameMethod = false;
        while (ancestorIndex >= 0) {
            const ancestor = nodes[ancestorIndex];
            if (ancestor.className === node.className && ancestor.methodName === node.methodName) {
                nestedSameMethod = true;
                break;
            }
            ancestorIndex = parent[ancestorIndex];
        }
        if (!nestedSameMethod) {
            inclusive.set(key, (inclusive.get(key) || 0) + total);
        }

        let childTotal = 0;
        for (const reference of node.childrenRefs || []) {
            const child = nodes[reference];
            if (child) {
                childTotal += sumTimes(child);
            }
        }
        self.set(key, (self.get(key) || 0) + Math.max(0, total - childTotal));
    }

    return {
        totalMs: sumTimes(thread),
        nodeCount: nodes.length,
        inclusive,
        self,
    };
}

function findKeys(analysis, pattern) {
    const keys = new Set([...analysis.inclusive.keys(), ...analysis.self.keys()]);
    return [...keys].filter((key) => pattern.test(key)).sort();
}

function sumMatching(map, pattern) {
    let total = 0;
    for (const [key, value] of map) {
        if (pattern.test(key)) {
            total += value;
        }
    }
    return total;
}

const KEY_METRICS = [
    { label: 'Render thread total', threadTotal: true },
    { label: 'GameRenderer.render', pattern: /^net\.minecraft\.client\.renderer\.GameRenderer\.render$/ },
    { label: 'LevelRenderer.renderLevel', pattern: /^net\.minecraft\.client\.renderer\.LevelRenderer\.renderLevel$/ },
    {
        label: 'SodiumWorldRenderer.renderBlockEntities',
        pattern: /^net\.caffeinemc\.mods\.sodium\.client\.render\.SodiumWorldRenderer\.renderBlockEntities$/,
    },
    {
        label: 'SodiumWorldRenderer.renderBlockEntity',
        pattern: /^net\.caffeinemc\.mods\.sodium\.client\.render\.SodiumWorldRenderer\.renderBlockEntity$/,
    },
    {
        label: 'SodiumWorldRenderer.renderGlobalBlockEntities',
        pattern: /^net\.caffeinemc\.mods\.sodium\.client\.render\.SodiumWorldRenderer\.renderGlobalBlockEntities$/,
    },
    {
        label: 'BlockEntityRenderDispatcher.render',
        pattern: /^net\.minecraft\.client\.renderer\.blockentity\.BlockEntityRenderDispatcher\.render$/,
    },
    {
        label: 'BlockEntityRenderDispatcher.setupAndRender',
        pattern: /^net\.minecraft\.client\.renderer\.blockentity\.BlockEntityRenderDispatcher\.setupAndRender$/,
    },
    {
        label: 'ClusterLOD wrapper self',
        pattern: /BlockEntityRenderDispatcher\.wrapMethod.*clusterlod.*wrapSetupAndRender$/,
        selfOnly: true,
    },
    {
        label: 'RenderPulse onSetupAndRenderHead',
        pattern: /BlockEntityRenderDispatcher\.handler.*renderpulse.*onSetupAndRenderHead$/,
    },
    { label: 'EntityRenderDispatcher.render', pattern: /^net\.minecraft\.client\.renderer\.entity\.EntityRenderDispatcher\.render$/ },
    { label: 'LogisticsNodeRenderer.render', pattern: /^me\.almana\.logisticsnetworks\.client\.LogisticsNodeRenderer\.render$/ },
    {
        label: 'CentrifugeBlockEntityRenderer.render',
        pattern: /^cy\.jdkdigital\.productivebees\.client\.render\.block\.CentrifugeBlockEntityRenderer\.render$/,
    },
    { label: 'ItemRenderer.renderStatic', pattern: /^net\.minecraft\.client\.renderer\.entity\.ItemRenderer\.renderStatic$/ },
    {
        label: 'GeoBlockRenderer.renderRecursively',
        pattern: /^software\.bernie\.geckolib\.renderer\.GeoBlockRenderer\.renderRecursively$/,
    },
    {
        label: 'GeoRenderer.createVerticesOfQuad',
        pattern: /^software\.bernie\.geckolib\.renderer\.GeoRenderer\.createVerticesOfQuad$/,
    },
    { label: 'NodeGeometry.emit', pattern: /^me\.almana\.logisticsnetworks\.client\.NodeGeometry\.emit$/ },
];

function metricValue(profile, metric) {
    if (metric.threadTotal) {
        return profile.analysis.totalMs;
    }
    const map = metric.selfOnly ? profile.analysis.self : profile.analysis.inclusive;
    return sumMatching(map, metric.pattern);
}

function formatNumber(value, digits = 0) {
    return value == null ? 'n/a' : value.toFixed(digits);
}

function formatDelta(baseline, candidate, suffix = '') {
    if (baseline == null || candidate == null) {
        return 'n/a';
    }
    const delta = candidate - baseline;
    const sign = delta > 0 ? '+' : '';
    return `${sign}${delta.toFixed(0)}${suffix}`;
}

function formatPercentDelta(baseline, candidate) {
    if (baseline == null || candidate == null || baseline === 0) {
        return 'n/a';
    }
    const delta = ((candidate - baseline) / baseline) * 100;
    const sign = delta > 0 ? '+' : '';
    return `${sign}${delta.toFixed(2)}%`;
}

function printProfileSummary(label, profile) {
    const metadata = profile.metadata || {};
    const stats = metadata.platformStatistics || {};
    const duration = metadata.endTime && metadata.startTime ? metadata.endTime - metadata.startTime : null;
    const logisticsNodes = stats.entityCounts?.['logisticsnetworks:logistics_node'];
    console.log(
        `${label}: ${profile.code} | duration=${formatNumber(duration)}ms | ticks=${metadata.numberOfTicks}`
        + ` | render=${formatNumber(profile.analysis.totalMs)}ms`
        + ` | entities=${stats.totalEntities ?? 'n/a'}`
        + ` | logistics_nodes=${logisticsNodes ?? 'n/a'}`
        + ` | mspt_mean=${formatNumber(stats.mspt1mMean, 2)}`
        + ` | mspt_p95=${formatNumber(stats.mspt1mP95, 2)}`
    );
}

function printComparison(baseline, candidate, top) {
    console.log('');
    console.log('=== Spark comparison (ms) ===');
    printProfileSummary('baseline ', baseline);
    printProfileSummary('candidate', candidate);

    const warnings = [];
    const baseStats = baseline.metadata?.platformStatistics || {};
    const candStats = candidate.metadata?.platformStatistics || {};
    if (baseStats.totalEntities != null && candStats.totalEntities != null
        && baseStats.totalEntities !== candStats.totalEntities) {
        warnings.push(`entity count differs: ${baseStats.totalEntities} vs ${candStats.totalEntities}`);
    }
    const baseLogistics = baseStats.entityCounts?.['logisticsnetworks:logistics_node'];
    const candLogistics = candStats.entityCounts?.['logisticsnetworks:logistics_node'];
    if (baseLogistics != null && candLogistics != null && baseLogistics !== candLogistics) {
        warnings.push(`logistics node count differs: ${baseLogistics} vs ${candLogistics}`);
    }
    const baseDuration = baseline.metadata?.endTime - baseline.metadata?.startTime;
    const candDuration = candidate.metadata?.endTime - candidate.metadata?.startTime;
    if (baseDuration > 0 && Math.abs(candDuration - baseDuration) / baseDuration > 0.05) {
        warnings.push(`capture duration differs: ${baseDuration}ms vs ${candDuration}ms`);
    }
    if (warnings.length > 0) {
        console.log('');
        console.log(`WARN: ${warnings.join('; ')}. Treat small deltas as noisy.`);
    }

    console.log('');
    console.log(`${'Metric'.padEnd(44)} ${'Base'.padStart(9)} ${'Cand'.padStart(9)} ${'Delta'.padStart(9)} ${'Delta %'.padStart(9)}`);
    for (const metric of KEY_METRICS) {
        const baseValue = metricValue(baseline, metric);
        const candValue = metricValue(candidate, metric);
        console.log(
            `${metric.label.padEnd(44)}`
            + ` ${formatNumber(baseValue).padStart(9)}`
            + ` ${formatNumber(candValue).padStart(9)}`
            + ` ${formatDelta(baseValue, candValue).padStart(9)}`
            + ` ${formatPercentDelta(baseValue, candValue).padStart(9)}`
        );
    }

    const clusterKeys = [...new Set([
        ...baseline.analysis.inclusive.keys(),
        ...baseline.analysis.self.keys(),
        ...candidate.analysis.inclusive.keys(),
        ...candidate.analysis.self.keys(),
    ])].filter((key) => key.startsWith('com.duox.clusterlod.')).sort();
    if (clusterKeys.length > 0) {
        console.log('');
        console.log('=== ClusterLOD methods (inclusive/self ms) ===');
        for (const key of clusterKeys) {
            const baseInclusive = baseline.analysis.inclusive.get(key) || 0;
            const baseSelf = baseline.analysis.self.get(key) || 0;
            const candInclusive = candidate.analysis.inclusive.get(key) || 0;
            const candSelf = candidate.analysis.self.get(key) || 0;
            console.log(
                `${key} | base ${formatNumber(baseInclusive)}/${formatNumber(baseSelf)}`
                + ` | cand ${formatNumber(candInclusive)}/${formatNumber(candSelf)}`
            );
        }
    }

    const allKeys = new Set([...baseline.analysis.self.keys(), ...candidate.analysis.self.keys()]);
    const deltas = [];
    for (const key of allKeys) {
        const baseValue = baseline.analysis.self.get(key) || 0;
        const candValue = candidate.analysis.self.get(key) || 0;
        const delta = candValue - baseValue;
        if (Math.abs(delta) >= 1.0) {
            deltas.push({ key, baseValue, candValue, delta });
        }
    }
    deltas.sort((a, b) => Math.abs(b.delta) - Math.abs(a.delta));

    console.log('');
    console.log(`=== Top self-time deltas (candidate - baseline, top ${top}) ===`);
    for (const item of deltas.slice(0, top)) {
        const sign = item.delta > 0 ? '+' : '';
        console.log(
            `${sign}${item.delta.toFixed(0).padStart(6)} ms`
            + ` | base ${item.baseValue.toFixed(0).padStart(6)}`
            + ` -> cand ${item.candValue.toFixed(0).padStart(6)}`
            + ` | ${item.key}`
        );
    }
}

function mapToObject(map) {
    return Object.fromEntries([...map.entries()].sort((a, b) => b[1] - a[1]));
}

function toJsonReport(baseline, candidate) {
    const serializeProfile = (profile) => ({
        code: profile.code,
        filePath: profile.filePath,
        metadata: profile.metadata,
        renderThread: {
            totalMs: profile.analysis.totalMs,
            nodeCount: profile.analysis.nodeCount,
            inclusiveMs: mapToObject(profile.analysis.inclusive),
            selfMs: mapToObject(profile.analysis.self),
        },
    });
    return {
        generatedAt: new Date().toISOString(),
        baseline: serializeProfile(baseline),
        candidate: serializeProfile(candidate),
    };
}

async function main() {
    const options = parseArgs(process.argv.slice(2));
    const profiles = [];
    for (const input of options.inputs) {
        profiles.push(await loadProfile(input, options));
    }

    if (profiles.length === 1) {
        console.log('=== Spark profile summary ===');
        printProfileSummary('profile', profiles[0]);
        const topSelf = [...profiles[0].analysis.self.entries()].sort((a, b) => b[1] - a[1]);
        console.log('');
        console.log(`=== Top self-time (top ${options.top}) ===`);
        for (const [key, value] of topSelf.slice(0, options.top)) {
            console.log(`${value.toFixed(0).padStart(6)} ms | ${key}`);
        }
        if (options.out) {
            fs.writeFileSync(options.out, JSON.stringify({
                generatedAt: new Date().toISOString(),
                profile: {
                    code: profiles[0].code,
                    filePath: profiles[0].filePath,
                    metadata: profiles[0].metadata,
                    renderThread: {
                        totalMs: profiles[0].analysis.totalMs,
                        nodeCount: profiles[0].analysis.nodeCount,
                        inclusiveMs: mapToObject(profiles[0].analysis.inclusive),
                        selfMs: mapToObject(profiles[0].analysis.self),
                    },
                },
            }, null, 2));
        }
        return;
    }

    const [baseline, candidate] = profiles;
    printComparison(baseline, candidate, options.top);
    if (options.out) {
        fs.writeFileSync(options.out, JSON.stringify(toJsonReport(baseline, candidate), null, 2));
        console.log('');
        console.log(`Wrote ${options.out}`);
    }
}

main().catch((error) => {
    console.error(`spark-analyze: ${error.message}`);
    process.exitCode = 1;
});
