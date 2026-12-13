package dev.vexchat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.command.CommandSource;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Routes you record by walking. Bots assigned to a route walk along it
 * (looping if it ends where it started, otherwise back and forth).
 */
public final class Routes {
    public static final String ROUTE_TAG = "vexchat_route:";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("vexchat_routes.json");

    /** name (lowercase) -> points [x, y, z] */
    private static Map<String, List<double[]>> routes = new LinkedHashMap<>();

    private static final class Rec {
        String name;
        List<double[]> pts = new ArrayList<>();
        double dirX, dirZ;
    }

    private static final Map<UUID, Rec> RECORDING = new HashMap<>();

    private Routes() {}

    // ------------------------------------------------------------------ storage

    public static void load() {
        Map<String, List<double[]>> m = new LinkedHashMap<>();
        try {
            if (Files.exists(FILE)) {
                try (Reader r = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
                    Map<String, List<double[]>> read = GSON.fromJson(r, new TypeToken<LinkedHashMap<String, List<double[]>>>() {}.getType());
                    if (read != null) m.putAll(read);
                }
            }
        } catch (Exception e) {
            VexChat.LOGGER.error("Couldn't read vexchat_routes.json", e);
        }
        routes = m;
    }

    public static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            try (Writer w = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(routes, w);
            }
        } catch (Exception e) {
            VexChat.LOGGER.error("Couldn't save vexchat_routes.json", e);
        }
    }

    public static List<double[]> get(String name) {
        return name == null ? null : routes.get(name.toLowerCase(Locale.ROOT));
    }

    /** The route a bot is assigned to, or null. */
    public static String routeOf(Entity bot) {
        for (String t : bot.getCommandTags()) if (t.startsWith(ROUTE_TAG)) return t.substring(ROUTE_TAG.length());
        return null;
    }

    /** Ends near where it started = walk it in a loop; otherwise walk there and back. */
    public static boolean isLoop(List<double[]> pts) {
        if (pts.size() < 3) return false;
        double[] a = pts.get(0), b = pts.get(pts.size() - 1);
        double dx = a[0] - b[0], dz = a[2] - b[2];
        return dx * dx + dz * dz < 8 * 8;
    }

    // ------------------------------------------------------------------ recording

    /** Every tick: drop points behind players who are recording. */
    public static void tick(MinecraftServer server) {
        if (RECORDING.isEmpty()) return;
        for (ServerWorld w : server.getWorlds()) {
            for (ServerPlayerEntity p : w.getPlayers()) {
                Rec r = RECORDING.get(p.getUuid());
                if (r == null) continue;
                if (r.pts.isEmpty()) { add(r, p, w); continue; }
                double[] last = r.pts.get(r.pts.size() - 1);
                double dx = p.getX() - last[0], dz = p.getZ() - last[2];
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d < 1.5) continue;
                double nx = dx / d, nz = dz / d;
                boolean turned = r.dirX * nx + r.dirZ * nz < 0.9; // about 25 degrees
                if (d >= 4 || (turned && d >= 1.5)) {
                    r.dirX = nx;
                    r.dirZ = nz;
                    add(r, p, w);
                    if (r.pts.size() % 10 == 0) {
                        p.sendMessage(Text.literal("Recording " + r.name + ": " + r.pts.size() + " points").formatted(Formatting.AQUA), true);
                    }
                }
            }
        }
    }

    private static void add(Rec r, ServerPlayerEntity p, ServerWorld w) {
        r.pts.add(new double[]{p.getX(), p.getY(), p.getZ()});
        w.spawnParticles(ParticleTypes.HAPPY_VILLAGER, p.getX(), p.getY() + 0.2, p.getZ(), 3, 0.2, 0.1, 0.2, 0);
    }

    // ------------------------------------------------------------------ commands

    private static final SuggestionProvider<ServerCommandSource> NAMES = (ctx, b) -> CommandSource.suggestMatching(routes.keySet(), b);

    public static LiteralArgumentBuilder<ServerCommandSource> command() {
        return CommandManager.literal("roads")
                .then(CommandManager.literal("record").then(CommandManager.argument("name", StringArgumentType.word()).executes(ctx -> {
                    ServerPlayerEntity p = ctx.getSource().getPlayer();
                    if (p == null) return 0;
                    Rec r = new Rec();
                    r.name = StringArgumentType.getString(ctx, "name").toLowerCase(Locale.ROOT);
                    RECORDING.put(p.getUuid(), r);
                    msg(ctx.getSource(), "Recording route '" + r.name + "'. Walk along the road (any blocks, any shape), then run /vexchat roads stop."
                            + " End where you started to make it a loop.");
                    return 1;
                })))
                .then(CommandManager.literal("stop").executes(ctx -> {
                    ServerPlayerEntity p = ctx.getSource().getPlayer();
                    if (p == null) return 0;
                    Rec r = RECORDING.remove(p.getUuid());
                    if (r == null) { msg(ctx.getSource(), "You're not recording a route."); return 0; }
                    r.pts.add(new double[]{p.getX(), p.getY(), p.getZ()});
                    if (r.pts.size() < 2) { msg(ctx.getSource(), "Too short. Walk further before stopping."); return 0; }
                    routes.put(r.name, r.pts);
                    save();
                    msg(ctx.getSource(), "Saved route '" + r.name + "' with " + r.pts.size() + " points ("
                            + (isLoop(r.pts) ? "loop" : "there and back") + "). Give it to bots: /vexchat roads assign " + r.name + " <bots>");
                    return 1;
                }))
                .then(CommandManager.literal("assign").then(CommandManager.argument("name", StringArgumentType.word()).suggests(NAMES)
                        .then(CommandManager.argument("bots", EntityArgumentType.entities()).executes(ctx -> {
                            String name = StringArgumentType.getString(ctx, "name").toLowerCase(Locale.ROOT);
                            if (!routes.containsKey(name)) { msg(ctx.getSource(), "No route called " + name + ". /vexchat roads list"); return 0; }
                            int n = 0;
                            for (Entity e : EntityArgumentType.getEntities(ctx, "bots")) {
                                if (!(e instanceof LivingEntity) || !BotDetector.isBot(e)) continue;
                                clearTag(e);
                                e.addCommandTag(ROUTE_TAG + name);
                                e.removeCommandTag(Movement.STAY_TAG);
                                Movement.restart(e);
                                n++;
                            }
                            msg(ctx.getSource(), n + " bot(s) now walk route '" + name + "'.");
                            return n;
                        }))))
                .then(CommandManager.literal("unassign").then(CommandManager.argument("bots", EntityArgumentType.entities()).executes(ctx -> {
                    Collection<? extends Entity> list = EntityArgumentType.getEntities(ctx, "bots");
                    for (Entity e : list) { clearTag(e); Movement.restart(e); }
                    msg(ctx.getSource(), list.size() + " bot(s) taken off their route.");
                    return list.size();
                })))
                .then(CommandManager.literal("show").then(CommandManager.argument("name", StringArgumentType.word()).suggests(NAMES).executes(ctx -> {
                    List<double[]> pts = get(StringArgumentType.getString(ctx, "name"));
                    if (pts == null) { msg(ctx.getSource(), "No such route."); return 0; }
                    ServerWorld w = ctx.getSource().getWorld();
                    for (double[] pt : pts) w.spawnParticles(ParticleTypes.END_ROD, pt[0], pt[1] + 0.5, pt[2], 4, 0.1, 0.3, 0.1, 0);
                    msg(ctx.getSource(), "Showing " + pts.size() + " points with sparkles.");
                    return pts.size();
                })))
                .then(CommandManager.literal("delete").then(CommandManager.argument("name", StringArgumentType.word()).suggests(NAMES).executes(ctx -> {
                    String name = StringArgumentType.getString(ctx, "name").toLowerCase(Locale.ROOT);
                    if (routes.remove(name) == null) { msg(ctx.getSource(), "No such route."); return 0; }
                    save();
                    msg(ctx.getSource(), "Deleted route '" + name + "'. Bots on it go back to normal.");
                    return 1;
                })))
                .then(CommandManager.literal("list").executes(ctx -> {
                    if (routes.isEmpty()) msg(ctx.getSource(), "No routes yet. /vexchat roads record <name>");
                    for (Map.Entry<String, List<double[]>> e : routes.entrySet()) {
                        double[] s = e.getValue().get(0);
                        msg(ctx.getSource(), e.getKey() + ": " + e.getValue().size() + " points, "
                                + (isLoop(e.getValue()) ? "loop" : "there and back") + ", starts at " + (int) s[0] + ", " + (int) s[2]);
                    }
                    return routes.size();
                }));
    }

    private static void clearTag(Entity e) {
        for (String t : new ArrayList<>(e.getCommandTags())) if (t.startsWith(ROUTE_TAG)) e.removeCommandTag(t);
    }

    private static void msg(ServerCommandSource src, String s) {
        src.sendFeedback(() -> Text.literal(s), false);
    }
}
