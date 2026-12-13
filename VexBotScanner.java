package dev.vexchat;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.entity.Entity;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * VexBot keeps its teams in its own memory (not on the bots), so this looks inside VexBot's classes
 * for team data and builds a "bot name / UUID -> team name" table.
 */
public final class VexBotScanner {
    private static final String[] CLASS_HINTS = {"team", "manager", "data", "registry", "settings", "config", "storage", "state"};
    private static final String[] SKIP_FIELDS = {"target", "enemy", "enemies", "ignore", "whitelist", "blacklist", "kit", "attack", "victim", "ally", "allies", "friend"};
    private static final int MAX_NODES = 30000;

    private static List<Class<?>> classes;
    private static final List<String> classNames = new ArrayList<>();
    private static Map<String, String> members = new HashMap<>(); // lowercase name or uuid -> team
    private static long lastScan = -1000;
    private static int nodes;

    private VexBotScanner() {}

    /** Team of a bot according to VexBot's own data, or null. */
    public static String teamOf(Entity e) {
        refresh(false);
        String t = members.get(e.getUuidAsString().toLowerCase(Locale.ROOT));
        if (t == null) t = members.get(e.getName().getString().toLowerCase(Locale.ROOT));
        return t;
    }

    public static void refresh(boolean force) {
        if (!force && Brain.now() - lastScan < 60) return; // every 3 seconds at most
        lastScan = Brain.now();
        if (classes == null) findClasses();

        Map<String, String> found = new HashMap<>();
        nodes = 0;
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        for (Class<?> c : classes) {
            for (Field f : c.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive() || skip(f.getName())) continue;
                try {
                    f.setAccessible(true);
                    Object v = f.get(null);
                    boolean teamField = c.getName().toLowerCase(Locale.ROOT).contains("team")
                            || f.getName().toLowerCase(Locale.ROOT).contains("team");
                    walk(v, null, 0, teamField, seen, found);
                } catch (Throwable ignored) {
                }
            }
        }
        members = found;
    }

    private static boolean skip(String fieldName) {
        String n = fieldName.toLowerCase(Locale.ROOT);
        for (String s : SKIP_FIELDS) if (n.contains(s)) return true;
        return false;
    }

    private static boolean isVexBot(Class<?> c) {
        return c.getName().toLowerCase(Locale.ROOT).contains("vexbot");
    }

    private static void record(Map<String, String> out, Object member, String team) {
        if (team == null || team.isBlank() || member == null) return;
        if (member instanceof Entity e) {
            out.putIfAbsent(e.getUuidAsString().toLowerCase(Locale.ROOT), team);
            out.putIfAbsent(e.getName().getString().toLowerCase(Locale.ROOT), team);
        } else if (member instanceof UUID u) {
            out.putIfAbsent(u.toString().toLowerCase(Locale.ROOT), team);
        } else if (member instanceof String s && !s.isBlank() && !s.equalsIgnoreCase(team)) {
            out.putIfAbsent(s.toLowerCase(Locale.ROOT), team);
        }
    }

    private static void walk(Object o, String team, int depth, boolean teamContext,
                             IdentityHashMap<Object, Boolean> seen, Map<String, String> out) {
        if (o == null || depth > 7 || ++nodes > MAX_NODES) return;
        Class<?> c = o.getClass();
        if (o instanceof Entity || o instanceof UUID || o instanceof String) {
            record(out, o, team);
            return;
        }
        if (c.isPrimitive() || o instanceof Number || o instanceof Boolean || o instanceof Enum<?>) return;
        if (seen.put(o, Boolean.TRUE) != null) return;

        if (o instanceof Optional<?> opt) {
            opt.ifPresent(v -> walk(v, team, depth + 1, teamContext, seen, out));
        } else if (o instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                Object k = e.getKey(), v = e.getValue();
                if (teamContext && v instanceof String vs && (k instanceof String || k instanceof UUID)) {
                    record(out, k, vs); // e.g. botName -> teamName
                    continue;
                }
                String nextTeam = team;
                if (teamContext && k instanceof String ks && v != null && !(v instanceof String)) nextTeam = ks; // teamName -> team data
                if (k instanceof Entity || k instanceof UUID) record(out, k, team);
                walk(v, nextTeam, depth + 1, teamContext, seen, out);
            }
        } else if (o instanceof Collection<?> col) {
            for (Object v : col) walk(v, team, depth + 1, teamContext, seen, out);
        } else if (c.isArray()) {
            if (c.getComponentType().isPrimitive()) return;
            int n = Math.min(Array.getLength(o), 5000);
            for (int i = 0; i < n; i++) walk(Array.get(o, i), team, depth + 1, teamContext, seen, out);
        } else if (isVexBot(c)) {
            String myTeam = team;
            boolean teamLike = c.getName().toLowerCase(Locale.ROOT).contains("team");
            List<Field> fields = instanceFields(c);
            if (teamLike) {
                String n = stringField(o, fields, "name", "teamname", "id", "displayname", "key");
                if (n != null) myTeam = n;
            } else {
                // A per-bot record with a "team" field, e.g. BotData { String name; String team; }
                for (Field f : fields) {
                    if (!f.getName().toLowerCase(Locale.ROOT).contains("team")) continue;
                    try {
                        Object tv = f.get(o);
                        String tn = tv instanceof String s ? s : nameOf(tv, instanceFieldsSafe(tv));
                        if (tn != null) {
                            for (Field g : fields) {
                                if (g == f) continue;
                                Object gv = g.get(o);
                                String gn = g.getName().toLowerCase(Locale.ROOT);
                                if (gv instanceof UUID || gv instanceof Entity
                                        || (gv instanceof String && (gn.contains("name") || gn.contains("uuid") || gn.contains("id")))) {
                                    record(out, gv, tn);
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            boolean ctx = teamContext || teamLike;
            for (Field f : fields) {
                if (f.getType().isPrimitive() || skip(f.getName())) continue;
                try {
                    walk(f.get(o), myTeam, depth + 1, ctx || f.getName().toLowerCase(Locale.ROOT).contains("team"), seen, out);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static List<Field> instanceFieldsSafe(Object o) {
        return o == null ? List.of() : instanceFields(o.getClass());
    }

    private static String nameOf(Object o, List<Field> fields) {
        return o == null ? null : stringField(o, fields, "name", "teamname", "id", "displayname");
    }

    private static final Map<Class<?>, List<Field>> FIELD_CACHE = new HashMap<>();

    private static List<Field> instanceFields(Class<?> start) {
        return FIELD_CACHE.computeIfAbsent(start, s -> {
            List<Field> out = new ArrayList<>();
            for (Class<?> c = s; c != null && c != Object.class && isVexBot(c); c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    try {
                        f.setAccessible(true);
                        out.add(f);
                    } catch (Throwable ignored) {
                    }
                }
            }
            return out;
        });
    }

    private static String stringField(Object o, List<Field> fields, String... names) {
        for (String want : names) {
            for (Field f : fields) {
                if (!f.getName().equalsIgnoreCase(want) || f.getType() != String.class) continue;
                try {
                    String s = (String) f.get(o);
                    if (s != null && !s.isBlank()) return s;
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }

    /** Finds VexBot's classes whose names suggest they hold teams or bot data. */
    private static void findClasses() {
        classes = new ArrayList<>();
        classNames.clear();
        for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
            String id = mod.getMetadata().getId().toLowerCase(Locale.ROOT);
            String name = mod.getMetadata().getName().toLowerCase(Locale.ROOT);
            if (!id.contains("vexbot") && !name.contains("vexbot") && !name.contains("vex bot")) continue;
            for (Path root : mod.getRootPaths()) {
                try (Stream<Path> files = Files.walk(root)) {
                    files.filter(p -> p.toString().endsWith(".class")).forEach(p -> {
                        String cn = root.relativize(p).toString().replace('\\', '/');
                        cn = cn.substring(0, cn.length() - 6).replace('/', '.');
                        String lower = cn.toLowerCase(Locale.ROOT);
                        if (cn.contains("$$") || cn.startsWith("META-INF")) return;
                        boolean hint = false;
                        for (String h : CLASS_HINTS) if (lower.substring(lower.lastIndexOf('.') + 1).contains(h)) hint = true;
                        if (!hint) return;
                        if (lower.contains("mixin") || lower.contains("client") || lower.contains("screen") || lower.contains("gui")) return;
                        try {
                            classes.add(Class.forName(cn, true, VexBotScanner.class.getClassLoader()));
                            classNames.add(cn);
                        } catch (Throwable ignored) {
                        }
                    });
                } catch (Throwable e) {
                    VexChat.LOGGER.warn("Couldn't scan VexBot classes", e);
                }
            }
        }
        VexChat.LOGGER.info("VexBot Chatter: scanning {} VexBot classes for team data", classes.size());
    }

    /** Text for /vexchat vexbotscan. */
    public static List<String> report() {
        classes = null;
        refresh(true);
        List<String> lines = new ArrayList<>();
        lines.add("Scanned " + classNames.size() + " VexBot classes, found " + members.size() + " team entries.");
        Map<String, List<String>> byTeam = new HashMap<>();
        for (Map.Entry<String, String> e : members.entrySet()) {
            if (e.getKey().length() == 36 && e.getKey().chars().filter(ch -> ch == '-').count() == 4) continue; // skip UUIDs
            byTeam.computeIfAbsent(e.getValue(), k -> new ArrayList<>()).add(e.getKey());
        }
        for (Map.Entry<String, List<String>> e : byTeam.entrySet()) {
            List<String> l = e.getValue();
            lines.add("Team '" + e.getKey() + "': " + String.join(", ", l.subList(0, Math.min(8, l.size()))) + (l.size() > 8 ? " +" + (l.size() - 8) + " more" : ""));
        }
        if (members.isEmpty()) {
            lines.add("Nothing found. Classes looked at:");
            for (Class<?> c : classes) {
                if (!c.getName().toLowerCase(Locale.ROOT).contains("team")) continue;
                StringBuilder sb = new StringBuilder(" - " + c.getName() + ": ");
                for (Field f : c.getDeclaredFields()) sb.append(f.getName()).append("(").append(f.getType().getSimpleName()).append(") ");
                lines.add(sb.toString());
            }
            lines.add("Use /vexchat kingdom spawnmode instead, and send this to whoever made the mod.");
        }
        for (String l : lines) VexChat.LOGGER.info("[vexbotscan] {}", l);
        return lines;
    }
}
