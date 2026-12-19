# WorldData Core Test Suite (MultiLoader: Fabric, NeoForge)

ATM_PACK V2 live: a repeatable, ops-count-driven synthetic workload for WorldData Core 2.0, timed against plain Minecraft on the same coordinates, the same seed and the same op order. Fabric and NeoForge, Minecraft 1.21.1, Java 21. Not a gameplay mod.

Full documentation: docs/index.html

## What a run does

Every op is a live, synchronous call on the owning thread: nothing is queued, nothing waits, no chunk is ever loaded by the test mod. The mix covers:

- point reads on a chunk result (`stateIdAt`, `blockAt`, `materialAt`, `waterAt`, `isPresent`, `isSubmerged`)
- level block reads (`blocks().stateIdAt`, `batchStateIds`, `neighborMaskAt`, `probeBlockAt`, `adjacentBlockEntities`)
- scans and matcher reads (`matchesAt`, `hasBlock`, `countBlocks`, `findBlocks`, `visitBlocks` with `BlockMatchers` presets, tag and block matchers), and `BlockMatcher.ofTag` / `ofBlock`
- block lookup by id, name and tag, `hasTagAt` and the registry lookups
- heights and columns (`heightmap().topY`, `column()`, `spatial().sampleGrid`), light (`light().read`), chunk and region snapshots, and the 3 x 3 neighborhood
- chunk entry (`availability`, `peek`)

Each op is paired with the closest Minecraft call. A Core run samples the Minecraft call beside it (one read in 32, one in 256 for heavy scans, with a per-action floor).

Edit bursts: in the second half of the run, bursts of 64 block writes go through `Level.setBlock` into a sky arena (never through WorldData Core). Around every burst the Core arm polls `versions().regionHash`, `chunkVersion` and `collectChangedInBox`, the Minecraft arm rescans the same box. Right after each burst the test mod checks that the Core's live read, `MOTION_BLOCKING` height, fresh snapshot and neighborhood all equal Minecraft at once. The arena is restored when the run ends.

## Pacing

- `opsPerSec` 0 (the default): as many ops per tick as `tickMs` (1 to 5 ms, default 3) of server time allows.
- `opsPerSec` above 0: that many ops per second, and the per-tick time budget does not apply, so a tick may spend more than 5 ms on ops. `run core 200000 4000` issues up to 4000 ops every second.

The test mod paces itself; WorldData Core 2.0 has no queue or budget of its own.

## Commands explained simply

In the game, `/worlddatatest help` shows this list and `/worlddatatest help <command>` explains one command. `/wdtest` is the short name. You need permission level 2 (an operator).

How to read a command: a word in `[brackets]` is optional, a word in `<angle brackets>` is required. You can stop typing after any option and the rest use their defaults. The options go in the order shown, so to set the third option you must also type the first two. Press Tab in the game to see the allowed words.

Which command do I want?

- How fast is WorldData Core? `ramp` (operations per second) or `efficiency mix` (operations per millisecond).
- A full test, Core against Minecraft: `run core`, then `run vanilla`, then `times`.
- Does the Core show the same blocks as Minecraft? `counts`, `verify`, `coverage`.
- The speed of one call: `bench compare stateIdAt`.
- The speed of every Core API: `apis`.
- Stop what is running: `stop`.

### `/worlddatatest run [source] [ops] [opsPerSec] [tickMs] [seed] [thrash]`

The big test. It does a fixed number of operations (reading blocks, heights, light, snapshots and so on) in the world you stand in and writes a report. Run it once with core and once with vanilla, then use times to compare them.

- `source`: who does the work: core = WorldData Core, vanilla = plain Minecraft, auto = core if it is installed, otherwise vanilla. Default auto.
- `ops`: how many operations in total, 1,000 to 1,000,000,000. Default 200,000. More means a longer run and steadier numbers.
- `opsPerSec`: speed limit in operations per second. 0 means no limit. Default 0.
- `tickMs`: used only when opsPerSec is 0: how many milliseconds of every server tick the test may use, 1 to 5. Default 3. Higher finishes sooner but the game lags more.
- `seed`: a number that decides which positions are read and in what order. Same seed means the same work. Default 12345. Use the same seed for the core run and the vanilla run.
- `thrash`: how many overlapping read lanes are used in the middle of the run, 16 to 64. Default 16. Higher means heavier read pressure.

Example: `/worlddatatest run core   then   /worlddatatest run vanilla   then   /worlddatatest times`

Note: It writes blocks in a sky arena and puts them back at the end. Use a throwaway world.

### `/worlddatatest ramp [source] [startOps] [tickMs]`

The top-speed test. It asks for more and more operations per second until the source cannot keep up, and reports the highest speed it held in ops per second. Alias: throttle.

- `source`: both = WorldData Core first, then Minecraft (default), core = only the Core, minecraft = only plain Minecraft.
- `startOps`: the first speed to try, in operations per second, 100 to 1,000,000. Default 2,000. The speed then grows 1.5 times every second.
- `tickMs`: the most milliseconds of each server tick spent on operations, 5 to 100. Default 40. Lower keeps the game smoother but lowers the top speed it can show.

Example: `/worlddatatest ramp   or   /worlddatatest ramp core 50000 20`

Note: Stand still in a loaded area while it runs. It only reads.

### `/worlddatatest efficiency [scope] [source] [windowMs] [windows]`

How many useful operations fit into one millisecond of server time. Useful means the call returned data.

- `scope`: what to measure: all = the mixed workload and then every group one by one, about 3.5 minutes (default), mix = only the mixed workload, about 16 seconds, or one group such as point, blocks, filter, matcher, lookup, heights, light, snapshot, neighborhood or chunk.
- `source`: both = Core and Minecraft on alternating ticks (default), core, or minecraft.
- `windowMs`: how long one measuring window is, 0.1 to 5 milliseconds. Default 1.
- `windows`: how many windows are measured, 5 to 2000. Default 40. More means steadier numbers.

Example: `/worlddatatest efficiency mix`

Note: Stand still in a loaded area while it runs. It only reads.

### `/worlddatatest bench [compare] <api> [count] [mode]`

A quick timing of one WorldData Core call repeated many times.

- `compare`: write the word compare first to time the same read in plain Minecraft as well.
- `api`: which call to time: stateIdAt, blockAt, materialAt, waterAt, isPresent, matchesAt, hasBlock or countBlocks.
- `count`: how many calls. Each api has its own default: 100,000 for the point reads, 10,000 for hasBlock, 1,000 for countBlocks.
- `mode`: fixed = the same position again and again (default), random = positions spread out, lookup = look the chunk up again on every call.

Example: `/worlddatatest bench compare stateIdAt`

Note: It needs WorldData Core to be installed.

### `/worlddatatest apis [what] [source] [ms]`

Times every WorldData Core API around the spot where you stand and writes a speed table, next to plain Minecraft where the test has an equivalent.

- `what`: `all` (default), one group (`air`, `light`, `matchers`, `blocks`, `chunk`, `versions`, `spatial`, `search`, `rays`, `maps`, `acoustics`, `environment`, `world`, `terrain`, `network`, `structures`, `blockentities`, `async`, `physics`, `navigation`, `machines`, `locate`, `region`) or one API name. Press Tab for the names.
- `source`: `both` (default), `core` or `minecraft`.
- `ms`: milliseconds of calls measured per API and source, 5 to 1000, default 50.

Examples: `/worlddatatest apis`, `/worlddatatest apis spatial core 200`, `/worlddatatest apis raycast`

The report (`checks/api-speed-*.txt`) gives ops per second, mean ns per call, p50 and p99 for both sides and how many times more calls per second the Core made. `p50` and `p99` of very fast calls are batch averages. A call that throws is listed as failed with its message and the test goes on.

The `physics`, `navigation`, `machines` and `locate` groups need a WorldData Core jar that has the Phase 5A and 5B APIs, so rebuild the Core and replace the jar in `libs/`.

- Fluid calls use the nearest surface water within one chunk of you. Without water they only measure an empty answer, and the report says so.
- `locateBiomeAsync` and `locateStructureAsync` run in the background: `ns` is only the server thread time to start them, and the report lists how long the answer took. Minecraft's biome search runs on the server thread. There is no Minecraft side for structures, because Minecraft's structure search loads chunks.
- `findWorkTargetsIdle` measures the check when nothing changed, `findWorkTargetsChanged` forces the scan. The Minecraft side scans every time.

Note: Stand still in a loaded area. It reads blocks and also asks the Core to invalidate its cache for your chunk. The cost of search calls depends on what is around you (for example `findFluidDrainOrder` away from water only measures the early return). The Minecraft column is a plain loop, not an optimised one, and some calls do not return exactly the same thing, so read the ratio as a guide.

### `/worlddatatest counts [chunk|section|area [radius]]`

Compares what WorldData Core says about the spot where you stand with what Minecraft says: block ids, block counts, heights, light and versions. It never loads chunks and never changes anything.

- `chunk`: your chunk (default).
- `section`: the 16 x 16 x 16 piece you stand in.
- `area [radius]`: the chunks around you, radius 1 to 3, default 1. area2 and area3 also work.

Example: `/worlddatatest counts   or   /worlddatatest counts area 2`

Note: It needs WorldData Core to be installed.

### `/worlddatatest counts watch <seconds> [scope] [every] [churn]`

The same comparison, repeated while you walk around or build. Use it to see whether the Core keeps up with a world that changes.

- `seconds`: how long to watch, 5 to 600.
- `scope`: chunk (default), section, area, area2 or area3. The watched chunks follow you.
- `every`: take a sample every this many ticks, 1 to 200. Default 1.
- `churn`: extra block writes per tick into a sky arena of the watched chunks, 0 to 512. Default 0. They are put back at the end.

Example: `/worlddatatest counts watch 60 chunk 1 64`

Note: With churn above 0 it writes blocks. Use a throwaway world.

### `/worlddatatest coverage [radius]`

Checks that WorldData Core serves exactly the chunks Minecraft has loaded around you. Any missing or extra chunk is a failure.

- `radius`: how many chunks around you to check, 1 to 32. Default 8.

Example: `/worlddatatest coverage`

Note: It needs WorldData Core to be installed. It only reads.

### `/worlddatatest verify [radius]`

Checks the Core against Minecraft: empty sections, water, heights, block scans, snapshots, neighborhood and light.

- `radius`: how many chunks around you to check, 1 to 3. Default 1.

Example: `/worlddatatest verify`

Note: It needs WorldData Core to be installed. Run it when the world is quiet. It only reads.

### `/worlddatatest monitorcheck`

Checks that the Core's own API monitor counts exactly the calls this test mod makes.

Example: `/worlddatatest monitorcheck`

Note: It needs WorldData Core to be installed.

### `/worlddatatest stop`

Ends the running test early. The report is written at the start of the next tick.

Example: `/worlddatatest stop`

### `/worlddatatest status`

Shows how far the running test is, with the current operations per second.

Example: `/worlddatatest status`

### `/worlddatatest times`

Compares the saved core run and the saved vanilla run: time to finish and operations per second side by side.

Example: `/worlddatatest times`

Note: Run both sources with run first.

### `/worlddatatest latency`

Shows how long each call takes (p50 is the typical call, p99 is the slow end), Core against Minecraft.

Example: `/worlddatatest latency`

Note: Run both sources with run first.

### `/worlddatatest apicoverage`

Shows which APIs each side used during the saved runs.

Example: `/worlddatatest apicoverage`

### `/worlddatatest spikes`

Shows the slowest server ticks of the current or last run: a side observation of what the run itself cost.

Example: `/worlddatatest spikes`

### `/worlddatatest edits`

Shows how the checks after the block-edit bursts of a run came out so far.

Example: `/worlddatatest edits`

### `/worlddatatest sources`

Explains what source auto means right now: whether WorldData Core is installed and ready.

Example: `/worlddatatest sources`

### `/worlddatatest help [command]`

Shows this help. With a command name it explains that command and each of its options.

- `command`: one of the commands above, for example ramp or counts watch.

Example: `/worlddatatest help ramp`

## Commands (technical reference)

`run`, `stop`, `status`, `times`, `latency`, `apicoverage`, `spikes`, `edits`, `sources`, the checks `coverage [radius]`, `verify [radius]`, `monitorcheck` and `counts`, the speed tests `efficiency` and `ramp` (alias `throttle`), the micro-bench `bench [compare] <api> [count] [mode]`, and `apis [what] [source] [ms]` for the speed of every Core API.

- `spikes`: the worst ticks of the run so far (or the last run), with when they happened, the phase, how many ops had completed, how long the tick took and how much of it was the test mod.
- `edits`: the edit-burst check so far.
- `coverage [radius]` (1 to 32, default 8): chunks Minecraft holds against chunks the Core serves live. Any gap or ghost is a failure, there is no catch-up delay in 2.0.
- `verify [radius]` (1 to 3, default 1): section emptiness, water, heights, block scans by name and tag, plus snapshot, neighborhood and light against Minecraft. Run it when the world is quiet.
- `monitorcheck`: checks the Core API monitor counts exactly what this mod calls.
- `counts [chunk|section|area [radius]]`: one sample at your feet. It compares Minecraft's own section data with the Core's chunk read position by position, then four whole-area block id histograms from four Core paths (chunk read, composition, `countBlocksByName` or `scanBox`, snapshot), section emptiness, the four height kinds, light and the Core chunk and section versions. It also lists the block below your feet, at your feet and at your head and the light at your position. `section` is the 16 x 16 x 16 section at your feet, `area` is the chunks within `radius` (1 to 3, default 1) of yours. Chunks are never loaded.
- `counts watch <seconds> [scope] [every] [churn]`: the same comparison repeated for 5 to 600 seconds while you move and the world changes. `scope` is `chunk` (default), `section`, `area`, `area2` or `area3`, and the watched chunks follow you. A sample is taken at the start of every `every`-th tick (1 to 200, default 1), after the writes of that tick. The report says how many samples saw changed sections, whether the Core's section versions moved with every real block change, whether the Core and Minecraft agreed on which chunks are loaded while you moved, and warns when nothing changed, because a quiet world proves little. `churn` (0 to 512, default 0) writes that many blocks per tick into the sky arena of the watched chunks and restores them at the end; it needs `chunk` or `area`. Use churn in a throwaway world.
- `efficiency [scope] [source] [windowMs] [windows]`: how many useful operations fit in a fixed window of server thread time. `scope` is `all` (default: the mixed workload, then every API one by one, about 3.5 minutes with both sources), `mix` (about 16 seconds), or one family: `point`, `blocks`, `filter`, `matcher`, `lookup`, `heights`, `light`, `snapshot`, `neighborhood` or `chunk`. `source` is `both` (default: Core and Minecraft in alternating ticks on the same positions in the same order), `core` or `minecraft`. `windowMs` is the window in milliseconds (0.1 to 5, default 1) and `windows` the measured windows per API (5 to 2000, default 40; the mixed workload gets four times as many, and two warm-up windows per API are not counted). Each window starts at the beginning of a tick and issues ops from a pre-planned list until the window is used up. An op is useful when it returned data; ops on chunks that are not loaded, unavailable data and failed calls are counted apart. The report gives useful ops per ms, p10 / p50 / p90 per window and ns per op for the mix, for every family and for every API, with the Core against Minecraft ratio. Stand still in a loaded area while it runs.
- `ramp [source] [startOps] [tickMs]` (alias `throttle`): how many operations per second a source can sustain. The requested rate starts at `startOps` (100 to 1,000,000, default 2,000) and grows 1.5 times every second. A step keeps up when the achieved rate is at least 90 % of the requested rate; a source is saturated after three steps in a row that do not keep up. `source` is `both` (default: Core first, then Minecraft on the same positions in the same order), `core` or `minecraft`; `tickMs` (5 to 100, default 40) is the most time of one tick spent issuing ops, and ops that do not fit are dropped and counted. The report gives max sustained ops/s with the useful ops per ms of issue time and ns per op at that step, the peak ops/s, a step table and the Core against Minecraft ratio. A rate that ended at the cap, at `stop` or at the 10 minute limit is a lower bound. Stand still in a loaded area while it runs.
- `counts`, `counts watch`, `efficiency` and `ramp` write their report to `<game dir>/worlddata-core-test-reports/checks/` as `counts-<time>.txt`, `counts-watch-<time>.txt`, `efficiency-<time>.txt` and `ramp-<time>.txt`. The chat shows the verdict and the failing lines only; the file location is in the server log.
- `bench`: `fixed` (default), `random`, or `lookup` (random with the Core chunk lookup inside every call). The api list is `stateIdAt`, `blockAt`, `materialAt`, `waterAt`, `isPresent`, `matchesAt`, `hasBlock`, `countBlocks`.

Run limits: `ops` 1,000 to 1,000,000,000 (default 200,000), `opsPerSec` 0 to 1,000,000,000, `tickMs` 1 to 5, `thrash` 16 (default) to 64. Thrash lanes are deterministic lanes on the owning thread that read overlapping coordinates; there are no worker threads, because WorldData Core 2.0 reads are owning-thread only.

## Reports

Every report starts with one line saying the numbers come from WorldData Core Test, a dedicated benchmark mod running a synthetic workload, and show how fast the calls run in this test, not how a modpack will perform. Files go to `<game dir>/worlddata-core-test-reports/<run id>/`: `report.md`, `report.json`, `report.csv`, `latency.csv`, `curve.csv` and `spikes.csv`. The report leads with speed: the time to finish, ops per second average and peak, ops per ms of server tick time and the p50 / p99 latency of every call with Core and Minecraft side by side. Server tick time mean / p95 / p99 / max is context only, followed by a slow ticks section, the checks verdict, outcomes, the paired Core vs Minecraft table, per-call latency, the edit-burst section and the thrash lanes.

Slow ticks (a side observation, not the result): a spike is a tick over 50 ms. The report lists the 10 worst ticks and the episodes (consecutive slow ticks) with the time since the run started, the phase, the completed ops, the tick time, the share that was the test mod's own work, and whether an edit burst ran in that tick.

A run fails its checks when any op throws (for example an owning-thread error), when a region token, chunk version or changed-chunk report misses an edit, when a read, height, snapshot or neighborhood disagrees with Minecraft right after a burst, or when overlapping lane reads disagree inside one tick. `UNLOADED` ops (the chunk was not loaded by Minecraft) are counted and shown but are not failures.

Report locations are written to the server log, not to chat.

## Credits and license

Author: Rohit_1597, the same author as WorldData Core. MIT, see `LICENSE`.