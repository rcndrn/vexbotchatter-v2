package dev.vexchat;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Watches what each real player is doing and makes nearby bots comment on it. */
public final class Brain {
    private static final Random RNG = new Random();
    private static final int CHECK_EVERY = 10; // ticks (0.5s)
    private static final int RAID_CHECK_EVERY = 40; // ticks (2s)
    private static final long RAID_ANNOUNCE_COOLDOWN = 20L * 120; // 2 minutes

    static MinecraftServer server;
    private static long tick = 0;

    private static final Map<UUID, PlayerState> STATES = new HashMap<>();
    private static final Map<UUID, Long> BOT_LAST_SPOKE = new HashMap<>();
    private static final Map<String, Long> CATEGORY_LAST = new HashMap<>();
    private static final Map<String, String> LAST_LINE = new HashMap<>();
    private static final Map<String, Long> RAID_LAST = new HashMap<>();
    private static final List<Pending> PENDING = new ArrayList<>();

    private Brain() {}

    private static final class PlayerState {
        double x, y, z;
        int stillTicks;
        String territory = null; // kingdom key the player is standing in
        Set<String> active = new HashSet<>();
        Set<UUID> seenBots = new HashSet<>();
    }

    private static final class Pending {
        final Text message;
        int ticksLeft;

        Pending(Text message, int ticksLeft) {
            this.message = message;
            this.ticksLeft = ticksLeft;
        }
    }

    public static void reset() {
        STATES.clear();
        BOT_LAST_SPOKE.clear();
        CATEGORY_LAST.clear();
        LAST_LINE.clear();
        RAID_LAST.clear();
        PENDING.clear();
        Stealth.reset();
        Missions.reset();
        Movement.reset();
    }

    public static long now() {
        return tick;
    }

    public static void queue(Text message, int delayTicks) {
        PENDING.add(new Pending(message, delayTicks));
    }

    /** Is this bot in the middle of a conversation? */
    public static boolean busy(Entity bot) {
        Long last = BOT_LAST_SPOKE.get(bot.getUuid());
        return last != null && last > tick;
    }

    public static void markBusy(Entity bot, long untilTick) {
        BOT_LAST_SPOKE.put(bot.getUuid(), untilTick);
    }

    // ------------------------------------------------------------------ ticking

    public static void tick(MinecraftServer s) {
        server = s;
        tick++;

        // Send queued lines (bots "type" for a moment before talking).
        Iterator<Pending> it = PENDING.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            if (--p.ticksLeft <= 0) {
                s.getPlayerManager().broadcast(p.message, false);
                it.remove();
            }
        }

        if (!ChatConfig.get().enabled) return;

        if (tick % RAID_CHECK_EVERY == 0) {
            TeamSync.sync(s);
            checkRaids(s);
            // Bots chatting with each other near players
            for (ServerWorld world : s.getWorlds()) {
                for (ServerPlayerEntity player : world.getPlayers()) {
                    if (BotDetector.isBot(player) || Stealth.isSneaky(player)) continue;
                    Conversations.maybeRandom(botsNear(world, player), player);
                }
            }
        }
        if (tick % CHECK_EVERY != 0) return;

        Set<UUID> online = new HashSet<>();
        for (ServerWorld world : s.getWorlds()) {
            for (ServerPlayerEntity player : world.getPlayers()) {
                if (BotDetector.isBot(player)) continue;
                online.add(player.getUuid());
                watch(world, player);
            }
        }
        STATES.keySet().retainAll(online);
    }

    private static void watch(ServerWorld world, ServerPlayerEntity player) {
        ChatConfig cfg = ChatConfig.get();
        PlayerState st = STATES.computeIfAbsent(player.getUuid(), u -> {
            PlayerState n = new PlayerState();
            n.x = player.getX();
            n.y = player.getY();
            n.z = player.getZ();
            return n;
        });

        // Movement / AFK tracking
        double dx = player.getX() - st.x, dy = player.getY() - st.y, dz = player.getZ() - st.z;
        if (dx * dx + dy * dy + dz * dz < 0.01) st.stillTicks += CHECK_EVERY;
        else st.stillTicks = 0;
        st.x = player.getX();
        st.y = player.getY();
        st.z = player.getZ();

        // Territory tracking ("Now entering ..." on the action bar)
        Kingdoms.Kingdom land = Kingdoms.at(world, player.getX(), player.getZ());
        String landKey = land == null ? null : Kingdoms.key(land.name);
        boolean enteredLand = false;
        if (!java.util.Objects.equals(landKey, st.territory)) {
            if (land != null) {
                player.sendMessage(Text.literal("Now entering ").formatted(Formatting.GRAY)
                        .append(Text.literal(land.name).formatted(land.formatting(), Formatting.BOLD)), true);
                enteredLand = true;
            } else {
                Kingdoms.Kingdom old = Kingdoms.get(st.territory);
                if (old != null) {
                    player.sendMessage(Text.literal("Leaving ").formatted(Formatting.GRAY)
                            .append(Text.literal(old.name).formatted(old.formatting())), true);
                }
            }
            st.territory = landKey;
        }

        // Work out everything the player is doing right now (in priority order).
        Map<String, Boolean> now = new LinkedHashMap<>();
        String main = itemId(player.getMainHandStack());
        String off = itemId(player.getOffHandStack());
        boolean using = player.isUsingItem();
        ItemStack activeStack = player.getActiveItem();
        String active = using ? itemId(activeStack) : "";
        boolean inLava = player.isInLava();

        now.put("afk", st.stillTicks >= cfg.afkSeconds * 20);
        now.put("in_lava", inLava);
        now.put("low_health", player.getHealth() <= 6.0f);
        now.put("mace_falling", main.equals("mace") && player.getVelocity().y < -0.7);
        now.put("eating_gapple", using && active.contains("golden_apple"));
        now.put("drinking_potion", using && active.contains("potion"));
        now.put("eating", using && !active.contains("golden_apple") && activeStack.contains(DataComponentTypes.FOOD));
        now.put("drawing_bow", using && active.equals("bow"));
        now.put("shield", player.isBlocking());
        now.put("on_fire", player.isOnFire() && !inLava);
        now.put("crystal", main.equals("end_crystal") || off.equals("end_crystal"));
        now.put("anchor", main.equals("respawn_anchor"));
        now.put("totem", off.equals("totem_of_undying"));
        now.put("crossbow", main.equals("crossbow"));
        now.put("pull_sword", main.endsWith("_sword"));
        now.put("pull_axe", main.endsWith("_axe"));
        now.put("nether", world.getRegistryKey() == World.NETHER);
        now.put("end", world.getRegistryKey() == World.END);
        now.put("in_water", player.isTouchingWater() && !player.hasVehicle());
        now.put("sneaking", player.isSneaking());
        now.put("sprinting", player.isSprinting());

        // Only things that just STARTED happening count (so they don't spam).
        List<String> started = new ArrayList<>();
        boolean cameBackFromAfk = false;
        for (Map.Entry<String, Boolean> e : now.entrySet()) {
            boolean wasActive = st.active.contains(e.getKey());
            if (e.getValue() && !wasActive) {
                started.add(e.getKey());
                st.active.add(e.getKey());
            } else if (!e.getValue() && wasActive) {
                st.active.remove(e.getKey());
                if (e.getKey().equals("afk")) cameBackFromAfk = true;
            }
        }

        Missions.check(world, player);
        List<LivingEntity> bots = botsNear(world, player);
        // Invisible? Bots can't see you, only hear you.
        if (Stealth.update(world, player, bots)) return;
        if (bots.isEmpty()) return;

        // Kingdom guards and attackers get first say.
        if (kingdomTalk(player, land, enteredLand, bots, st)) return;

        // New bot showed up near this player -> greeting
        for (LivingEntity bot : bots) {
            if (st.seenBots.add(bot.getUuid())) {
                say(bot, "greet", player, false);
                return;
            }
        }

        if (cameBackFromAfk && say(bots.get(0), "back_from_afk", player, false)) return;

        for (String cat : started) {
            // pick a random nearby bot (nearest one more often) to comment
            LivingEntity speaker = RNG.nextInt(3) == 0 ? bots.get(RNG.nextInt(bots.size())) : bots.get(0);
            if (say(speaker, cat, player, false)) return;
        }

        if (RNG.nextDouble() < cfg.ambientChance) {
            say(bots.get(RNG.nextInt(bots.size())), "ambient", player, false);
        }
    }

    /** Guard / attacker reactions to a real player. Returns true if someone spoke. */
    private static boolean kingdomTalk(ServerPlayerEntity player, Kingdoms.Kingdom land, boolean enteredLand,
                                       List<LivingEntity> bots, PlayerState st) {
        Kingdoms.Kingdom playerKingdom = Kingdoms.ofPlayer(player);

        for (LivingEntity bot : bots) {
            Kingdoms.Kingdom home = Kingdoms.ofBot(bot);
            String role = Kingdoms.roleOf(bot);
            if (home == null || role == null) continue;

            boolean citizen = home == playerKingdom;
            boolean enemy = home.atWarWith(playerKingdom)
                    || (playerKingdom != null && playerKingdom.atWarWith(home));
            boolean onHomeLand = land == home;
            boolean ruler = citizen && Kingdoms.isRuler(player);

            if (Kingdoms.KING.equals(role)) {
                boolean firstSight = st.seenBots.add(bot.getUuid());
                if (enteredLand && onHomeLand && !citizen) return say(bot, enemy ? "enemy_spotted" : "trespass", player, true);
                if (firstSight && ruler) return say(bot, "ruler", player, true);
                if (firstSight && citizen) return say(bot, "citizen", player, true);
                if (firstSight && enemy) return say(bot, "enemy", player, true);
                if (firstSight) return say(bot, "stranger", player, true);
                if (onHomeLand && enemy && RNG.nextFloat() < 0.08f && say(bot, "enemy_spotted", player, false)) return true;
                if (onHomeLand && !citizen && RNG.nextFloat() < 0.05f && say(bot, "warn", player, false)) return true;
                if (citizen && RNG.nextDouble() < ChatConfig.get().ambientChance * 2
                        && say(bot, "citizen_chat", player, false)) return true;
            } else if (Kingdoms.GUARD.equals(role)) {
                if (enteredLand && onHomeLand) {
                    if (ruler) return say(bot, "welcome_ruler", player, true);
                    if (citizen) return say(bot, "welcome_citizen", player, false);
                    if (enemy) return say(bot, "enemy_spotted", player, true);
                    return say(bot, "trespass", player, true);
                }
                if (onHomeLand && enemy && RNG.nextFloat() < 0.15f && say(bot, "enemy_spotted", player, false)) return true;
                if (onHomeLand && !citizen && RNG.nextFloat() < 0.08f && say(bot, "warn", player, false)) return true;
                if (citizen && RNG.nextDouble() < ChatConfig.get().ambientChance * 2
                        && say(bot, ruler ? "ruler_chat" : "citizen_chat", player, false)) return true;
            } else if (Kingdoms.ATTACKER.equals(role)) {
                boolean firstSight = st.seenBots.add(bot.getUuid());
                if (ruler && firstSight && say(bot, "ruler_ally", player, true)) return true;
                if (citizen && (firstSight || RNG.nextDouble() < ChatConfig.get().ambientChance * 2)
                        && say(bot, "ally", player, firstSight)) return true;
                if (enemy && (firstSight || RNG.nextFloat() < 0.06f) && say(bot, "threat", player, firstSight)) return true;
                if (firstSight && !citizen && !enemy && say(bot, "greet", player, false)) return true;
            }
        }
        return false;
    }

    /** Attackers standing on another kingdom's land = a raid. Announce it and alarm that kingdom's guards. */
    private static void checkRaids(MinecraftServer s) {
        for (ServerWorld world : s.getWorlds()) {
            for (Entity e : world.iterateEntities()) {
                if (!(e instanceof LivingEntity bot) || !BotDetector.isBot(bot)) continue;
                if (!Kingdoms.ATTACKER.equals(Kingdoms.roleOf(bot))) continue;
                Kingdoms.Kingdom home = Kingdoms.ofBot(bot);
                if (home == null) continue;
                Kingdoms.Kingdom target = Kingdoms.at(world, bot.getX(), bot.getZ());
                if (target == null || target == home) continue;

                String key = Kingdoms.key(home.name) + ">" + Kingdoms.key(target.name);
                Long last = RAID_LAST.get(key);
                if (last == null || tick - last > RAID_ANNOUNCE_COOLDOWN) {
                    RAID_LAST.put(key, tick);
                    announce(Text.literal("⚔ ").formatted(Formatting.RED)
                            .append(Text.literal(home.name).formatted(home.formatting(), Formatting.BOLD))
                            .append(Text.literal(" is raiding ").formatted(Formatting.RED))
                            .append(Text.literal(target.name).formatted(target.formatting(), Formatting.BOLD))
                            .append(Text.literal("! ⚔").formatted(Formatting.RED)));
                    sayAbout(bot, "raid", null, target.name, true);
                    // Guards of the attacked kingdom raise the alarm
                    for (LivingEntity guard : botsNear(world, bot)) {
                        if (Kingdoms.ofBot(guard) == target && Kingdoms.GUARD.equals(Kingdoms.roleOf(guard))) {
                            sayAbout(guard, "raid_alarm", null, home.name, true);
                            break;
                        }
                    }
                    for (LivingEntity king : botsNear(world, bot)) {
                        if (Kingdoms.ofBot(king) == target && Kingdoms.KING.equals(Kingdoms.roleOf(king))) {
                            sayAbout(king, "raid", null, home.name, true);
                            break;
                        }
                    }
                } else if (RNG.nextFloat() < 0.04f) {
                    sayAbout(bot, "raid", null, target.name, false);
                }
            }
        }
    }

    // ------------------------------------------------------------------ helpers

    public static String itemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return "";
        return Registries.ITEM.getId(stack.getItem()).getPath();
    }

    /** Bots near something, nearest first. */
    public static List<LivingEntity> botsNear(ServerWorld world, Entity center) {
        double r = ChatConfig.get().talkRange;
        List<LivingEntity> list = world.getEntitiesByClass(LivingEntity.class,
                center.getBoundingBox().expand(r),
                e -> e != center && BotDetector.isBot(e) && e.squaredDistanceTo(center) <= r * r);
        list.sort(Comparator.comparingDouble(e -> e.squaredDistanceTo(center)));
        return list;
    }

    /** Finds which world an entity is in. */
    public static ServerWorld worldOf(Entity e) {
        if (server == null || e == null) return null;
        for (ServerWorld w : server.getWorlds()) {
            if (w.getEntity(e.getUuid()) == e) return w;
        }
        return null;
    }

    public static LivingEntity nearestBot(Entity center) {
        ServerWorld w = worldOf(center);
        if (w == null) return null;
        List<LivingEntity> bots = botsNear(w, center);
        return bots.isEmpty() ? null : bots.get(0);
    }

    public static String botName(Entity bot) {
        String n = bot.getName().getString();
        return n.isBlank() ? "VexBot" : n;
    }

    /** The nearest guard(s) of a kingdom near an entity say something. */
    public static void guardsReact(Entity center, Kingdoms.Kingdom k, String category, Entity player, int max) {
        ServerWorld w = worldOf(center);
        if (w == null || k == null) return;
        int n = 0;
        for (LivingEntity g : botsNear(w, center)) {
            if (n >= max) break;
            if (Kingdoms.ofBot(g) == k && Kingdoms.GUARD.equals(Kingdoms.roleOf(g)) && say(g, category, player, true)) n++;
        }
    }

    public static void announce(Text text) {
        if (server != null) server.getPlayerManager().broadcast(text, false);
    }

    public static boolean say(Entity bot, String category, Entity player, boolean force) {
        return sayAbout(bot, category, player, null, force);
    }

    /**
     * Make a bot say a random line from a category.
     * Guards/attackers use "guard_<category>" / "attacker_<category>" if it exists.
     * @param enemyName fills {enemy}; if null it's worked out from the player
     * @param force ignore the per-category cooldown (used for kills, deaths, raids and chat replies)
     * @return true if the bot is going to talk
     */
    public static boolean sayAbout(Entity bot, String category, Entity player, String enemyName, boolean force) {
        ChatConfig cfg = ChatConfig.get();
        if (!cfg.enabled || bot == null) return false;

        Kingdoms.Kingdom home = Kingdoms.ofBot(bot);
        String role = home == null ? null : Kingdoms.roleOf(bot);
        List<String> lines = null;
        if (role != null) lines = cfg.messages.get(role + "_" + category);
        if (lines == null || lines.isEmpty()) lines = cfg.messages.get(category);
        if (lines == null || lines.isEmpty()) return false;

        long botCooldown = (force ? 2L : cfg.botCooldownSeconds) * 20L;
        Long last = BOT_LAST_SPOKE.get(bot.getUuid());
        if (last != null && tick - last < botCooldown) return false;

        String catKey = (player != null ? player.getUuid() : bot.getUuid()) + "|" + category;
        if (!force) {
            Long lastCat = CATEGORY_LAST.get(catKey);
            if (lastCat != null && tick - lastCat < cfg.categoryCooldownSeconds * 20L) return false;
        }

        // Don't repeat the exact same line twice in a row.
        String line = lines.get(RNG.nextInt(lines.size()));
        if (lines.size() > 1 && line.equals(LAST_LINE.get(category))) {
            line = lines.get(RNG.nextInt(lines.size()));
        }
        LAST_LINE.put(category, line);

        line = fill(line, bot, player, enemyName);

        BOT_LAST_SPOKE.put(bot.getUuid(), tick);
        CATEGORY_LAST.put(catKey, tick);
        PENDING.add(new Pending(format(bot, line), 8 + RNG.nextInt(25)));
        return true;
    }

    /** Fills {bot} {player} {item} {kingdom} {enemy}. */
    public static String fill(String line, Entity bot, Entity player, String enemyName) {
        Kingdoms.Kingdom home = Kingdoms.ofBot(bot);
        if (enemyName == null) {
            Kingdoms.Kingdom pk = player == null ? null : Kingdoms.ofPlayer(player);
            if (pk != null && pk != home) enemyName = pk.name;
            else if (home != null && !home.enemies.isEmpty()) {
                Kingdoms.Kingdom e = Kingdoms.get(home.enemies.get(RNG.nextInt(home.enemies.size())));
                enemyName = e != null ? e.name : "the enemy";
            } else enemyName = "the enemy";
        }

        String name = botName(bot);
        String item = "";
        if (player instanceof LivingEntity le && !le.getMainHandStack().isEmpty()) {
            item = le.getMainHandStack().getName().getString();
        }
        return line.replace("{bot}", name)
                .replace("{player}", player != null ? player.getName().getString() : "someone")
                .replace("{item}", item)
                .replace("{kingdom}", home != null ? home.name : "the kingdom")
                .replace("{enemy}", enemyName);
    }

    public static Text format(Entity bot, String text) {
        Kingdoms.Kingdom home = Kingdoms.ofBot(bot);
        return format(botName(bot), home, home == null ? null : Kingdoms.roleOf(bot), text);
    }

    /** [Kingdom] Guard <Name> message   /   [Kingdom] ⚔ <Name> message */
    private static Text format(String name, Kingdoms.Kingdom home, String role, String text) {
        MutableText msg = Text.empty();
        Formatting nameColor = Formatting.byName(ChatConfig.get().nameColor.toLowerCase(Locale.ROOT));
        if (nameColor == null || !nameColor.isColor()) nameColor = Formatting.AQUA;
        if (home != null) {
            nameColor = home.formatting();
            msg.append(Text.literal("[" + home.name + "] ").formatted(home.formatting(), Formatting.BOLD));
            if (Kingdoms.KING.equals(role)) msg.append(Text.literal("\u2654 King ").formatted(Formatting.GOLD, Formatting.BOLD));
            else if (Kingdoms.GUARD.equals(role)) msg.append(Text.literal("Guard ").formatted(Formatting.GRAY));
            else if (Kingdoms.ATTACKER.equals(role)) msg.append(Text.literal("⚔ ").formatted(Formatting.RED));
        }
        msg.append(Text.literal("<"))
                .append(Text.literal(name).formatted(nameColor))
                .append(Text.literal("> " + text));
        return msg;
    }
}
