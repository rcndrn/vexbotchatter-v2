package dev.vexchat;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Works out whether an entity is a VexBot bot.
 * VexBot is closed-source, so this checks several things:
 *  1. the entity type is from the "vexbot" namespace
 *  2. the entity's class (or a parent class) comes from VexBot
 *  3. for fake players, the connection handler class comes from VexBot
 *  4. the entity has the "vexchat_bot" tag (from /vexchat tag)
 *  5. the entity's name is listed in extraBotNames in the config
 */
public final class BotDetector {
    public static final String TAG = "vexchat_bot";
    private static final Map<Class<?>, Boolean> CLASS_CACHE = new ConcurrentHashMap<>();

    private BotDetector() {}

    public static boolean isBot(Entity e) {
        if (!(e instanceof LivingEntity) || !e.isAlive()) return false;
        if (e.getCommandTags().contains(TAG)) return true;

        Identifier id = Registries.ENTITY_TYPE.getId(e.getType());
        if (id != null && id.getNamespace().toLowerCase(Locale.ROOT).contains("vexbot")) return true;

        if (classLooksLikeVexBot(e.getClass())) return true;

        if (e instanceof ServerPlayerEntity p && p.networkHandler != null
                && classLooksLikeVexBot(p.networkHandler.getClass())) return true;

        String name = e.getName().getString();
        for (String n : ChatConfig.get().extraBotNames) {
            if (n.equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    /** A real person: a player that isn't a bot. */
    public static boolean isRealPlayer(Entity e) {
        return e instanceof ServerPlayerEntity && !isBot(e);
    }

    private static boolean classLooksLikeVexBot(Class<?> start) {
        return CLASS_CACHE.computeIfAbsent(start, c -> {
            for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
                if (k.getName().toLowerCase(Locale.ROOT).contains("vexbot")) return true;
            }
            return false;
        });
    }

    /** Short description used by /vexchat debug. */
    public static String describe(Entity e) {
        Identifier id = Registries.ENTITY_TYPE.getId(e.getType());
        String team = TeamSync.teamOf(e);
        Kingdoms.Kingdom k = Kingdoms.ofBot(e);
        return e.getName().getString() + " | type=" + id + " | class=" + e.getClass().getName()
                + (isBot(e) ? " | BOT" : "")
                + " | team=" + (team == null ? "none" : team)
                + (k != null ? " | " + Kingdoms.roleOf(e) + " of " + k.name : "")
                + (e.getCommandTags().isEmpty() ? "" : " | tags=" + e.getCommandTags());
    }
}
