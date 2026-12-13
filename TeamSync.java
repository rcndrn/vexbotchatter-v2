package dev.vexchat;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Links VexBot teams to kingdoms. Every 2 seconds, each bot's team is looked up and,
 * if that team is linked (/vexchat kingdom link), the bot joins the kingdom with the linked role.
 *
 * VexBot is closed source, so the team is found by checking, in order:
 *  1. the vanilla scoreboard team the bot is on
 *  2. tags on the bot that mention "team"
 *  3. any field or getter with "team" in its name inside VexBot's own classes
 */
public final class TeamSync {
    public static final String AUTO_TAG = "vexchat_auto";

    /** Saved in vexchat.json under teamLinks. */
    public static class TeamLink {
        public String kingdom;
        public String role;

        public TeamLink() {}

        public TeamLink(String kingdom, String role) {
            this.kingdom = kingdom;
            this.role = role;
        }
    }

    private static final Map<Class<?>, List<Object>> REFLECT_CACHE = new ConcurrentHashMap<>();

    private TeamSync() {}

    // ---------- Spawn mode: every NEW bot that appears joins a kingdom ----------
    private static String spawnKingdom, spawnRole;
    private static final java.util.Set<java.util.UUID> KNOWN = new java.util.HashSet<>();

    public static String spawnModeInfo() {
        return spawnKingdom == null ? null : spawnRole + "s of " + spawnKingdom;
    }

    public static void setSpawnMode(MinecraftServer server, Kingdoms.Kingdom k, String role) {
        KNOWN.clear();
        for (ServerWorld w : server.getWorlds()) {
            for (Entity e : w.iterateEntities()) if (BotDetector.isBot(e)) KNOWN.add(e.getUuid());
        }
        spawnKingdom = k == null ? null : k.name;
        spawnRole = role;
    }

    public static TeamLink linkFor(String team) {
        if (team == null) return null;
        for (Map.Entry<String, TeamLink> e : ChatConfig.get().teamLinks.entrySet()) {
            if (e.getKey().equalsIgnoreCase(team)) return e.getValue();
        }
        return null;
    }

    /** Runs every 2 seconds. */
    public static void sync(MinecraftServer server) {
        boolean links = !ChatConfig.get().teamLinks.isEmpty();
        if (!links && spawnKingdom == null) return;
        Map<String, Integer> joined = new LinkedHashMap<>(); // "Orion|guard" -> count

        for (ServerWorld world : server.getWorlds()) {
            for (Entity e : world.iterateEntities()) {
                if (!(e instanceof LivingEntity) || !BotDetector.isBot(e)) continue;

                // Spawn mode: brand-new bots join the chosen kingdom
                if (KNOWN.add(e.getUuid()) && spawnKingdom != null && Kingdoms.ofBot(e) == null) {
                    Kingdoms.Kingdom sk = Kingdoms.get(spawnKingdom);
                    if (sk != null) {
                        Kingdoms.assign(e, sk, spawnRole);
                        joined.merge(sk.name + "|" + spawnRole, 1, Integer::sum);
                        continue;
                    }
                }
                if (!links) continue;
                String team = teamOf(e);
                TeamLink link = linkFor(team);
                boolean auto = e.getCommandTags().contains(AUTO_TAG);

                if (link == null) {
                    // Bot left a linked team -> undo the automatic kingdom
                    if (auto) {
                        Kingdoms.clear(e);
                        e.removeCommandTag(AUTO_TAG);
                    }
                    continue;
                }
                Kingdoms.Kingdom k = Kingdoms.get(link.kingdom);
                if (k == null) continue;
                String role = Kingdoms.roleFromName(link.role);
                if (Kingdoms.ofBot(e) == k && role.equals(Kingdoms.roleOf(e))) continue; // already right

                Kingdoms.assign(e, k, role);
                e.addCommandTag(AUTO_TAG);
                joined.merge(k.name + "|" + role, 1, Integer::sum);
            }
        }

        for (Map.Entry<String, Integer> j : joined.entrySet()) {
            String[] parts = j.getKey().split("\\|");
            Kingdoms.Kingdom k = Kingdoms.get(parts[0]);
            if (k == null) continue;
            int n = j.getValue();
            String what = parts[1] + (n == 1 ? "" : "s");
            Brain.announce(Text.literal("+" + n + " " + what + " joined ").formatted(Formatting.GRAY)
                    .append(Text.literal(k.name).formatted(k.formatting(), Formatting.BOLD)));
        }
    }

    /** Best guess at which VexBot team a bot is on, or null. */
    public static String teamOf(Entity e) {
        try {
            var sb = e.getScoreboardTeam();
            if (sb != null) return sb.getName();
        } catch (Throwable ignored) {
        }

        for (String tag : e.getCommandTags()) {
            String t = tag.toLowerCase(Locale.ROOT);
            if (t.startsWith("vexchat")) continue;
            int i = t.indexOf("team");
            if (i < 0) continue;
            String rest = tag.substring(i + 4).replaceFirst("^[:_.\\-=]+", "");
            if (!rest.isBlank()) return rest;
        }

        String r = reflectTeam(e);
        if (r != null) return r;
        return VexBotScanner.teamOf(e);
    }

    private static String reflectTeam(Object obj) {
        List<Object> members = REFLECT_CACHE.computeIfAbsent(obj.getClass(), TeamSync::findTeamMembers);
        for (Object m : members) {
            try {
                Object v = (m instanceof Field f) ? f.get(obj) : ((Method) m).invoke(obj);
                String s = asName(v);
                if (s != null) return s;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** Fields / getters with "team" in the name, only inside VexBot's own classes. */
    private static List<Object> findTeamMembers(Class<?> start) {
        List<Object> out = new ArrayList<>();
        for (Class<?> c = start; c != null && c != Object.class; c = c.getSuperclass()) {
            if (!c.getName().toLowerCase(Locale.ROOT).contains("vexbot")) continue;
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                if (!f.getName().toLowerCase(Locale.ROOT).contains("team")) continue;
                try {
                    f.setAccessible(true);
                    out.add(f);
                } catch (Throwable ignored) {
                }
            }
            for (Method m : c.getDeclaredMethods()) {
                if (Modifier.isStatic(m.getModifiers()) || m.getParameterCount() != 0) continue;
                if (m.getReturnType() == void.class) continue;
                if (!m.getName().toLowerCase(Locale.ROOT).contains("team")) continue;
                try {
                    m.setAccessible(true);
                    out.add(m);
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
    }

    private static String asName(Object v) {
        if (v == null) return null;
        if (v instanceof String s) return s.isBlank() ? null : s;
        if (v instanceof java.util.Optional<?> o) return o.map(TeamSync::asName).orElse(null);
        for (String getter : new String[]{"getName", "name", "getId", "id"}) {
            try {
                Method m = v.getClass().getMethod(getter);
                Object r = m.invoke(v);
                if (r instanceof String s && !s.isBlank()) return s;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }
}
