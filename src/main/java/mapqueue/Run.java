package mapqueue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import prism.api.PluginContext;
import prism.api.game.Controls;
import prism.api.game.Entity;
import prism.api.game.Item;
import prism.api.game.LocalPlayer;
import prism.api.game.Player;
import prism.api.game.World;
import prism.api.hypixel.Location;
import prism.api.screen.ServerMenu;

/**
 * One /req: the steps a player takes, at a player's pace, on a thread of its own. Every look at the game
 * and every action goes through the client thread; this thread only waits in between.
 *
 * <ol>
 * <li>Not in a Bed Wars lobby: /l bedwars. Already in one but the mode's NPC isn't near: /stuck.</li>
 * <li>The mode's NPC is the Hypixel NPC standing under the hologram with the mode's name. Out of the
 * game's reach (3 blocks from the eyes): hold the Teleport Stick, aim at the block in front of the NPC,
 * use it (twice at most).</li>
 * <li>Turn to the NPC and right-click it (left-click if no menu comes).</li>
 * <li>Its menu: Map Selector. The selector: the map, or Next Page. Not on any page: not in rotation.</li>
 * </ol>
 * Menus stay off the screen. A Hypixel error, 30 seconds, /req stop, Esc or a command that moves you end it.
 */
final class Run implements Runnable {
    static final long TIMEOUT = Long.getLong("mapqueue.timeout", 30000L);
    /** The game's reach is 3 blocks from the eyes to the box; a little less, to be sure. */
    static final double REACH = 2.9;
    private static final Pattern STICK = Pattern.compile("teleport stick", Pattern.CASE_INSENSITIVE);
    private static final Pattern SELECTOR = Pattern.compile("map selector", Pattern.CASE_INSENSITIVE);
    private static final Pattern NEXT = Pattern.compile("next page", Pattern.CASE_INSENSITIVE);
    private static final Pattern RANDOM = Pattern.compile("^random map$", Pattern.CASE_INSENSITIVE);

    /** Stopped from outside (/req stop, Esc, the plugin stopping): no message from the run itself. */
    static final class Stop extends Exception {
        Stop() { super(null, null, false, false); }
    }

    /** Ends the run with a reason. */
    static final class Failed extends Exception {
        Failed(String why) { super(why, null, false, false); }
    }

    interface Owner {
        /** The run ended: {@code why} is null after a join or "not in rotation" (already said). */
        void ended(Run run, String why, String done);

        /** Server changes seen so far. */
        int worlds();

        Location location();
    }

    final PluginContext ctx;
    final Owner owner;
    final Lobby.Mode mode;
    final String map;
    final long at = System.currentTimeMillis();
    final Random random = new Random();
    private final List<String> marks = new ArrayList<>();

    volatile boolean stopped;
    volatile String error;
    /** What it's doing now, for the cover ("Finding the NPC"). */
    volatile String step = "Starting";
    /** The NPC was clicked: Hypixel's error lines count from here. */
    volatile boolean clicked;
    /** The menu it has open (closed when it ends early). */
    private volatile ServerMenu menu;
    private volatile String opened;
    /** The hotbar slot held before the stick (-1: not changed). */
    private volatile int heldBefore = -1;

    Run(PluginContext ctx, Owner owner, Lobby.Mode mode, String map) {
        this.ctx = ctx;
        this.owner = owner;
        this.mode = mode;
        this.map = map;
    }

    @Override
    public void run() {
        String why = null, done = null;
        try {
            done = steps();
        } catch (Stop s) {
            return;   // whoever stopped it says why
        } catch (Failed f) {
            why = f.getMessage();
        } catch (Throwable t) {
            ctx.log().error("/req failed", t);
            why = "Something went wrong (see the log)";
        }
        owner.ended(this, why, done);
    }

    /** Step times since the start, for /req last. */
    synchronized String times() {
        return String.join(", ", marks) + (opened != null ? " (menu from " + opened + ")" : "");
    }

    private synchronized void mark(String what) {
        marks.add(what + " " + String.format(java.util.Locale.ROOT, "%.1fs", (System.currentTimeMillis() - at) / 1000.0));
    }

    /**
     * Cleans up on the client thread: stops its turn, drops its menu ask, and unless it joined a game,
     * closes a menu it had open and holds the slot from before the stick again.
     */
    void cleanUp(boolean joined) {
        Controls c = ctx.game().controls();
        if (c == null) return;
        c.stopTurn();
        c.takeNextMenu(0, m -> { });
        if (joined) return;
        ServerMenu m = menu;
        if (m != null && !m.closed()) m.close();
        int slot = heldBefore;
        if (slot >= 0 && ctx.game().player() != null) c.selectSlot(slot);
    }

    // ------------------------------------------------------------------ the steps

    /** @return what it joined ("Lighthouse"), or null after saying the map isn't in rotation */
    private String steps() throws Stop, Failed {
        // 1. A Bed Wars lobby
        boolean fresh = false;
        if (!inBedWarsLobby()) {
            step = "Going to the lobby";
            int worlds = owner.worlds();
            ctx.game().sendChat("/l bedwars");
            if (waitFor(() -> owner.worlds() > worlds && inBedWarsLobby() ? Boolean.TRUE : null, 10000, 20) == null)
                throw new Failed("Didn't get to the Bed Wars lobby");
            fresh = true;
            mark("in lobby");
        }
        step = "Finding the NPC";
        Npc npc = waitFor(() -> client(() -> hotbarFilled() ? findNpc() : null), fresh ? 4000 : 800, 20);
        if (npc != null && fresh) sleep(10, 20);
        if (npc == null && !fresh) {
            double[] was = client(this::position);
            ctx.game().sendChat("/stuck");
            waitFor(() -> client(() -> moved(was, 1) ? Boolean.TRUE : null), 2000, 20);
            sleep(160, 280);
            npc = waitFor(() -> client(this::findNpc), 3000, 20);
        }
        if (npc == null) throw new Failed("No " + mode.label + " NPC here");
        mark("NPC found");

        // 2. Out of reach: the Teleport Stick (a second time if the first left it short)
        for (int use = 0; use < 2 && npc.reach > REACH; use++) {
            step = "Teleporting to the NPC";
            int stick = client(this::stickSlot);
            if (stick < 0) throw new Failed("Equip the Teleport Stick (Collectibles > Gadgets)");
            Npc to = npc;
            double[] aim = client(() -> {
                LocalPlayer me = ctx.game().player();
                if (me.hotbarSlot() != stick) {
                    if (heldBefore < 0) heldBefore = me.hotbarSlot();
                    controls().selectSlot(stick);
                }
                return Lobby.stickAim(to.x, to.y, to.z, me.x(), me.z(), random);
            });
            turnTo(aim[0], aim[1], aim[2], 35 + random.nextInt(16));
            sleep(10, 20);
            double[] before = client(this::position);
            mark("aimed stick");
            // whether it moved you is what counts: Prism 0.51.0's useItem() says false for a stick
            // even though the use went to the server
            client(() -> controls().useItem());
            Boolean went = waitFor(() -> client(() -> moved(before, 1.5) ? Boolean.TRUE : null), 1500, 20);
            if (went == null && use == 1) throw new Failed("The Teleport Stick didn't move you");
            mark("teleported");
            sleep(10, 20);
            Npc again = client(this::findNpc);
            if (again != null) npc = again;
        }
        if (npc.reach > REACH) throw new Failed("Couldn't get close enough to the NPC");

        // 3. The NPC (whatever is held stays: clicking an entity doesn't use it)
        turnTo(npc.x, npc.y + 1.5, npc.z, 35 + random.nextInt(16));
        sleep(10, 20);
        clicked = true;
        step = "Clicking the NPC";
        mark("aimed at NPC");
        AtomicReference<ServerMenu> next = new AtomicReference<>();
        ServerMenu npcMenu = null;
        // one click, then time for the menu to come (a slow connection), before trying the other button
        String[] tries = {"right-click", "left-click", "right-click"};
        for (int i = 0; i < tries.length && npcMenu == null; i++) {
            Npc target = npc;
            boolean left = i % 2 == 1;
            boolean ok = client(() -> {
                Entity e = target.entity;
                controls().takeNextMenu(4000, next::set);
                return left ? controls().attack(e) : controls().interact(e);
            });
            if (!ok) throw new Failed("The NPC is gone");
            npcMenu = waitFor(next::get, 1500, 10);
            if (npcMenu != null) opened = tries[i];
            else sleep(30, 60);
        }
        if (npcMenu == null) throw new Failed("The NPC's menu didn't open");
        menu = npcMenu;
        mark("NPC menu open");

        // 4. Map Selector, then the map
        step = "Opening the map selector";
        ServerMenu first = npcMenu;
        Integer sel = waitFor(() -> slotOf(first, SELECTOR), 1500, 20);
        if (sel == null) throw new Failed("No Map Selector in the menu");
        sleep(20, 35);
        click(first, sel, next);
        mark("clicked selector");
        ServerMenu shown = first;
        String seen = key(first);
        for (int page = 0; page < 8; page++) {
            // Next Page opens a new menu or fills the same one again
            ServerMenu prev = shown;
            String was = seen;
            shown = waitFor(() -> {
                ServerMenu n = next.get();
                if (n != null) return n;
                return !prev.closed() && !key(prev).equals(was) && !key(prev).isEmpty() ? prev : null;
            }, 2500, 10);
            if (shown == null) throw new Failed(page == 0 ? "The map list didn't open" : "The next page of maps didn't open");
            menu = shown;
            ServerMenu list = shown;
            waitFor(() -> key(list).isEmpty() ? null : Boolean.TRUE, 1500, 10);
            sleep(15, 25);   // a moment for items sent one by one
            mark("map page " + (page + 1));
            List<String> names = names(shown);
            seen = key(shown);
            step = page == 0 ? "Looking for " + map : "Looking for " + map + " (page " + (page + 1) + ")";
            boolean random = Lobby.norm(map).equals("random");
            if (random) {
                int rnd = Lobby.find(names, RANDOM);   // Random Map, never Random Favorite
                if (rnd < 0) rnd = slotWithId(shown, "minecraft:fireworks");
                if (rnd >= 0) return join(shown, rnd, "Random map");
            } else {
                int hit = Lobby.pick(names, map);
                if (hit >= 0) return join(shown, hit, Lobby.mapName(names.get(hit)));
            }
            int more = Lobby.find(names, NEXT);
            if (more < 0) {
                if (random) throw new Failed("No Random Map in the map list");
                return null;   // not in rotation
            }
            sleep(20, 30);
            click(shown, more, next);
        }
        throw new Failed("The map list has too many pages");
    }

    /** Clicks the map and waits to be sent to the game. */
    private String join(ServerMenu list, int slot, String name) throws Stop, Failed {
        sleep(20, 35);
        step = "Joining " + name;
        int worlds = owner.worlds();
        if (!client(() -> list.click(slot))) throw new Failed("The map list closed");
        // the menu stays ours until the server sends you on: a failure or a stop before then closes it
        mark("clicked map");
        if (waitFor(() -> owner.worlds() > worlds ? Boolean.TRUE : null, 10000, 20) == null) throw new Failed("Didn't join the game");
        mark("joined");
        return name;
    }

    /** Clicks a slot that opens the next menu, which comes to {@code next}. */
    private void click(ServerMenu m, int slot, AtomicReference<ServerMenu> next) throws Stop, Failed {
        next.set(null);
        client(() -> {
            controls().takeNextMenu(3000, next::set);
            return null;
        });
        if (!client(() -> m.click(slot))) throw new Failed("The menu closed");
    }

    /** Turns to a point; moving the mouse during the turn changes the aim, so it's checked and tried again (3 times). */
    private void turnTo(double x, double y, double z, int ms) throws Stop, Failed {
        for (int t = 0; t < 3; t++) {
            int time = t == 0 ? ms : 25;
            float[] want = client(() -> {
                LocalPlayer me = ctx.game().player();
                return Lobby.angles(me.x(), me.y(), me.z(), x, y, z);
            });
            CompletableFuture<Boolean> turn = client(() -> controls().turn(want[0], want[1], time));
            if (!get(turn, time + 2000)) throw new Failed("The camera turn was stopped");
            float[] now = client(() -> new float[] {ctx.game().player().yaw(), ctx.game().player().pitch()});
            float dy = Lobby.yawGap(now[0], want[0]), dp = Math.abs(now[1] - want[1]);
            if (dy < 2 && dp < 2) return;
            mark(String.format(java.util.Locale.ROOT, "aim off %.1f/%.1f, again", dy, dp));
        }
    }

    // ------------------------------------------------------------------ the game (client thread)

    private Controls controls() {
        Controls c = ctx.game().controls();
        if (c == null) throw new IllegalStateException("this Prism can't do /req (update Prism)");
        return c;
    }

    private boolean inBedWarsLobby() {
        Location l = owner.location();
        return l != null && l.is("BEDWARS") && l.lobby() != null;
    }

    private boolean hotbarFilled() {
        LocalPlayer me = ctx.game().player();
        if (me == null) return false;
        for (int i = 0; i < 9; i++) if (me.inventory().get(i) != null) return true;
        return false;
    }

    private int stickSlot() {
        List<Item> inv = ctx.game().player().inventory();
        for (int i = 0; i < 9; i++) if (inv.get(i) != null && STICK.matcher(Lobby.strip(inv.get(i).name())).find()) return i;
        return -1;
    }

    private double[] position() {
        LocalPlayer me = ctx.game().player();
        return me == null ? null : new double[] {me.x(), me.y(), me.z()};
    }

    private boolean moved(double[] from, double blocks) {
        double[] now = position();
        return from != null && now != null && Math.hypot(now[0] - from[0], now[2] - from[2]) > blocks;
    }

    static final class Npc {
        final Entity entity;
        final double x, y, z, distance;
        /** From your eyes to its box, as the game measures reach. */
        final double reach;

        Npc(Entity entity, double distance, double reach) {
            this.entity = entity;
            this.x = entity.x();
            this.y = entity.y();
            this.z = entity.z();
            this.distance = distance;
            this.reach = reach;
        }
    }

    /** The mode's NPC: a Hypixel NPC (not a real player) under the hologram with the mode's name. */
    private Npc findNpc() {
        World w = ctx.game().world();
        LocalPlayer me = ctx.game().player();
        if (w == null || me == null) return null;
        List<Entity> holos = new ArrayList<>();
        for (Entity e : w.entities()) if ("ArmorStand".equals(e.type()) && Lobby.holoNames(e.customName(), mode)) holos.add(e);
        if (holos.isEmpty()) return null;
        List<Player> npcs = new ArrayList<>();
        for (Player p : w.players()) if (p.uuid() != null && p.uuid().version() != 4) npcs.add(p);   // real players are version 4
        Npc best = null;
        for (Entity h : holos) {
            for (Player p : npcs) {
                double dx = p.x() - h.x(), dz = p.z() - h.z();
                if (dx * dx + dz * dz > 2.25 || Math.abs(p.y() - h.y()) > 4) continue;
                double d = Math.sqrt(Math.pow(p.x() - me.x(), 2) + Math.pow(p.y() - me.y(), 2) + Math.pow(p.z() - me.z(), 2));
                if (d < 0.3) continue;   // that's you
                if (best == null || d < best.distance) best = new Npc(p, d, Lobby.reach(me.x(), me.y(), me.z(), p.x(), p.y(), p.z()));
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ menus (readable from any thread)

    private static List<String> names(ServerMenu m) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < m.size(); i++) {
            Item it = m.item(i);
            out.add(it == null ? null : it.name());
        }
        return out;
    }

    /** What the menu shows, to tell a new page from the last one. */
    private static String key(ServerMenu m) {
        StringBuilder b = new StringBuilder();
        List<String> names = names(m);
        for (int i = 0; i < names.size(); i++) if (names.get(i) != null && !Lobby.strip(names.get(i)).isEmpty()) b.append(i).append(':').append(Lobby.strip(names.get(i))).append('|');
        return b.toString();
    }

    private static Integer slotOf(ServerMenu m, Pattern name) {
        int s = Lobby.find(names(m), name);
        return s < 0 ? null : s;
    }

    private static int slotWithId(ServerMenu m, String id) {
        for (int i = 0; i < m.size(); i++) if (m.item(i) != null && id.equals(m.item(i).id())) return i;
        return -1;
    }

    // ------------------------------------------------------------------ waiting

    private void check() throws Stop, Failed {
        if (stopped) throw new Stop();
        String e = error;
        if (e != null) throw new Failed(e);
        if (System.currentTimeMillis() - at > TIMEOUT) throw new Failed("Timed out");
    }

    private void sleep(int from, int to) throws Stop, Failed { pause(from + random.nextInt(to - from + 1)); }

    private void pause(long ms) throws Stop, Failed {
        long until = System.currentTimeMillis() + ms;
        for (;;) {
            check();
            long left = until - System.currentTimeMillis();
            if (left <= 0) return;
            try {
                Thread.sleep(Math.min(left, 10));
            } catch (InterruptedException e) {
                throw new Stop();
            }
        }
    }

    private interface Probe<T> { T get() throws Stop, Failed; }

    /** {@code test}'s first non-null answer within {@code ms}, or null. */
    private <T> T waitFor(Probe<T> test, long ms, long every) throws Stop, Failed {
        long until = System.currentTimeMillis() + ms;
        for (;;) {
            check();
            T v = test.get();
            if (v != null) return v;
            if (System.currentTimeMillis() >= until) return null;
            pause(every);
        }
    }

    /** Runs on the client thread and waits for the answer. */
    private <T> T client(Supplier<T> read) throws Stop, Failed {
        check();
        CompletableFuture<T> f = new CompletableFuture<>();
        ctx.scheduler().runOnClientThread(() -> {
            try {
                f.complete(read.get());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        return get(f, 3000);
    }

    private <T> T get(CompletableFuture<T> f, long ms) throws Stop, Failed {
        long until = System.currentTimeMillis() + ms;
        for (;;) {
            check();
            try {
                return f.get(10, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) {
                if (System.currentTimeMillis() >= until) throw new Failed("The game didn't answer");
            } catch (InterruptedException e) {
                throw new Stop();
            } catch (java.util.concurrent.ExecutionException e) {
                Throwable c = e.getCause();
                if (c instanceof IllegalStateException && c.getMessage() != null && c.getMessage().startsWith("this Prism")) throw new Failed(c.getMessage());
                throw new IllegalStateException(c);
            }
        }
    }
}
