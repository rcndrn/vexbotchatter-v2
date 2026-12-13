package dev.vexchat;

import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Secret missions: sneak to a target spot while invisible without getting spotted. */
public final class Missions {
    public static final double REACH = 3.0;
    private static Vec3d target;
    private static String targetDim;
    private static final Map<UUID, Long> ACTIVE = new HashMap<>();

    private Missions() {}

    public static void reset() {
        ACTIVE.clear();
    }

    public static boolean hasTarget() {
        return target != null;
    }

    public static void setTarget(ServerWorld world, Vec3d pos) {
        target = pos;
        targetDim = Kingdoms.dimId(world);
    }

    public static boolean isActive(ServerPlayerEntity p) {
        return ACTIVE.containsKey(p.getUuid());
    }

    public static void start(ServerPlayerEntity p, int seconds) {
        ACTIVE.put(p.getUuid(), Brain.now());
        // Invisibility without particles (particles would give you away)
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.INVISIBILITY, seconds * 20, 0, false, false));
        title(p, Text.literal("SECRET MISSION").formatted(Formatting.DARK_PURPLE, Formatting.BOLD),
                Text.literal("Reach the target without being spotted").formatted(Formatting.GRAY));
        p.sendMessage(Text.literal("Tip: take your armour off and sneak. Floating armour gets noticed!")
                .formatted(Formatting.GRAY, Formatting.ITALIC), false);
    }

    public static long ticksSinceStart(ServerPlayerEntity p) {
        Long t = ACTIVE.get(p.getUuid());
        return t == null ? 0 : Brain.now() - t;
    }

    public static void stop(ServerPlayerEntity p) {
        ACTIVE.remove(p.getUuid());
    }

    /** Called every half second: did the player reach the target? */
    public static void check(ServerWorld world, ServerPlayerEntity p) {
        if (!isActive(p) || target == null) return;
        if (!Kingdoms.dimId(world).equals(targetDim)) return;
        if (p.squaredDistanceTo(target.x, target.y, target.z) <= REACH * REACH) {
            long seconds = (Brain.now() - ACTIVE.remove(p.getUuid())) / 20;
            title(p, Text.literal("MISSION COMPLETE").formatted(Formatting.GREEN, Formatting.BOLD),
                    Text.literal("Nobody saw a thing. Time: " + seconds + "s").formatted(Formatting.GRAY));
            Brain.announce(Text.literal("✔ " + p.getName().getString() + " completed a secret mission in " + seconds + "s")
                    .formatted(Formatting.GREEN));
        }
    }

    public static void fail(ServerPlayerEntity p, String reason) {
        if (ACTIVE.remove(p.getUuid()) == null) return;
        title(p, Text.literal("MISSION FAILED").formatted(Formatting.RED, Formatting.BOLD),
                Text.literal(reason).formatted(Formatting.GRAY));
        Brain.announce(Text.literal("✖ " + p.getName().getString() + " was caught on a secret mission!")
                .formatted(Formatting.RED));
    }

    /** "Target: 42m" for the action bar, or null if not on a mission. */
    public static Text hud(ServerWorld world, ServerPlayerEntity p) {
        if (!isActive(p) || target == null) return null;
        if (!Kingdoms.dimId(world).equals(targetDim)) {
            return Text.literal("Target: other dimension").formatted(Formatting.LIGHT_PURPLE);
        }
        int dist = (int) Math.sqrt(p.squaredDistanceTo(target.x, target.y, target.z));
        return Text.literal("Target: " + dist + "m").formatted(Formatting.LIGHT_PURPLE);
    }

    private static void title(ServerPlayerEntity p, Text title, Text subtitle) {
        p.networkHandler.sendPacket(new TitleFadeS2CPacket(10, 60, 20));
        p.networkHandler.sendPacket(new SubtitleS2CPacket(subtitle));
        p.networkHandler.sendPacket(new TitleS2CPacket(title));
    }
}
