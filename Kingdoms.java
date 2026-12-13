package dev.vexchat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Formatting;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Kingdoms (civilisations): territory, citizens, wars, and which bots guard or attack for them. */
public final class Kingdoms {
    public static final String KINGDOM_TAG = "vexchat_kingdom:";
    public static final String ROLE_TAG = "vexchat_role:";
    public static final String GUARD = "guard";
    public static final String ATTACKER = "attacker";
    public static final String KING = "king";

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("vexchat_kingdoms.json");

    public static class Kingdom {
        public String name;
        public String color = "gold";
        public String dimension = "minecraft:overworld";
        public double x, z;
        public int radius = 64;
        /** Player names (lowercase) who are citizens. */
        public List<String> citizens = new ArrayList<>();
        /** Guard patrol points [x, z]. Empty = walk a ring around the kingdom. */
        public List<double[]> patrol = new ArrayList<>();
        /** A real player crowned ruler of this kingdom (lowercase name), or null. */
        public String ruler;
        /** Kingdom names (lowercase) this kingdom is at war with. */
        public List<String> enemies = new ArrayList<>();

        public Formatting formatting() {
            Formatting f = Formatting.byName(color == null ? "" : color.toLowerCase(Locale.ROOT));
            return f != null && f.isColor() ? f : Formatting.GOLD;
        }

        public boolean contains(String dim, double px, double pz) {
            double dx = px - x, dz = pz - z;
            return dimension.equals(dim) && dx * dx + dz * dz <= (double) radius * radius;
        }

        public boolean atWarWith(Kingdom other) {
            return other != null && other != this && enemies.contains(key(other.name));
        }
    }

    private static Map<String, Kingdom> kingdoms = new LinkedHashMap<>();

    private Kingdoms() {}

    public static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    public static Map<String, Kingdom> all() {
        return kingdoms;
    }

    public static Kingdom get(String name) {
        return name == null ? null : kingdoms.get(key(name));
    }

    public static void load() {
        Map<String, Kingdom> m = new LinkedHashMap<>();
        try {
            if (Files.exists(FILE)) {
                try (Reader r = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
                    List<Kingdom> list = GSON.fromJson(r, new TypeToken<List<Kingdom>>() {}.getType());
                    if (list != null) {
                        for (Kingdom k : list) {
                            if (k == null || k.name == null) continue;
                            if (k.citizens == null) k.citizens = new ArrayList<>();
                            if (k.enemies == null) k.enemies = new ArrayList<>();
                            if (k.patrol == null) k.patrol = new ArrayList<>();
                            m.put(key(k.name), k);
                        }
                    }
                }
            }
        } catch (Exception e) {
            VexChat.LOGGER.error("Couldn't read vexchat_kingdoms.json", e);
        }
        kingdoms = m;
    }

    public static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            try (Writer w = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(new ArrayList<>(kingdoms.values()), w);
            }
        } catch (Exception e) {
            VexChat.LOGGER.error("Couldn't save vexchat_kingdoms.json", e);
        }
    }

    public static String dimId(ServerWorld w) {
        return w.getRegistryKey().getValue().toString();
    }

    /** Kingdom whose land this spot is on (smallest territory wins if they overlap). */
    public static Kingdom at(ServerWorld w, double x, double z) {
        String dim = dimId(w);
        Kingdom best = null;
        for (Kingdom k : kingdoms.values()) {
            if (k.contains(dim, x, z) && (best == null || k.radius < best.radius)) best = k;
        }
        return best;
    }

    /** Which kingdom a real player belongs to. */
    public static Kingdom ofPlayer(Entity player) {
        String n = key(player.getName().getString());
        for (Kingdom k : kingdoms.values()) {
            if (k.citizens.contains(n)) return k;
        }
        return null;
    }

    /** Is this real player the crowned ruler of their kingdom? */
    public static boolean isRuler(Entity player) {
        Kingdom k = ofPlayer(player);
        return k != null && k.ruler != null && k.ruler.equalsIgnoreCase(player.getName().getString());
    }

    public static String roleFromName(String s) {
        if (KING.equalsIgnoreCase(s)) return KING;
        if (ATTACKER.equalsIgnoreCase(s)) return ATTACKER;
        return GUARD;
    }

    /** Which kingdom a bot serves (stored as a tag on the bot so it's saved with it). */
    public static Kingdom ofBot(Entity bot) {
        for (String t : bot.getCommandTags()) {
            if (t.startsWith(KINGDOM_TAG)) return kingdoms.get(t.substring(KINGDOM_TAG.length()));
        }
        return null;
    }

    /** "guard", "attacker" or null. */
    public static String roleOf(Entity bot) {
        for (String t : bot.getCommandTags()) {
            if (t.startsWith(ROLE_TAG)) return t.substring(ROLE_TAG.length());
        }
        return null;
    }

    public static void assign(Entity bot, Kingdom k, String role) {
        clear(bot);
        bot.addCommandTag(KINGDOM_TAG + key(k.name));
        bot.addCommandTag(ROLE_TAG + role);
        bot.addCommandTag(BotDetector.TAG);
    }

    public static void clear(Entity bot) {
        for (String t : new ArrayList<>(bot.getCommandTags())) {
            if (t.startsWith(KINGDOM_TAG) || t.startsWith(ROLE_TAG)) bot.removeCommandTag(t);
        }
    }

    public static void setCitizen(Entity player, Kingdom k) {
        String n = key(player.getName().getString());
        for (Kingdom other : kingdoms.values()) other.citizens.remove(n);
        if (k != null) k.citizens.add(n);
        save();
    }
}
