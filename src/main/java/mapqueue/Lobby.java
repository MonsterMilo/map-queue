package mapqueue;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** What /req knows about Bed Wars lobbies: modes, names, menus and where to look. No game calls, so it's easy to test. */
final class Lobby {
    private Lobby() {}

    enum Mode {
        SOLO("Solo", "BEDWARS_EIGHT_ONE", "solo", "solos", "1s", "1"),
        DOUBLES("Doubles", "BEDWARS_EIGHT_TWO", "doubles", "double", "duos", "2s", "2"),
        THREES("3v3v3v3", "BEDWARS_FOUR_THREE", "3v3v3v3", "3s", "trios", "3"),
        FOURS("4v4v4v4", "BEDWARS_FOUR_FOUR", "4v4v4v4", "4s", "quads", "fours", "4"),
        FOUR_V_FOUR("4v4", "BEDWARS_TWO_FOUR", "4v4");

        /** The mode's name on its NPC's hologram and in the menus. */
        final String label;
        /** Hypixel's name for it in the location. */
        final String location;
        private final String[] words;

        Mode(String label, String location, String... words) {
            this.label = label;
            this.location = location;
            this.words = words;
        }

        /** The mode a word names ("doubles", "2s"...), or null. */
        static Mode byWord(String word) {
            if (word == null) return null;
            String w = word.toLowerCase(Locale.ROOT);
            for (Mode m : values()) for (String x : m.words) if (x.equals(w)) return m;
            return null;
        }

        /** The mode of a Bed Wars location mode ("BEDWARS_EIGHT_TWO"), or null. */
        static Mode byLocation(String mode) {
            for (Mode m : values()) if (m.location.equals(mode)) return m;
            return null;
        }
    }

    /** A map's name as Hypixel shows it, without its "NEW!" tag ("Atlas Prime §b§lNEW!"). */
    static String mapName(String s) { return strip(s).replaceAll("\\s*NEW!$", ""); }

    /** Without colour codes, trimmed. */
    static String strip(String s) { return s == null ? "" : s.replaceAll("§.", "").trim(); }

    /** For comparing map names: lower case letters and digits only. */
    static String norm(String s) { return strip(s).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }

    /** Whether a hologram line names this mode, e.g. "§bDoubles§7 [v1.11.3]". */
    static boolean holoNames(String line, Mode mode) {
        return strip(line).replaceAll("(?i)\\s*\\[v[^\\]]*\\]$", "").equalsIgnoreCase(mode.label);
    }

    /** Whole item names that aren't maps ("Enclosed" is a map: only the whole name counts). */
    private static final Pattern NAV = Pattern.compile("^(next page|previous page|close|go back|random.*|.*click for (next|previous|last) page.*)$",
            Pattern.CASE_INSENSITIVE);

    /**
     * The menu slot whose item names {@code want}: the same name, else one starting with it, else one
     * with a word starting with it ("tower": Light Tower). Next Page, Close and the like never count.
     * -1 when none does. Not "anywhere in the name": pages are looked at one by one, and a loose match
     * on page 1 would win over the map asked for on page 2.
     */
    static int pick(List<String> names, String want) {
        String w = norm(want);
        if (w.isEmpty()) return -1;
        for (int pass = 0; pass < 3; pass++) {
            for (int slot = 0; slot < names.size(); slot++) {
                String name = names.get(slot);
                if (name == null || NAV.matcher(strip(name)).find()) continue;
                String n = norm(name);
                if (n.isEmpty()) continue;
                if (pass == 0 ? n.equals(w) : pass == 1 ? n.startsWith(w) : wordStarts(name, w)) return slot;
            }
        }
        return -1;
    }

    private static boolean wordStarts(String name, String w) {
        for (String word : strip(name).split("[\\s_-]+")) if (norm(word).startsWith(w)) return true;
        return false;
    }

    /** The first slot whose item's name matches, or -1. */
    static int find(List<String> names, Pattern name) {
        for (int slot = 0; slot < names.size(); slot++) if (names.get(slot) != null && name.matcher(strip(names.get(slot))).find()) return slot;
        return -1;
    }

    /** From eyes at (x, y + 1.62, z) to the nearest point of a player's box at (tx, ty, tz): how the game measures reach. */
    static double reach(double x, double y, double z, double tx, double ty, double tz) {
        double ey = y + 1.62;
        double cx = Math.max(tx - 0.3, Math.min(x, tx + 0.3)), cy = Math.max(ty, Math.min(ey, ty + 1.8)), cz = Math.max(tz - 0.3, Math.min(z, tz + 0.3));
        return Math.sqrt((cx - x) * (cx - x) + (cy - ey) * (cy - ey) + (cz - z) * (cz - z));
    }

    /** {yaw, pitch} from eyes at (x, y + 1.62, z) to a point, as the game measures them. */
    static float[] angles(double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dy = ty - (y + 1.62), dz = tz - z;
        return new float[] {(float) (Math.toDegrees(Math.atan2(dz, dx)) - 90), (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)))};
    }

    /** How far apart two yaws are, the short way round (0 to 180). */
    static float yawGap(float a, float b) {
        float d = Math.abs((a - b) % 360f);
        return d > 180f ? 360f - d : d;
    }

    /**
     * Where to aim the Teleport Stick: the face of the block the NPC stands on that looks toward you,
     * near its top (Solo's NPC has leaves lower down). Lands you right in front of the NPC.
     */
    static double[] stickAim(double npcX, double npcY, double npcZ, double meX, double meZ, java.util.Random random) {
        int x = (int) Math.floor(npcX), y = (int) Math.floor(npcY - 0.01), z = (int) Math.floor(npcZ);
        double dx = meX - (x + 0.5), dz = meZ - (z + 0.5);
        double cx = 0.5 + (random.nextDouble() - 0.5) * 0.3, cz = 0.5 + (random.nextDouble() - 0.5) * 0.3;
        double cy = 0.82 + random.nextDouble() * 0.1;
        if (Math.abs(dx) > Math.abs(dz)) cx = dx < 0 ? 0 : 0.999;
        else cz = dz < 0 ? 0 : 0.999;
        return new double[] {x + cx, y + cy, z + cz};
    }

    // ------------------------------------------------------------------ Hypixel's answers

    /** Whole words only ("FailedMyself joined the lobby!" isn't a failure). */
    static final Pattern ERROR = Pattern.compile("\\b(your party|party is too|party leader|too many players|no games available|is full|cannot|can't"
            + "|could not|couldn't|failed|too fast|try again|not allowed|you must|you need|please wait|an error|something went wrong|unable to"
            + "|don't have permission|must be)\\b", Pattern.CASE_INSENSITIVE);
    static final Pattern SLOW = Pattern.compile("woah there, slow down|slow down!|on cooldown|sending commands too fast"
            + "|wait \\d+(\\.\\d+)? ?(s|secs?|seconds?) before", Pattern.CASE_INSENSITIVE);
    /** A gadget's cooldown (the Teleport Stick), not Hypixel's command limit. */
    static final Pattern GADGET = Pattern.compile("gadget|teleport stick", Pattern.CASE_INSENSITIVE);
    static final Pattern BLOCKED = Pattern.compile("blocked from joining|left too many .*games early", Pattern.CASE_INSENSITIVE);
    private static final Pattern LOBBY = Pattern.compile("joined the lobby|has joined \\(|has quit|spooked into the lobby|unclaimed leveling reward"
            + "|click here to view", Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_HYPIXEL = Pattern.compile("^[^:]{1,40}:\\s|^Party >|^Guild >|^From |^To |^Sending you to|^\\[[^\\]]+\\] ",
            Pattern.CASE_INSENSITIVE);

    static final String SLOW_DOWN = "Hypixel asked to slow down";

    /** Why a chat line stops /req, or null. {@code clicked}: the NPC was clicked, so Hypixel's errors count. */
    static String stops(String line, boolean clicked) {
        String l = strip(line);
        if (l.isEmpty() || NOT_HYPIXEL.matcher(l).find() || LOBBY.matcher(l).find()) return null;
        if (BLOCKED.matcher(l).find()) return "Blocked from joining games for a while (left games early)";
        if (SLOW.matcher(l).find()) return GADGET.matcher(l).find() ? "The Teleport Stick is on cooldown" : SLOW_DOWN;
        if (clicked && ERROR.matcher(l).find()) return l.length() > 70 ? l.substring(0, 67) + "..." : l;
        return null;
    }

    /** Commands you type that take you somewhere: they stop /req (mods send others, like /locraw). */
    static final Pattern MOVES = Pattern.compile("^/(l|lobby|hub|play|rejoin|leave|warp|limbo|swaplobby|p warp|party warp)\\b", Pattern.CASE_INSENSITIVE);
}
