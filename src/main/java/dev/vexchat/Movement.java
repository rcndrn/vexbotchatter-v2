package dev.vexchat;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.command.argument.BlockPosArgumentType;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.MovementType;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Makes VexBot bots walk around when they are NOT fighting:
 *  - guards walk a patrol route around their kingdom
 *  - other kingdom bots wander near their home
 *  - after a fight, every bot first walks back home
 * VexBot keeps full control while a bot is fighting.
 */
public final class Movement {
    public static final String STAY_TAG = "vexchat_stay";
    public static final String HOME_TAG = "vexchat_home:";
    private static final Random RNG = new Random();
    private static final int THINK_EVERY = 10;

    private static final class M {
        String mode = "idle";     // patrol, wander, home, wait, fight, stay
        String why = "";
        double tx, tz;
        boolean hasTarget;
        int waitTicks;
        int routeIdx = -1;
        double lastDist = 1e9;
        int stuck;
        boolean busy;
        boolean wasBusy;
        boolean order;    // walking somewhere because a player told it to
        int routeDir = 1; // +1 forwards, -1 backwards (there-and-back routes)
    }

    /** Forget what a bot was doing (new route, unassigned, ...). */
    public static void restart(Entity bot) {
        M m = STATE.get(bot.getUuid());
        if (m == null) return;
        m.hasTarget = false;
        m.routeIdx = -1;
        m.routeDir = 1;
        m.waitTicks = 0;
        m.order = false;
        m.mode = "idle";
    }

    private static final Map<UUID, M> STATE = new HashMap<>();
    private static final Map<UUID, Long> LAST_COMBAT = new HashMap<>();
    private static final Map<Class<?>, List<Field>> TARGET_FIELDS = new ConcurrentHashMap<>();

    private Movement() {}

    public static void reset() {
        STATE.clear();
        LAST_COMBAT.clear();
    }

    /** Called when a bot hits or gets hit. */
    public static void combat(Entity e) {
        if (e != null && BotDetector.isBot(e)) LAST_COMBAT.put(e.getUuid(), Brain.now());
    }

    // ------------------------------------------------------------------ ticking

    public static void tick(MinecraftServer server) {
        ChatConfig cfg = ChatConfig.get();
        if (!cfg.enabled || !cfg.movementEnabled) return;
        boolean think = Brain.now() % THINK_EVERY == 0;

        for (ServerWorld world : server.getWorlds()) {
            for (Entity e : world.iterateEntities()) {
                if (!(e instanceof LivingEntity bot) || !bot.isAlive() || !BotDetector.isBot(bot)) continue;
                M existing = STATE.get(bot.getUuid());
                boolean ordered = existing != null && existing.order;
                if (!ordered && bot.getCommandTags().contains(STAY_TAG)) continue;
                Kingdoms.Kingdom k = Kingdoms.ofBot(bot);
                boolean onRoute = Routes.get(Routes.routeOf(bot)) != null;
                if (!ordered && !onRoute && k == null && !cfg.wanderUnassigned) continue;

                M m = STATE.computeIfAbsent(bot.getUuid(), u -> new M());
                ensureHome(bot);
                if (think) decide(world, bot, k, m);
                if (!m.busy && m.hasTarget && m.waitTicks <= 0) steer(world, bot, m);
                else if (m.waitTicks > 0) m.waitTicks--;
            }
        }
        if (think && Brain.now() % 200 == 0) {
            // forget bots that are gone
            STATE.keySet().removeIf(u -> {
                for (ServerWorld w : server.getWorlds()) if (w.getEntity(u) != null) return false;
                return true;
            });
        }
    }

    private static void decide(ServerWorld world, LivingEntity bot, Kingdoms.Kingdom k, M m) {
        List<double[]> myRoute = Routes.get(Routes.routeOf(bot));
        String why = (m.order || (myRoute != null && k == null)) ? fightReason(world, bot) : busyReason(world, bot, k);
        m.busy = why != null;
        m.why = why == null ? "" : why;
        if (m.busy && m.order) return; // pause the order, carry on after the fight
        if (m.order) return;           // already walking to the ordered spot
        if (m.busy) {
            m.mode = "fight";
            m.hasTarget = false;
            m.wasBusy = true;
            return;
        }
        // Fight just ended -> walk home first
        if (m.wasBusy) {
            m.wasBusy = false;
            double[] h = homeOf(bot, k);
            if (h != null && dist(bot, h[0], h[1]) > 6) {
                setTarget(m, "home", h[0], h[1]);
                Brain.say(bot, "going_home", null, false);
                return;
            }
        }
        if (m.hasTarget || m.waitTicks > 0) return;

        // Recorded route: walk it point by point (loop, or there and back)
        if (myRoute != null && !myRoute.isEmpty()) {
            nextRoutePoint(bot, m, myRoute);
            return;
        }

        String role = Kingdoms.roleOf(bot);
        List<double[]> route = k == null ? null : routeOf(k);
        if (Kingdoms.GUARD.equals(role) && route != null && !route.isEmpty()) {
            if (m.routeIdx < 0) m.routeIdx = nearest(bot, route);
            else m.routeIdx = (m.routeIdx + 1) % route.size();
            double[] p = route.get(m.routeIdx);
            setTarget(m, "patrol", p[0] + RNG.nextGaussian() * 0.8, p[1] + RNG.nextGaussian() * 0.8);
        } else {
            double[] h = homeOf(bot, k);
            if (h == null) return;
            double r = Kingdoms.KING.equals(role) ? Math.min(5, ChatConfig.get().wanderRadius) : ChatConfig.get().wanderRadius;
            double a = RNG.nextDouble() * Math.PI * 2, d = 2 + RNG.nextDouble() * Math.max(1, r - 2);
            setTarget(m, "wander", h[0] + Math.cos(a) * d, h[1] + Math.sin(a) * d);
        }
    }

    private static void nextRoutePoint(LivingEntity bot, M m, List<double[]> route) {
        int n = route.size();
        if (m.routeIdx < 0 || m.routeIdx >= n) {
            m.routeIdx = nearest(bot, route);
        } else {
            int next = m.routeIdx + m.routeDir;
            if (next >= n || next < 0) {
                if (Routes.isLoop(route)) next = (next + n) % n;
                else { m.routeDir = -m.routeDir; next = m.routeIdx + m.routeDir; }
            }
            m.routeIdx = Math.max(0, Math.min(n - 1, next));
        }
        double[] p = route.get(m.routeIdx);
        setTarget(m, "route", p[0], p[2]);
    }

    private static void setTarget(M m, String mode, double x, double z) {
        m.mode = mode;
        m.tx = x;
        m.tz = z;
        m.hasTarget = true;
        m.lastDist = 1e9;
        m.stuck = 0;
    }

    private static void arrive(LivingEntity bot, M m) {
        m.hasTarget = false;
        if (m.order) {
            hold(bot, m);
            Brain.say(bot, "order_done", null, true);
            return;
        }
        switch (m.mode) {
            case "patrol" -> {
                m.waitTicks = 20 + RNG.nextInt(60);
                if (RNG.nextFloat() < 0.2f) Brain.say(bot, "patrol", null, false);
            }
            case "home" -> m.waitTicks = 40 + RNG.nextInt(60);
            case "route" -> {
                if (RNG.nextFloat() < 0.04f) {
                    m.waitTicks = 40 + RNG.nextInt(60); // short look-around now and then
                    if (RNG.nextFloat() < 0.4f) Brain.say(bot, "patrol", null, false);
                } else {
                    List<double[]> r = Routes.get(Routes.routeOf(bot));
                    if (r != null && !r.isEmpty()) { nextRoutePoint(bot, m, r); return; } // keep walking smoothly
                }
            }
            default -> {
                m.waitTicks = 60 + RNG.nextInt(120);
                if (RNG.nextFloat() < 0.05f) Brain.say(bot, "wander", null, false);
            }
        }
        m.mode = "wait";
    }

    /** Push the bot one tick towards its target. */
    private static void steer(ServerWorld world, LivingEntity bot, M m) {
        double dx = m.tx - bot.getX(), dz = m.tz - bot.getZ();
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d < 1.2) {
            arrive(bot, m);
            return;
        }
        double nx = dx / d, nz = dz / d;

        // Don't walk into lava or off a cliff
        BlockPos ahead = BlockPos.ofFloored(bot.getX() + nx, bot.getY(), bot.getZ() + nz);
        boolean lava = world.getFluidState(ahead).isIn(FluidTags.LAVA) || world.getFluidState(ahead.down()).isIn(FluidTags.LAVA);
        boolean cliff = true;
        for (int i = 1; i <= 4; i++) {
            if (!world.getBlockState(ahead.down(i)).isAir()) { cliff = false; break; }
        }
        if (lava || (cliff && bot.isOnGround())) {
            if (m.order) { hold(bot, m); Brain.say(bot, "order_stuck", null, true); return; }
            m.hasTarget = false;
            m.waitTicks = 20;
            m.mode = "wait";
            return;
        }

        // Give up on a target we can't reach
        if (Brain.now() % 20 == 0) {
            if (m.lastDist - d < 0.4) m.stuck++;
            else m.stuck = 0;
            m.lastDist = d;
            if (m.stuck >= 4) {
                if (m.order) { hold(bot, m); Brain.say(bot, "order_stuck", null, true); return; }
                m.hasTarget = false;
                m.waitTicks = 20;
                m.mode = "wait";
                return;
            }
        }

        // Move the bot ourselves (VexBot resets velocity every tick, so pushing doesn't work)
        double speed = ChatConfig.get().walkSpeed;
        Vec3d step = new Vec3d(nx * speed, 0, nz * speed);
        bot.move(MovementType.SELF, step);
        if (bot.horizontalCollision && bot.isOnGround()) {
            // Blocked: climb one block if there's room above
            BlockPos above = BlockPos.ofFloored(bot.getX(), bot.getY() + 2, bot.getZ());
            BlockPos aheadHead = BlockPos.ofFloored(bot.getX() + nx, bot.getY() + 2, bot.getZ() + nz);
            if (world.getBlockState(above).getCollisionShape(world, above).isEmpty()
                    && world.getBlockState(aheadHead).getCollisionShape(world, aheadHead).isEmpty()) {
                bot.move(MovementType.SELF, new Vec3d(0, 1.05, 0));
                bot.move(MovementType.SELF, step);
            }
        }
        // Fall if there's nothing underneath (in case VexBot isn't applying gravity while idle)
        if (!bot.isOnGround()) bot.move(MovementType.SELF, new Vec3d(0, -0.3, 0));
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        bot.setYaw(yaw);
        bot.setHeadYaw(yaw);
        bot.setBodyYaw(yaw);
    }

    // ------------------------------------------------------------------ busy check

    /** For orders: only a real fight stops the bot, not people standing nearby. */
    private static String fightReason(ServerWorld world, LivingEntity bot) {
        Long last = LAST_COMBAT.get(bot.getUuid());
        if (last != null && Brain.now() - last < ChatConfig.get().combatCooldownSeconds * 20L) return "just fought";
        String t = vexbotTarget(world, bot);
        return t == null ? null : "VexBot target (" + t + ")";
    }

    /** Stop here and stay until /vexchat move free. */
    private static void hold(LivingEntity bot, M m) {
        m.order = false;
        m.hasTarget = false;
        m.mode = "holding";
        bot.addCommandTag(STAY_TAG);
        setHome(bot, bot.getX(), bot.getZ());
    }

    /** Send a bot walking to x, z. */
    public static void order(LivingEntity bot, double x, double z) {
        M m = STATE.computeIfAbsent(bot.getUuid(), u -> new M());
        bot.removeCommandTag(STAY_TAG);
        m.order = true;
        m.waitTicks = 0;
        m.busy = false;
        m.wasBusy = false;
        setTarget(m, "order", x, z);
    }

    /** Why the bot should be left alone to fight, or null if it may walk. */
    private static String busyReason(ServerWorld world, LivingEntity bot, Kingdoms.Kingdom k) {
        Long last = LAST_COMBAT.get(bot.getUuid());
        if (last != null && Brain.now() - last < ChatConfig.get().combatCooldownSeconds * 20L) return "just fought";

        String t = vexbotTarget(world, bot);
        if (t != null) return "VexBot target (" + t + ")";

        double r = ChatConfig.get().strangerRange;
        for (ServerPlayerEntity p : world.getPlayers()) {
            if (p == bot || BotDetector.isBot(p) || !p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            if (Stealth.isSneaky(p)) continue;
            if (p.squaredDistanceTo(bot) > r * r) continue;
            if (k == null || Kingdoms.ofPlayer(p) != k) return "stranger nearby (" + p.getName().getString() + ")";
        }
        if (k != null) {
            for (LivingEntity other : Brain.botsNear(world, bot)) {
                Kingdoms.Kingdom ok = Kingdoms.ofBot(other);
                if (ok != null && (k.atWarWith(ok) || ok.atWarWith(k)) && other.squaredDistanceTo(bot) <= r * r) {
                    return "enemy bot nearby (" + Brain.botName(other) + ")";
                }
            }
        }
        return null;
    }

    /** Looks inside VexBot's bot for a field that holds who it's attacking. */
    private static String vexbotTarget(ServerWorld world, LivingEntity bot) {
        List<Field> fields = TARGET_FIELDS.computeIfAbsent(bot.getClass(), c0 -> {
            List<Field> out = new ArrayList<>();
            for (Class<?> c = c0; c != null && c != Object.class; c = c.getSuperclass()) {
                if (!c.getName().toLowerCase(Locale.ROOT).contains("vexbot")) continue;
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                    String n = f.getName().toLowerCase(Locale.ROOT);
                    if (n.contains("target") || n.contains("enemy") || n.contains("opponent") || n.contains("victim")) {
                        try { f.setAccessible(true); out.add(f); } catch (Throwable ignored) {}
                    }
                }
            }
            return out;
        });
        for (Field f : fields) {
            try {
                Object v = f.get(bot);
                if (v instanceof Optional<?> o) v = o.orElse(null);
                Entity t = null;
                if (v instanceof Entity en) t = en;
                else if (v instanceof UUID u) t = world.getEntity(u);
                if (t != null && t != bot && t.isAlive() && !t.isRemoved() && t.squaredDistanceTo(bot) < 48 * 48) {
                    return t.getName().getString();
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ homes and routes

    private static void ensureHome(LivingEntity bot) {
        for (String t : bot.getCommandTags()) if (t.startsWith(HOME_TAG)) return;
        setHome(bot, bot.getX(), bot.getZ());
    }

    public static void setHome(Entity bot, double x, double z) {
        for (String t : new ArrayList<>(bot.getCommandTags())) if (t.startsWith(HOME_TAG)) bot.removeCommandTag(t);
        bot.addCommandTag(HOME_TAG + (int) Math.floor(x) + ":" + (int) Math.floor(z));
    }

    /** Guards: their patrol route; everyone else: their home spot. */
    private static double[] homeOf(LivingEntity bot, Kingdoms.Kingdom k) {
        List<double[]> r = Routes.get(Routes.routeOf(bot));
        if (r != null && !r.isEmpty()) {
            double[] p = r.get(nearest(bot, r));
            return new double[]{p[0], p[2]};
        }
        if (Kingdoms.GUARD.equals(Kingdoms.roleOf(bot)) && k != null) {
            List<double[]> route = routeOf(k);
            if (!route.isEmpty()) return route.get(nearest(bot, route));
        }
        for (String t : bot.getCommandTags()) {
            if (!t.startsWith(HOME_TAG)) continue;
            String[] p = t.substring(HOME_TAG.length()).split(":");
            try { return new double[]{Integer.parseInt(p[0]) + 0.5, Integer.parseInt(p[1]) + 0.5}; } catch (Exception ignored) {}
        }
        return null;
    }

    /** Your own patrol points, or a ring around the kingdom if you haven't set any. */
    public static List<double[]> routeOf(Kingdoms.Kingdom k) {
        if (k.patrol != null && !k.patrol.isEmpty()) return k.patrol;
        List<double[]> ring = new ArrayList<>();
        double r = Math.min(k.radius * 0.6, 40);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            ring.add(new double[]{k.x + Math.cos(a) * r, k.z + Math.sin(a) * r});
        }
        return ring;
    }

    private static int nearest(Entity bot, List<double[]> pts) {
        int best = 0;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < pts.size(); i++) {
            double[] q = pts.get(i);
            double d = dist(bot, q[0], q.length >= 3 ? q[2] : q[1]);
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }

    private static double dist(Entity e, double x, double z) {
        double dx = e.getX() - x, dz = e.getZ() - z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ------------------------------------------------------------------ commands

    public static LiteralArgumentBuilder<ServerCommandSource> moveCommand() {
        return CommandManager.literal("move")
                .then(CommandManager.literal("on").executes(ctx -> toggle(ctx.getSource(), true)))
                .then(CommandManager.literal("off").executes(ctx -> toggle(ctx.getSource(), false)))
                .then(CommandManager.literal("stay").then(CommandManager.argument("bots", EntityArgumentType.entities()).executes(ctx -> {
                    Collection<? extends Entity> list = EntityArgumentType.getEntities(ctx, "bots");
                    for (Entity e : list) e.addCommandTag(STAY_TAG);
                    msg(ctx.getSource(), list.size() + " bot(s) will stay put");
                    return list.size();
                })))
                .then(CommandManager.literal("free").then(CommandManager.argument("bots", EntityArgumentType.entities()).executes(ctx -> {
                    Collection<? extends Entity> list = EntityArgumentType.getEntities(ctx, "bots");
                    for (Entity e : list) e.removeCommandTag(STAY_TAG);
                    msg(ctx.getSource(), list.size() + " bot(s) can walk around again");
                    return list.size();
                })))
                .then(CommandManager.literal("sethome").then(CommandManager.argument("bots", EntityArgumentType.entities()).executes(ctx -> {
                    Collection<? extends Entity> list = EntityArgumentType.getEntities(ctx, "bots");
                    Vec3d pos = ctx.getSource().getPosition();
                    for (Entity e : list) {
                        setHome(e, pos.x, pos.z);
                        M m = STATE.get(e.getUuid());
                        if (m != null) { m.hasTarget = false; m.wasBusy = true; }
                    }
                    msg(ctx.getSource(), "Home set here for " + list.size() + " bot(s). They'll walk back now.");
                    return list.size();
                })))
                .then(CommandManager.literal("here").then(CommandManager.argument("bots", EntityArgumentType.entities()).executes(ctx -> {
                    Vec3d p = ctx.getSource().getPosition();
                    return sendBots(ctx.getSource(), EntityArgumentType.getEntities(ctx, "bots"), p.x, p.z, "to you");
                })))
                .then(CommandManager.literal("goto").then(CommandManager.argument("bots", EntityArgumentType.entities())
                        .then(CommandManager.argument("pos", BlockPosArgumentType.blockPos()).executes(ctx -> {
                            BlockPos b = BlockPosArgumentType.getBlockPos(ctx, "pos");
                            return sendBots(ctx.getSource(), EntityArgumentType.getEntities(ctx, "bots"), b.getX() + 0.5, b.getZ() + 0.5,
                                    "to " + b.getX() + ", " + b.getZ());
                        }))))
                .then(CommandManager.literal("walk").then(CommandManager.argument("bots", EntityArgumentType.entities())
                        .then(dir("north", 0, -1)).then(dir("south", 0, 1)).then(dir("east", 1, 0)).then(dir("west", -1, 0))
                        .then(CommandManager.literal("forward").then(CommandManager.argument("blocks", IntegerArgumentType.integer(1, 1000)).executes(ctx -> {
                            float yaw = ctx.getSource().getRotation().y;
                            double r = Math.toRadians(yaw);
                            return walkDir(ctx, -Math.sin(r), Math.cos(r), "forward");
                        })))))
                .then(CommandManager.literal("debug").executes(ctx -> {
                    ServerCommandSource src = ctx.getSource();
                    Entity me = src.getEntity();
                    if (me == null) return 0;
                    List<LivingEntity> bots = Brain.botsNear(src.getWorld(), me);
                    if (bots.isEmpty()) msg(src, "No bots near you.");
                    if (!ChatConfig.get().movementEnabled) msg(src, "Walking is OFF. /vexchat move on");
                    for (LivingEntity b : bots) {
                        M m = STATE.get(b.getUuid());
                        String state;
                        if (m != null && m.order) state = "following your order -> " + (int) m.tx + ", " + (int) m.tz + (m.busy ? " (paused: " + m.why + ")" : "");
                        else if (b.getCommandTags().contains(STAY_TAG)) state = "holding position (/vexchat move free)";
                        else if (Kingdoms.ofBot(b) == null && !ChatConfig.get().wanderUnassigned) state = "not in a kingdom, so it doesn't walk";
                        else if (m == null) state = "starting...";
                        else if (Routes.routeOf(b) != null && Routes.get(Routes.routeOf(b)) == null) state = "route '" + Routes.routeOf(b) + "' doesn't exist any more";
                        else state = m.mode + (m.why.isEmpty() ? "" : " - " + m.why)
                                + (m.hasTarget ? " -> " + (int) m.tx + ", " + (int) m.tz : "");
                        String line = Brain.botName(b) + ": " + state;
                        src.sendFeedback(() -> Text.literal(line), false);
                    }
                    return bots.size();
                }));
    }

    public static LiteralArgumentBuilder<ServerCommandSource> patrolCommand() {
        return CommandManager.literal("patrol")
                .then(CommandManager.literal("add").then(CommandManager.argument("kingdom", StringArgumentType.word()).executes(ctx -> {
                    Kingdoms.Kingdom k = Kingdoms.get(StringArgumentType.getString(ctx, "kingdom"));
                    if (k == null) { msg(ctx.getSource(), "No such kingdom. /vexchat kingdom list"); return 0; }
                    Vec3d p = ctx.getSource().getPosition();
                    if (k.patrol == null) k.patrol = new ArrayList<>();
                    k.patrol.add(new double[]{Math.floor(p.x) + 0.5, Math.floor(p.z) + 0.5});
                    Kingdoms.save();
                    msg(ctx.getSource(), "Patrol point " + k.patrol.size() + " added for " + k.name
                            + ". Walk to the next spot on the route and run this again.");
                    return 1;
                })))
                .then(CommandManager.literal("clear").then(CommandManager.argument("kingdom", StringArgumentType.word()).executes(ctx -> {
                    Kingdoms.Kingdom k = Kingdoms.get(StringArgumentType.getString(ctx, "kingdom"));
                    if (k == null) { msg(ctx.getSource(), "No such kingdom."); return 0; }
                    k.patrol = new ArrayList<>();
                    Kingdoms.save();
                    msg(ctx.getSource(), k.name + "'s guards will walk a ring around the kingdom again.");
                    return 1;
                })))
                .then(CommandManager.literal("list").then(CommandManager.argument("kingdom", StringArgumentType.word()).executes(ctx -> {
                    Kingdoms.Kingdom k = Kingdoms.get(StringArgumentType.getString(ctx, "kingdom"));
                    if (k == null) { msg(ctx.getSource(), "No such kingdom."); return 0; }
                    if (k.patrol == null || k.patrol.isEmpty()) { msg(ctx.getSource(), "No custom points: guards walk a ring around " + k.name); return 0; }
                    for (int i = 0; i < k.patrol.size(); i++) {
                        msg(ctx.getSource(), (i + 1) + ": " + (int) k.patrol.get(i)[0] + ", " + (int) k.patrol.get(i)[1]);
                    }
                    return k.patrol.size();
                })));
    }

    private static LiteralArgumentBuilder<ServerCommandSource> dir(String name, double dx, double dz) {
        return CommandManager.literal(name).then(CommandManager.argument("blocks", IntegerArgumentType.integer(1, 1000))
                .executes(ctx -> walkDir(ctx, dx, dz, name)));
    }

    private static int walkDir(com.mojang.brigadier.context.CommandContext<ServerCommandSource> ctx, double dx, double dz, String name)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        int blocks = IntegerArgumentType.getInteger(ctx, "blocks");
        int n = 0;
        for (Entity e : EntityArgumentType.getEntities(ctx, "bots")) {
            if (!(e instanceof LivingEntity bot) || !BotDetector.isBot(bot)) continue;
            order(bot, bot.getX() + dx * blocks, bot.getZ() + dz * blocks);
            if (n == 0) Brain.say(bot, "order_ack", null, true);
            n++;
        }
        msg(ctx.getSource(), n + " bot(s) walking " + blocks + " blocks " + name + ". They'll hold there until /vexchat move free.");
        return n;
    }

    private static int sendBots(ServerCommandSource src, Collection<? extends Entity> list, double x, double z, String where) {
        int n = 0;
        for (Entity e : list) {
            if (!(e instanceof LivingEntity bot) || !BotDetector.isBot(bot)) continue;
            // spread a group out a little so they don't all stand in one block
            double ox = n == 0 ? 0 : (RNG.nextDouble() - 0.5) * Math.min(6, 1 + n);
            double oz = n == 0 ? 0 : (RNG.nextDouble() - 0.5) * Math.min(6, 1 + n);
            order(bot, x + ox, z + oz);
            if (n == 0) Brain.say(bot, "order_ack", null, true);
            n++;
        }
        msg(src, n + " bot(s) walking " + where + ". They'll hold there until /vexchat move free.");
        return n;
    }

    private static int toggle(ServerCommandSource src, boolean on) {
        ChatConfig.get().movementEnabled = on;
        ChatConfig.save();
        msg(src, "Bot walking " + (on ? "ON" : "OFF"));
        return 1;
    }

    private static void msg(ServerCommandSource src, String s) {
        src.sendFeedback(() -> Text.literal(s), false);
    }
}
