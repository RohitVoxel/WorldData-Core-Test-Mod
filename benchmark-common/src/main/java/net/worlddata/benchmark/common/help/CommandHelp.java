package net.worlddata.benchmark.common.help;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CommandHelp {

    public record Option(String name, String meaning) {}

    public record Entry(String name, String usage, String summary, List<Option> options, String example, String warning) {}

    private static final List<Entry> ENTRIES = List.of(
            new Entry("run", "run [source] [ops] [opsPerSec] [tickMs] [seed] [thrash]",
                    "The big test. It does a fixed number of operations (reading blocks, heights, light, snapshots and so on) in the world you stand in and writes a report. Run it once with core and once with vanilla, then use times to compare them.",
                    List.of(
                            new Option("source", "who does the work: core = WorldData Core, vanilla = plain Minecraft, auto = core if it is installed, otherwise vanilla. Default auto."),
                            new Option("ops", "how many operations in total, 1,000 to 1,000,000,000. Default 200,000. More means a longer run and steadier numbers."),
                            new Option("opsPerSec", "speed limit in operations per second. 0 means no limit. Default 0."),
                            new Option("tickMs", "used only when opsPerSec is 0: how many milliseconds of every server tick the test may use, 1 to 5. Default 3. Higher finishes sooner but the game lags more."),
                            new Option("seed", "a number that decides which positions are read and in what order. Same seed means the same work. Default 12345. Use the same seed for the core run and the vanilla run."),
                            new Option("thrash", "how many overlapping read lanes are used in the middle of the run, 16 to 64. Default 16. Higher means heavier read pressure.")),
                    "/worlddatatest run core   then   /worlddatatest run vanilla   then   /worlddatatest times",
                    "It writes blocks in a sky arena and puts them back at the end. Use a throwaway world."),
            new Entry("ramp", "ramp [source] [startOps] [tickMs]",
                    "The top-speed test. It asks for more and more operations per second until the source cannot keep up, and reports the highest speed it held in ops per second. Alias: throttle.",
                    List.of(
                            new Option("source", "both = WorldData Core first, then Minecraft (default), core = only the Core, minecraft = only plain Minecraft."),
                            new Option("startOps", "the first speed to try, in operations per second, 100 to 1,000,000. Default 2,000. The speed then grows 1.5 times every second."),
                            new Option("tickMs", "the most milliseconds of each server tick spent on operations, 5 to 100. Default 40. Lower keeps the game smoother but lowers the top speed it can show.")),
                    "/worlddatatest ramp   or   /worlddatatest ramp core 50000 20",
                    "Stand still in a loaded area while it runs. It only reads."),
            new Entry("efficiency", "efficiency [scope] [source] [windowMs] [windows]",
                    "How many useful operations fit into one millisecond of server time. Useful means the call returned data.",
                    List.of(
                            new Option("scope", "what to measure: all = the mixed workload and then every group one by one, about 3.5 minutes (default), mix = only the mixed workload, about 16 seconds, or one group such as point, blocks, filter, matcher, lookup, heights, light, snapshot, neighborhood or chunk."),
                            new Option("source", "both = Core and Minecraft on alternating ticks (default), core, or minecraft."),
                            new Option("windowMs", "how long one measuring window is, 0.1 to 5 milliseconds. Default 1."),
                            new Option("windows", "how many windows are measured, 5 to 2000. Default 40. More means steadier numbers.")),
                    "/worlddatatest efficiency mix",
                    "Stand still in a loaded area while it runs. It only reads."),
            new Entry("bench", "bench [compare] <api> [count] [mode]",
                    "A quick timing of one WorldData Core call repeated many times.",
                    List.of(
                            new Option("compare", "write the word compare first to time the same read in plain Minecraft as well."),
                            new Option("api", "which call to time: stateIdAt, blockAt, materialAt, waterAt, isPresent, matchesAt, hasBlock or countBlocks."),
                            new Option("count", "how many calls. Each api has its own default: 100,000 for the point reads, 10,000 for hasBlock, 1,000 for countBlocks."),
                            new Option("mode", "fixed = the same position again and again (default), random = positions spread out, lookup = look the chunk up again on every call.")),
                    "/worlddatatest bench compare stateIdAt",
                    "It needs WorldData Core to be installed."),
            new Entry("apis", "apis [what] [source] [ms]",
                    "Times every WorldData Core API around the spot where you stand and writes a speed table, next to plain Minecraft where the test has an equivalent.",
                    List.of(
                            new Option("what", "all (default), one group (air, light, matchers, blocks, chunk, versions, spatial, search, rays, maps, acoustics, environment, world, terrain, network, structures, blockentities, async, physics, navigation, machines, locate, region) or one API name."),
                            new Option("source", "both = Core and Minecraft (default), core, or minecraft."),
                            new Option("ms", "how many milliseconds of calls are measured per API and source, 5 to 1000. Default 50. More means steadier numbers and a longer test.")),
                    "/worlddatatest apis   or   /worlddatatest apis spatial core 200",
                    "Stand still in a loaded area while it runs. It reads blocks and also asks the Core to invalidate its cache for your chunk."),
            new Entry("counts", "counts [chunk|section|area [radius]]",
                    "Compares what WorldData Core says about the spot where you stand with what Minecraft says: block ids, block counts, heights, light and versions. It never loads chunks and never changes anything.",
                    List.of(
                            new Option("chunk", "your chunk (default)."),
                            new Option("section", "the 16 x 16 x 16 piece you stand in."),
                            new Option("area [radius]", "the chunks around you, radius 1 to 3, default 1. area2 and area3 also work.")),
                    "/worlddatatest counts   or   /worlddatatest counts area 2",
                    "It needs WorldData Core to be installed."),
            new Entry("counts watch", "counts watch <seconds> [scope] [every] [churn]",
                    "The same comparison, repeated while you walk around or build. Use it to see whether the Core keeps up with a world that changes.",
                    List.of(
                            new Option("seconds", "how long to watch, 5 to 600."),
                            new Option("scope", "chunk (default), section, area, area2 or area3. The watched chunks follow you."),
                            new Option("every", "take a sample every this many ticks, 1 to 200. Default 1."),
                            new Option("churn", "extra block writes per tick into a sky arena of the watched chunks, 0 to 512. Default 0. They are put back at the end.")),
                    "/worlddatatest counts watch 60 chunk 1 64",
                    "With churn above 0 it writes blocks. Use a throwaway world."),
            new Entry("coverage", "coverage [radius]",
                    "Checks that WorldData Core serves exactly the chunks Minecraft has loaded around you. Any missing or extra chunk is a failure.",
                    List.of(new Option("radius", "how many chunks around you to check, 1 to 32. Default 8.")),
                    "/worlddatatest coverage",
                    "It needs WorldData Core to be installed. It only reads."),
            new Entry("verify", "verify [radius]",
                    "Checks the Core against Minecraft: empty sections, water, heights, block scans, snapshots, neighborhood and light.",
                    List.of(new Option("radius", "how many chunks around you to check, 1 to 3. Default 1.")),
                    "/worlddatatest verify",
                    "It needs WorldData Core to be installed. Run it when the world is quiet. It only reads."),
            new Entry("monitorcheck", "monitorcheck",
                    "Checks that the Core's own API monitor counts exactly the calls this test mod makes.",
                    List.of(),
                    "/worlddatatest monitorcheck",
                    "It needs WorldData Core to be installed."),
            new Entry("stop", "stop",
                    "Ends the running test early. The report is written at the start of the next tick.",
                    List.of(),
                    "/worlddatatest stop",
                    ""),
            new Entry("status", "status",
                    "Shows how far the running test is, with the current operations per second.",
                    List.of(),
                    "/worlddatatest status",
                    ""),
            new Entry("times", "times",
                    "Compares the saved core run and the saved vanilla run: time to finish and operations per second side by side.",
                    List.of(),
                    "/worlddatatest times",
                    "Run both sources with run first."),
            new Entry("latency", "latency",
                    "Shows how long each call takes (p50 is the typical call, p99 is the slow end), Core against Minecraft.",
                    List.of(),
                    "/worlddatatest latency",
                    "Run both sources with run first."),
            new Entry("apicoverage", "apicoverage",
                    "Shows which APIs each side used during the saved runs.",
                    List.of(),
                    "/worlddatatest apicoverage",
                    ""),
            new Entry("spikes", "spikes",
                    "Shows the slowest server ticks of the current or last run: a side observation of what the run itself cost.",
                    List.of(),
                    "/worlddatatest spikes",
                    ""),
            new Entry("edits", "edits",
                    "Shows how the checks after the block-edit bursts of a run came out so far.",
                    List.of(),
                    "/worlddatatest edits",
                    ""),
            new Entry("sources", "sources",
                    "Explains what source auto means right now: whether WorldData Core is installed and ready.",
                    List.of(),
                    "/worlddatatest sources",
                    ""),
            new Entry("help", "help [command]",
                    "Shows this help. With a command name it explains that command and each of its options.",
                    List.of(new Option("command", "one of the commands above, for example ramp or counts watch.")),
                    "/worlddatatest help ramp",
                    ""));

    private CommandHelp() {}

    public static List<Entry> entries() {
        return ENTRIES;
    }

    public static List<String> names() {
        List<String> names = new ArrayList<>();
        for (Entry entry : ENTRIES) names.add(entry.name().replace(' ', '_'));
        return names;
    }

    public static List<String> overview(String root) {
        String prefix = "/" + root + " ";
        List<String> lines = new ArrayList<>();
        lines.add("WorldData Core Test: type " + prefix + "<command>. " + prefix + "help <command> explains one command and its options.");
        lines.add("What do you want to know?");
        lines.add("  How fast is WorldData Core? " + prefix + "ramp (operations per second) or " + prefix + "efficiency mix (operations per millisecond)");
        lines.add("  Full test, Core against Minecraft: " + prefix + "run core, then " + prefix + "run vanilla, then " + prefix + "times");
        lines.add("  Does the Core show the same blocks as Minecraft? " + prefix + "counts, " + prefix + "verify, " + prefix + "coverage");
        lines.add("  Speed of one call: " + prefix + "bench compare stateIdAt");
        lines.add("  Speed of every Core API: " + prefix + "apis");
        lines.add("  Stop what is running: " + prefix + "stop");
        StringBuilder all = new StringBuilder("All commands: ");
        for (int i = 0; i < ENTRIES.size(); i++) {
            if (i > 0) all.append(", ");
            all.append(ENTRIES.get(i).name());
        }
        lines.add(all.toString());
        lines.add("Tests that write blocks (run, counts watch with churn) need a throwaway world.");
        return lines;
    }

    public static List<String> detail(String root, String name) {
        Entry entry = find(name);
        if (entry == null) return List.of();
        String prefix = "/" + root + " ";
        List<String> lines = new ArrayList<>();
        lines.add(prefix + entry.usage());
        lines.add(entry.summary());
        for (Option option : entry.options()) lines.add("  " + option.name() + ": " + option.meaning());
        lines.add("Example: " + entry.example().replace("/worlddatatest ", prefix));
        if (!entry.warning().isEmpty()) lines.add("Note: " + entry.warning());
        return lines;
    }

    public static Entry find(String name) {
        if (name == null) return null;
        String wanted = name.trim().toLowerCase(Locale.ROOT).replace('_', ' ');
        if (wanted.equals("throttle")) wanted = "ramp";
        if (wanted.equals("watch")) wanted = "counts watch";
        for (Entry entry : ENTRIES) if (entry.name().equals(wanted)) return entry;
        return null;
    }
}
