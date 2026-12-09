package mapqueue;

import java.util.Arrays;
import java.util.List;

/** Checks the lobby logic without the game: modes, names, map picking, angles, Hypixel's lines. */
public final class SelfTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] args) {
        check(Lobby.Mode.byWord("2s") == Lobby.Mode.DOUBLES && Lobby.Mode.byWord("Quads") == Lobby.Mode.FOURS
                && Lobby.Mode.byWord("4v4") == Lobby.Mode.FOUR_V_FOUR && Lobby.Mode.byWord("lighthouse") == null, "mode words");
        check(Lobby.Mode.byLocation("BEDWARS_FOUR_THREE") == Lobby.Mode.THREES && Lobby.Mode.byLocation("LOBBY") == null, "location modes");
        check(Lobby.holoNames("§bDoubles§7 [v1.11.3]", Lobby.Mode.DOUBLES) && !Lobby.holoNames("§bDoubles§7 [v1.11.3]", Lobby.Mode.SOLO)
                && Lobby.holoNames("§b4v4", Lobby.Mode.FOUR_V_FOUR) && !Lobby.holoNames("§b4v4v4v4", Lobby.Mode.FOUR_V_FOUR), "holograms");
        List<String> page = Arrays.asList(null, "§aLighthouse", "§aLight Tower", "§aGlacier", "§aNext Page", "§aRandom Map", "§cClose");
        check(MapQueuePlugin.listed(" Lighthouse, aquarium ,,lighthouse\nGlacier").equals(Arrays.asList("Lighthouse", "aquarium", "Glacier")),
                "map list: trimmed, no repeats, commas or lines");
        check(MapQueuePlugin.without(Arrays.asList("Lighthouse", "Glacier"), "Lighthouse").equals(Arrays.asList("Glacier")), "list not the map you're in");
        check(MapQueuePlugin.without(Arrays.asList("light", "Glacier"), "Lighthouse").equals(Arrays.asList("Glacier")), "list entry by start");
        check(MapQueuePlugin.without(Arrays.asList("tower", "Glacier"), "Light Tower").equals(Arrays.asList("Glacier")), "list entry by word");
        check(MapQueuePlugin.without(Arrays.asList("Lighthouse"), "Lighthouse").equals(Arrays.asList("Lighthouse")), "the only map stays");
        check(MapQueuePlugin.without(Arrays.asList("Aquarium", "Glacier"), "Lighthouse").size() == 2, "other maps stay");
        check(MapQueuePlugin.listed("").isEmpty() && MapQueuePlugin.listed(null).isEmpty(), "empty map list");
        check(Lobby.pick(page, "lighthouse") == 1, "exact map");
        check(Lobby.pick(page, "light") == 1, "map by start (first wins)");
        check(Lobby.pick(page, "tower") == 2, "map by part");
        check(Lobby.pick(page, "LIGHT TOWER") == 2, "map case and spaces");
        check(Lobby.pick(page, "page") == -1 && Lobby.pick(page, "random") == -1 && Lobby.pick(page, "close") == -1, "buttons aren't maps");
        check(Lobby.pick(page, "aquarium") == -1, "missing map");
        check(Lobby.pick(Arrays.asList("§aEnclosed", "§aClose"), "enclosed") == 0, "a map with a button's word in it");
        // Hypixel's real selector (from a recording): the arrow's name, Go Back, NEW! maps
        List<String> real = Arrays.asList("§aAtlas Prime §b§lNEW!", "§eLeft-click for next page!", "§aGo Back", "§bRandom Favorite");
        check(Lobby.pick(real, "page") == -1 && Lobby.pick(real, "left") == -1 && Lobby.pick(real, "go") == -1, "real buttons aren't maps");
        check(Lobby.pick(real, "atlas prime") == 0 && Lobby.mapName(real.get(0)).equals("Atlas Prime"), "a NEW! map");
        check(Lobby.find(real, java.util.regex.Pattern.compile("next page", java.util.regex.Pattern.CASE_INSENSITIVE)) == 1, "the real next page arrow");
        check(Lobby.pick(Arrays.asList("§aHollow Nights"), "llow") == -1, "not anywhere in the name");
        check(Lobby.find(Arrays.asList("§bRandom Favorite", "§aRandom Map"), java.util.regex.Pattern.compile("^random map$", java.util.regex.Pattern.CASE_INSENSITIVE)) == 1,
                "Random Map, not Random Favorite");
        check(Math.abs(Lobby.reach(0, 64, 0, 0, 64, 3.3) - 3.0) < 0.001, "reach from the eyes to the box");
        check(Lobby.find(page, java.util.regex.Pattern.compile("next page", java.util.regex.Pattern.CASE_INSENSITIVE)) == 4, "next page");
        float[] a = Lobby.angles(0, 64, 0, 0, 65.62, 10);   // straight ahead (+z) at eye height
        check(Math.abs(a[0]) < 0.01 && Math.abs(a[1]) < 0.01, "angles ahead " + Arrays.toString(a));
        a = Lobby.angles(0, 64, 0, -10, 65.62, 0);   // -x is yaw 90
        check(Math.abs(a[0] - 90) < 0.01, "angles west " + Arrays.toString(a));
        a = Lobby.angles(0, 64, 0, 0, 55.62, 10);   // below: pitch down is positive
        check(a[1] > 44 && a[1] < 46, "pitch down " + Arrays.toString(a));
        check(Lobby.yawGap(359, 1) == 2 && Lobby.yawGap(-170, 190) == 0 && Lobby.yawGap(10, 100) == 90, "yaw gap");
        double[] aim = Lobby.stickAim(-3.5, 68, -11.5, -37, -1, new java.util.Random(1));   // Doubles NPC from the spawn
        check(aim[0] == -4 && aim[1] >= 67.82 && aim[1] <= 67.92, "stick aims at the face toward you " + Arrays.toString(aim));
        check(Lobby.SLOW_DOWN.equals(Lobby.stops("Woah there, slow down!", false)), "slow down");
        check("The Teleport Stick is on cooldown".equals(Lobby.stops("You must wait 3s before using this gadget again!", false)), "stick cooldown");
        check(Lobby.stops("You have left too many Bed Wars games early", false) != null, "blocked");
        check(Lobby.stops("Your party is too large for this game!", true) != null, "error after the click");
        check(Lobby.stops("Your party is too large for this game!", false) == null, "error before the click");
        check(Lobby.stops("[MVP+] FailedMyself joined the lobby!", true) == null, "lobby lines");
        check(Lobby.stops("Steve: you can't do that", true) == null, "player chat");
        check(Lobby.stops("Party > [VIP] Bob: failed", true) == null, "party chat");
        check(Lobby.MOVES.matcher("/l bedwars").find() && Lobby.MOVES.matcher("/p warp").find() && !Lobby.MOVES.matcher("/locraw").find()
                && !Lobby.MOVES.matcher("/lb").find(), "moving commands");
        if (failed > 0) {
            System.out.println(failed + " failed");
            System.exit(1);
        }
        System.out.println("self test ok");
    }
}
