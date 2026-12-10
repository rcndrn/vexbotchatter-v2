package dev.vexchat;

import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Little back-and-forth dialogues between 2-3 bots. */
public final class Conversations {
    private static final Random RNG = new Random();
    private static long lastRandom = -100000;

    private Conversations() {}

    /** Try a random chat between bots near a player (has its own cooldown). */
    public static void maybeRandom(List<LivingEntity> bots, Entity player) {
        ChatConfig cfg = ChatConfig.get();
        if (bots.size() < 2 || RNG.nextDouble() >= cfg.conversationChance) return;
        if (Brain.now() - lastRandom < cfg.conversationCooldownSeconds * 20L) return;

        // Bots from the same kingdom and role use their own topics most of the time.
        String pool = "random";
        String r0 = Kingdoms.roleOf(bots.get(0));
        if (r0 != null && r0.equals(Kingdoms.roleOf(bots.get(1))) && RNG.nextFloat() < 0.7f) pool = r0 + "_random";

        // A king with his own people around -> royal court talk, king speaks first
        for (LivingEntity b : bots) {
            if (Kingdoms.KING.equals(Kingdoms.roleOf(b)) && !Brain.busy(b) && RNG.nextFloat() < 0.6f) {
                List<LivingEntity> court = new ArrayList<>();
                court.add(b);
                for (LivingEntity o : bots) if (o != b && Kingdoms.ofBot(o) == Kingdoms.ofBot(b)) court.add(o);
                if (court.size() >= 2 && startOrdered(court, "king_court", player)) {
                    lastRandom = Brain.now();
                    return;
                }
            }
        }

        if (start(bots, pool, player) || start(bots, "random", player)) lastRandom = Brain.now();
    }

    /**
     * Start a conversation from a pool (e.g. "stealth_hear").
     * @return false if there aren't enough free bots or no script fits
     */
    public static boolean start(List<LivingEntity> nearby, String pool, Entity player) {
        List<List<String>> scripts = ChatConfig.get().conversations.get(pool);
        if (scripts == null || scripts.isEmpty()) return false;

        List<LivingEntity> free = new ArrayList<>();
        for (LivingEntity b : nearby) if (!Brain.busy(b)) free.add(b);
        if (free.size() < 2) return false;

        // Prefer bots from the same kingdom as the first one, so guards talk to guards.
        LivingEntity first = free.get(RNG.nextInt(free.size()));
        Kingdoms.Kingdom k = Kingdoms.ofBot(first);
        List<LivingEntity> team = new ArrayList<>();
        team.add(first);
        List<LivingEntity> rest = new ArrayList<>(free);
        rest.remove(first);
        Collections.shuffle(rest);
        rest.sort((x, y) -> Boolean.compare(Kingdoms.ofBot(y) == k, Kingdoms.ofBot(x) == k));
        team.addAll(rest);

        for (int attempt = 0; attempt < 6; attempt++) {
            List<String> script = scripts.get(RNG.nextInt(scripts.size()));
            int needed = speakersNeeded(script);
            if (needed > team.size()) continue;
            play(script, team.subList(0, needed), player);
            return true;
        }
        return false;
    }

    /** Like start(), but the first bot in the list is always speaker A. */
    public static boolean startOrdered(List<LivingEntity> team, String pool, Entity player) {
        List<List<String>> scripts = ChatConfig.get().conversations.get(pool);
        if (scripts == null || scripts.isEmpty()) return false;
        List<LivingEntity> free = new ArrayList<>();
        for (LivingEntity b : team) if (!Brain.busy(b)) free.add(b);
        if (free.isEmpty() || free.get(0) != team.get(0)) return false;
        Collections.shuffle(free.subList(1, free.size()));
        for (int attempt = 0; attempt < 6; attempt++) {
            List<String> script = scripts.get(RNG.nextInt(scripts.size()));
            int needed = speakersNeeded(script);
            if (needed > free.size()) continue;
            play(script, free.subList(0, needed), player);
            return true;
        }
        return false;
    }

    private static int speakersNeeded(List<String> script) {
        int max = 1;
        for (String line : script) {
            int who = speakerIndex(line);
            if (who + 1 > max) max = who + 1;
        }
        return max;
    }

    private static int speakerIndex(String line) {
        if (line.length() >= 2 && line.charAt(1) == ':') {
            char c = Character.toUpperCase(line.charAt(0));
            if (c >= 'A' && c <= 'E') return c - 'A';
        }
        return 0;
    }

    private static void play(List<String> script, List<LivingEntity> speakers, Entity player) {
        int delay = 10 + RNG.nextInt(20);
        for (String raw : script) {
            int who = speakerIndex(raw);
            String text = (raw.length() >= 2 && raw.charAt(1) == ':') ? raw.substring(2).trim() : raw;
            LivingEntity bot = speakers.get(who);

            for (int i = 0; i < speakers.size() && i < 5; i++) {
                text = text.replace("{" + (char) ('a' + i) + "}", Brain.botName(speakers.get(i)));
            }
            text = Brain.fill(text, bot, player, null);
            Brain.queue(Brain.format(bot, text), delay);

            // Next line comes after a pause that depends on how long this one is to read.
            delay += 30 + Math.min(40, text.length()) + RNG.nextInt(20);
        }
        for (LivingEntity b : speakers) Brain.markBusy(b, Brain.now() + delay);
    }
}
