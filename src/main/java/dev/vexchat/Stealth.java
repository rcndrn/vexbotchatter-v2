package dev.vexchat;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Invisible players: bots can't see you, but they can HEAR you.
 * A suspicion meter fills when you're close, sprinting, wearing armour (it floats!),
 * holding items, mining, eating, hitting them or typing in chat.
 *   25+  "did you hear something?"
 *   60+  bots start searching
 *   100  SPOTTED
 * Sneak and keep your distance to let it drop again.
 */
public final class Stealth {
    private static final Random RNG = new Random();
    private static final Map<UUID, S> STATES = new HashMap<>();

    public static final int HEAR = 25, SEARCH = 60, SPOTTED = 100, CALM = 12;

    private static final class S {
        double suspicion;
        int stage; // 0 calm, 1 heard something, 2 searching, 3 spotted
        boolean wasInvisible, armorWarned, itemWarned, wasEating;

        void reset() {
            suspicion = 0;
            stage = 0;
            armorWarned = itemWarned = wasEating = false;
        }
    }

    private Stealth() {}

    public static void reset() {
        STATES.clear();
    }

    public static boolean isSneaky(ServerPlayerEntity p) {
        return ChatConfig.get().stealthEnabled && p.isInvisible();
    }

    /** Called every half second per real player. Returns true if the player is invisible (normal chatter is skipped). */
    public static boolean update(ServerWorld world, ServerPlayerEntity player, List<LivingEntity> bots) {
        S s = STATES.computeIfAbsent(player.getUuid(), u -> new S());

        if (!isSneaky(player)) {
            if (Missions.isActive(player) && Missions.ticksSinceStart(player) > 40) {
                Missions.fail(player, "Your invisibility ran out!");
            }
            if (s.wasInvisible) {
                s.wasInvisible = false;
                if (s.stage > 0 && !bots.isEmpty()) {
                    talk(bots, "reveal", player);
                    Missions.fail(player, "Your invisibility wore off right in front of them!");
                }
                s.reset();
            }
            return false;
        }
        s.wasInvisible = true;

        if (bots.isEmpty()) {
            s.suspicion = Math.max(0, s.suspicion - 3);
            if (s.stage > 0 && s.suspicion < CALM) s.stage = 0;
            showMeter(world, player, s);
            return true;
        }

        LivingEntity nearest = bots.get(0);
        double d = Math.sqrt(nearest.squaredDistanceTo(player));
        int armor = 0;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            if (!player.getEquippedStack(slot).isEmpty()) armor++;
        }
        boolean holding = !player.getMainHandStack().isEmpty() || !player.getOffHandStack().isEmpty();

        // How much noise / visibility this half-second
        double movement = 0;
        if (d < 16) movement += (16 - d) / 16.0 * 2.5;
        if (player.isSprinting()) movement += 3;
        if (d < 3) movement += 4; // practically bumping into them
        if (player.isSneaking()) movement *= 0.3;
        double gain = movement;
        if (d < 20) gain += armor * 2.0;          // floating armour is easy to spot
        if (d < 12 && holding) gain += 1.0;       // so are floating items

        // Eating is loud
        boolean eating = player.isUsingItem() && player.getActiveItem().contains(DataComponentTypes.FOOD);
        if (eating && !s.wasEating && d < 16) {
            gain += 10;
            Brain.say(nearest, "invisible_eating", player, false);
        }
        s.wasEating = eating;

        if (gain < 0.4) s.suspicion -= 1.5;
        else s.suspicion += gain;
        s.suspicion = Math.max(0, Math.min(120, s.suspicion));

        // Stage changes
        switch (s.stage) {
            case 0 -> {
                if (s.suspicion >= HEAR) {
                    s.stage = 1;
                    if (armor >= 2 && !s.armorWarned) {
                        s.armorWarned = true;
                        Brain.say(nearest, "floating_armor", player, true);
                    } else if (holding && !s.itemWarned && d < 12) {
                        s.itemWarned = true;
                        Brain.say(nearest, "floating_item", player, true);
                    } else {
                        talk(bots, "stealth_hear", player);
                    }
                }
            }
            case 1 -> {
                if (s.suspicion >= SEARCH) {
                    s.stage = 2;
                    talk(bots, "stealth_search", player);
                } else if (s.suspicion < CALM) {
                    s.stage = 0;
                    talk(bots, "stealth_relax", player);
                } else if (RNG.nextFloat() < 0.04f) {
                    Brain.say(bots.get(RNG.nextInt(bots.size())), "stealth_hear", player, false);
                }
            }
            case 2 -> {
                if (s.suspicion >= SPOTTED) {
                    s.stage = 3;
                    talk(bots, "stealth_spotted", player);
                    Missions.fail(player, "The bots spotted you!");
                } else if (s.suspicion < CALM) {
                    s.stage = 0;
                    talk(bots, "stealth_relax", player);
                } else if (RNG.nextFloat() < 0.05f) {
                    Brain.say(bots.get(RNG.nextInt(bots.size())), "stealth_search", player, false);
                }
            }
            default -> {
                if (s.suspicion < 50) {
                    s.stage = 2;
                    s.suspicion = 55;
                    Brain.say(nearest, "stealth_lost", player, true);
                }
            }
        }

        showMeter(world, player, s);
        return true;
    }

    /** A sudden noise (mining, hitting, chatting) from an invisible player. */
    public static void noise(ServerPlayerEntity player, double amount) {
        if (!isSneaky(player)) return;
        S s = STATES.computeIfAbsent(player.getUuid(), u -> new S());
        s.suspicion = Math.min(120, s.suspicion + amount);
    }

    /** Two or more bots -> a little conversation; one bot -> a single line. */
    public static void talk(List<LivingEntity> bots, String pool, ServerPlayerEntity player) {
        if (bots.size() >= 2 && Conversations.start(bots, pool, player)) return;
        Brain.say(bots.get(0), pool, player, true);
    }

    private static void showMeter(ServerWorld world, ServerPlayerEntity player, S s) {
        int bars = (int) Math.round(Math.min(100, s.suspicion) / 10.0);
        Formatting color = s.stage >= 3 ? Formatting.DARK_RED
                : s.stage == 2 ? Formatting.RED
                : s.stage == 1 ? Formatting.YELLOW : Formatting.GREEN;
        String label = switch (s.stage) {
            case 0 -> "Hidden";
            case 1 -> "They heard something";
            case 2 -> "They're searching!";
            default -> "SPOTTED";
        };
        MutableText bar = Text.literal("Suspicion ").formatted(Formatting.GRAY)
                .append(Text.literal("|".repeat(bars)).formatted(color))
                .append(Text.literal("|".repeat(10 - bars)).formatted(Formatting.DARK_GRAY))
                .append(Text.literal(" " + label).formatted(color));
        Text mission = Missions.hud(world, player);
        if (mission != null) bar = Text.empty().append(mission).append(Text.literal("  ")).append(bar);
        player.sendMessage(bar, true);
    }
}
