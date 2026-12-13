package dev.vexchat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.Box;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Pattern;

public class VexChat implements ModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("vexchat");
    private static final Random RNG = new Random();

    private static final Pattern GG = Pattern.compile("\\bgg+\\b|\\bgood game\\b");
    private static final Pattern EZ = Pattern.compile("\\bez+\\b|\\beasy\\b");
    private static final Pattern HELLO = Pattern.compile("\\b(hi+|hello|hey+|yo+|sup|hiya)\\b");
    private static final Pattern INSULT = Pattern.compile("\\b(noob|trash|bad|dumb|stupid|bot is bad|l+|cringe|garbage)\\b");
    private static final Pattern BOT_WORD = Pattern.compile("\\b(bots?|vex ?bots?)\\b");

    @Override
    public void onInitialize() {
        ChatConfig.load();
        Kingdoms.load();
        Routes.load();

        ServerLifecycleEvents.SERVER_STARTED.register(s -> { Brain.server = s; Brain.reset(); });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> { Brain.reset(); Brain.server = null; });
        ServerTickEvents.END_SERVER_TICK.register(Brain::tick);
        ServerTickEvents.END_SERVER_TICK.register(Movement::tick);
        ServerTickEvents.END_SERVER_TICK.register(Routes::tick);

        // Someone got hurt
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
            Entity attacker = source.getAttacker();
            Movement.combat(entity);
            Movement.combat(attacker);
            if (attacker == null || entity.isDead()) return; // deaths are handled below
            // Someone attacks a king (player or enemy bot) -> guards rush in
            if (Kingdoms.KING.equals(Kingdoms.roleOf(entity))) {
                Kingdoms.Kingdom k = Kingdoms.ofBot(entity);
                if (k != null && Kingdoms.ofBot(attacker) != k && !(Kingdoms.ofPlayer(attacker) == k)) {
                    boolean ghost = attacker instanceof ServerPlayerEntity gp && Stealth.isSneaky(gp);
                    Brain.say(entity, ghost ? "invisible_hit" : "bot_hurt", attacker, true);
                    Brain.guardsReact(entity, k, "protect_king", attacker, 2);
                    return;
                }
            }
            if (BotDetector.isBot(entity) && attacker instanceof ServerPlayerEntity sp
                    && !BotDetector.isBot(sp) && Stealth.isSneaky(sp)) {
                Stealth.noise(sp, 45);
                Brain.say(entity, "invisible_hit", sp, true);
                return;
            }
            if (BotDetector.isBot(entity) && BotDetector.isRealPlayer(attacker)) {
                if (RNG.nextFloat() < 0.6f) Brain.say(entity, "bot_hurt", attacker, false);
            } else if (BotDetector.isRealPlayer(entity) && BotDetector.isBot(attacker)) {
                if (RNG.nextFloat() < 0.35f) Brain.say(attacker, "bot_hits_player", entity, false);
            }
        });

        // Someone died
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            Entity attacker = source.getAttacker();
            // A king fell
            if (BotDetector.isBot(entity) && Kingdoms.KING.equals(Kingdoms.roleOf(entity))) {
                Kingdoms.Kingdom k = Kingdoms.ofBot(entity);
                if (k != null) {
                    String killer = attacker != null ? attacker.getName().getString() : "fate";
                    Brain.announce(net.minecraft.text.Text.literal("\u2654 ").formatted(net.minecraft.util.Formatting.GOLD)
                            .append(net.minecraft.text.Text.literal("The King of " + k.name + ", " + Brain.botName(entity)
                                    + ", has been slain by " + killer + "!").formatted(net.minecraft.util.Formatting.GOLD, net.minecraft.util.Formatting.BOLD)));
                    Brain.say(entity, "dies", attacker, true);
                    Brain.guardsReact(entity, k, "king_died", attacker, 2);
                    return;
                }
            }
            if (BotDetector.isRealPlayer(entity)) {
                if (attacker != null && BotDetector.isBot(attacker)) {
                    Brain.say(attacker, "bot_killed_player", entity, true);
                } else {
                    Brain.say(Brain.nearestBot(entity), "player_died", entity, true);
                }
            } else if (BotDetector.isBot(entity) && attacker != null && BotDetector.isRealPlayer(attacker)) {
                boolean ghost = attacker instanceof ServerPlayerEntity sp && Stealth.isSneaky(sp);
                Brain.say(entity, ghost ? "invisible_kill" : "player_killed_bot", attacker, true);
            }
        });

        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            if (!alive && !BotDetector.isBot(newPlayer)) {
                Brain.say(Brain.nearestBot(newPlayer), "player_respawned", newPlayer, true);
            }
        });

        // Mining
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (!(world instanceof ServerWorld sw) || BotDetector.isBot(player)) return;
            List<LivingEntity> bots = Brain.botsNear(sw, player);
            if (bots.isEmpty()) return;
            if (player instanceof ServerPlayerEntity sp && Stealth.isSneaky(sp)) {
                Stealth.noise(sp, 12);
                Brain.say(bots.get(0), "invisible_mining", sp, false);
                return;
            }
            String block = Registries.BLOCK.getId(state.getBlock()).getPath();
            if (block.contains("diamond_ore")) {
                Brain.say(bots.get(0), "mining_diamond", player, false);
            } else if (block.equals("ancient_debris")) {
                Brain.say(bots.get(0), "mining_ancient_debris", player, false);
            } else if (RNG.nextFloat() < 0.2f) {
                Brain.say(bots.get(0), "mining", player, false);
            }
        });

        // Bots answer chat
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            String text = message.getContent().getString();
            if (Brain.server != null) Brain.server.execute(() -> onChat(sender, text));
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, env) -> registerCommands(dispatcher));
        LOGGER.info("VexBot Chatter loaded - bots will now talk!");
    }

    private static void onChat(ServerPlayerEntity sender, String raw) {
        if (BotDetector.isBot(sender) || !ChatConfig.get().enabled) return;
        ServerWorld world = Brain.worldOf(sender);
        if (world == null) return;
        List<LivingEntity> bots = Brain.botsNear(world, sender);
        if (bots.isEmpty()) return;

        if (Stealth.isSneaky(sender)) { // a voice out of nowhere
            Stealth.noise(sender, 30);
            Stealth.talk(bots, "invisible_chat", sender);
            return;
        }

        String msg = raw.toLowerCase(Locale.ROOT);
        LivingEntity speaker = null;
        for (LivingEntity bot : bots) {
            String name = Brain.botName(bot).toLowerCase(Locale.ROOT);
            if (name.length() >= 2 && msg.contains(name)) { speaker = bot; break; }
        }
        boolean mentioned = speaker != null || BOT_WORD.matcher(msg).find();
        if (speaker == null) speaker = bots.get(0);

        String category;
        if (GG.matcher(msg).find()) category = "reply_gg";
        else if (EZ.matcher(msg).find()) category = "reply_ez";
        else if (HELLO.matcher(msg).find()) category = "reply_hello";
        else if (mentioned && INSULT.matcher(msg).find()) category = "reply_insult";
        else if (mentioned && msg.trim().endsWith("?")) category = "reply_question";
        else if (mentioned) category = "reply_mention";
        else return; // normal chat that isn't aimed at the bots

        // Answer for sure if they named a bot, otherwise only sometimes.
        if (mentioned || RNG.nextFloat() < 0.5f) Brain.say(speaker, category, sender, true);
    }

    private static void registerCommands(CommandDispatcher<ServerCommandSource> d) {
        d.register(CommandManager.literal("vexchat")
                .executes(ctx -> {
                    ChatConfig c = ChatConfig.get();
                    ctx.getSource().sendFeedback(() -> Text.literal("VexBot Chatter is " + (c.enabled ? "ON" : "OFF")
                            + ". Commands: on, off, reload, debug, tag, untag, test <category>, kingdom ..., mission ..."), false);
                    return 1;
                })
                .then(CommandManager.literal("on").executes(ctx -> setEnabled(ctx.getSource(), true)))
                .then(CommandManager.literal("off").executes(ctx -> setEnabled(ctx.getSource(), false)))
                .then(CommandManager.literal("reload").executes(ctx -> {
                    ChatConfig.load();
                    Kingdoms.load();
                    ctx.getSource().sendFeedback(() -> Text.literal("Reloaded vexchat.json and vexchat_kingdoms.json"), false);
                    return 1;
                }))
                .then(CommandManager.literal("debug").executes(ctx -> {
                    ServerCommandSource src = ctx.getSource();
                    ServerWorld w = src.getWorld();
                    List<LivingEntity> near = w.getEntitiesByClass(LivingEntity.class,
                            Box.of(src.getPosition(), 32, 32, 32), e -> e != src.getEntity());
                    if (near.isEmpty()) {
                        src.sendFeedback(() -> Text.literal("No mobs or players within 16 blocks."), false);
                    }
                    for (LivingEntity e : near) {
                        String line = BotDetector.describe(e);
                        src.sendFeedback(() -> Text.literal(line), false);
                    }
                    return near.size();
                }))
                .then(CommandManager.literal("tag")
                        .then(CommandManager.argument("targets", EntityArgumentType.entities()).executes(ctx -> {
                            Collection<? extends Entity> list = EntityArgumentType.getEntities(ctx, "targets");
                            for (Entity e : list) e.addCommandTag(BotDetector.TAG);
                            ctx.getSource().sendFeedback(() -> Text.literal("Marked " + list.size() + " entity(s) as talking bots"), false);
                            return list.size();
                        })))
                .then(CommandManager.literal("untag")
                        .then(CommandManager.argument("targets", EntityArgumentType.entities()).executes(ctx -> {
                            Collection<? extends Entity> list = EntityArgumentType.getEntities(ctx, "targets");
                            for (Entity e : list) e.removeCommandTag(BotDetector.TAG);
                            ctx.getSource().sendFeedback(() -> Text.literal("Unmarked " + list.size() + " entity(s)"), false);
                            return list.size();
                        })))
                .then(KingdomCommands.build())
                .then(missionCommand())
                .then(Movement.moveCommand())
                .then(Movement.patrolCommand())
                .then(Routes.command())
                .then(CommandManager.literal("vexbotscan").executes(ctx -> {
                    for (String line : VexBotScanner.report()) {
                        ctx.getSource().sendFeedback(() -> Text.literal(line), false);
                    }
                    return 1;
                }))
                .then(CommandManager.literal("test")
                        .then(CommandManager.argument("category", StringArgumentType.word()).executes(ctx -> {
                            ServerCommandSource src = ctx.getSource();
                            String cat = StringArgumentType.getString(ctx, "category");
                            Entity me = src.getEntity();
                            LivingEntity bot = me == null ? null : Brain.nearestBot(me);
                            if (bot == null) {
                                src.sendFeedback(() -> Text.literal("No bot near you. Try /vexchat debug"), false);
                                return 0;
                            }
                            if (!ChatConfig.get().messages.containsKey(cat)) {
                                src.sendFeedback(() -> Text.literal("Unknown category. Options: "
                                        + String.join(", ", ChatConfig.get().messages.keySet())), false);
                                return 0;
                            }
                            Brain.say(bot, cat, me, true);
                            return 1;
                        }))));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<ServerCommandSource> missionCommand() {
        return CommandManager.literal("mission")
                .then(CommandManager.literal("settarget").executes(ctx -> {
                    ServerCommandSource src = ctx.getSource();
                    Missions.setTarget(src.getWorld(), src.getPosition());
                    src.sendFeedback(() -> Text.literal("Mission target set here. Now: /vexchat mission start"), false);
                    return 1;
                }))
                .then(CommandManager.literal("start")
                        .executes(ctx -> startMission(ctx.getSource(), selfList(ctx.getSource()), 300))
                        .then(CommandManager.argument("players", EntityArgumentType.players())
                                .executes(ctx -> startMission(ctx.getSource(), EntityArgumentType.getPlayers(ctx, "players"), 300))
                                .then(CommandManager.argument("seconds", com.mojang.brigadier.arguments.IntegerArgumentType.integer(10, 3600))
                                        .executes(ctx -> startMission(ctx.getSource(), EntityArgumentType.getPlayers(ctx, "players"),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "seconds"))))))
                .then(CommandManager.literal("stop")
                        .executes(ctx -> {
                            for (ServerPlayerEntity p : selfList(ctx.getSource())) Missions.stop(p);
                            ctx.getSource().sendFeedback(() -> Text.literal("Mission cancelled"), false);
                            return 1;
                        }));
    }

    private static int startMission(ServerCommandSource src, Collection<ServerPlayerEntity> players, int seconds) {
        if (!Missions.hasTarget()) {
            src.sendFeedback(() -> Text.literal("Set a target first: stand where the spy has to reach and run /vexchat mission settarget"), false);
            return 0;
        }
        for (ServerPlayerEntity p : players) Missions.start(p, seconds);
        return players.size();
    }

    private static Collection<ServerPlayerEntity> selfList(ServerCommandSource src) {
        ServerPlayerEntity p = src.getPlayer();
        return p == null ? List.of() : List.of(p);
    }

    private static int setEnabled(ServerCommandSource src, boolean on) {
        ChatConfig.get().enabled = on;
        ChatConfig.save();
        src.sendFeedback(() -> Text.literal("VexBot Chatter " + (on ? "ON" : "OFF")), false);
        return 1;
    }
}
