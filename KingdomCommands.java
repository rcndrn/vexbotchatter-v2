package dev.vexchat;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.command.CommandSource;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/** /vexchat kingdom ... */
public final class KingdomCommands {
    private KingdomCommands() {}

    private static final SuggestionProvider<ServerCommandSource> KINGDOMS = (ctx, b) -> {
        List<String> names = new ArrayList<>();
        for (Kingdoms.Kingdom k : Kingdoms.all().values()) names.add(k.name);
        return CommandSource.suggestMatching(names, b);
    };

    private static final SuggestionProvider<ServerCommandSource> COLORS = (ctx, b) -> {
        List<String> names = new ArrayList<>();
        for (Formatting f : Formatting.values()) if (f.isColor()) names.add(f.getName());
        return CommandSource.suggestMatching(names, b);
    };

    public static LiteralArgumentBuilder<ServerCommandSource> build() {
        return CommandManager.literal("kingdom")
                .then(CommandManager.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(CommandManager.literal("create")
                        .then(CommandManager.argument("name", StringArgumentType.word())
                                .then(CommandManager.argument("color", StringArgumentType.word()).suggests(COLORS)
                                        .then(CommandManager.argument("radius", IntegerArgumentType.integer(8, 10000))
                                                .executes(KingdomCommands::create)))))
                .then(CommandManager.literal("delete")
                        .then(kingdomArg().executes(ctx -> {
                            Kingdoms.Kingdom k = kingdom(ctx);
                            if (k == null) return 0;
                            Kingdoms.all().remove(Kingdoms.key(k.name));
                            for (Kingdoms.Kingdom other : Kingdoms.all().values()) other.enemies.remove(Kingdoms.key(k.name));
                            Kingdoms.save();
                            feedback(ctx.getSource(), "Deleted " + k.name);
                            return 1;
                        })))
                .then(CommandManager.literal("join")
                        .then(kingdomArg()
                                .executes(ctx -> join(ctx, self(ctx.getSource())))
                                .then(CommandManager.argument("players", EntityArgumentType.players())
                                        .executes(ctx -> join(ctx, EntityArgumentType.getPlayers(ctx, "players"))))))
                .then(CommandManager.literal("leave")
                        .executes(ctx -> leave(ctx.getSource(), self(ctx.getSource())))
                        .then(CommandManager.argument("players", EntityArgumentType.players())
                                .executes(ctx -> leave(ctx.getSource(), EntityArgumentType.getPlayers(ctx, "players")))))
                .then(roleCommand(Kingdoms.GUARD))
                .then(roleCommand(Kingdoms.ATTACKER))
                .then(roleCommand(Kingdoms.KING))
                .then(CommandManager.literal("crown")
                        .then(kingdomArg().then(CommandManager.argument("player", EntityArgumentType.player()).executes(ctx -> {
                            Kingdoms.Kingdom k = kingdom(ctx);
                            if (k == null) return 0;
                            ServerPlayerEntity p = EntityArgumentType.getPlayer(ctx, "player");
                            Kingdoms.setCitizen(p, k);
                            k.ruler = Kingdoms.key(p.getName().getString());
                            Kingdoms.save();
                            Brain.announce(Text.literal("\u2654 ").formatted(Formatting.GOLD)
                                    .append(Text.literal(p.getName().getString()).formatted(Formatting.GOLD, Formatting.BOLD))
                                    .append(Text.literal(" has been crowned ruler of ").formatted(Formatting.YELLOW))
                                    .append(Text.literal(k.name).formatted(k.formatting(), Formatting.BOLD))
                                    .append(Text.literal("! \u2654").formatted(Formatting.GOLD)));
                            return 1;
                        }))))
                .then(CommandManager.literal("uncrown")
                        .then(kingdomArg().executes(ctx -> {
                            Kingdoms.Kingdom k = kingdom(ctx);
                            if (k == null) return 0;
                            k.ruler = null;
                            Kingdoms.save();
                            feedback(ctx.getSource(), k.name + " no longer has a player ruler");
                            return 1;
                        })))
                .then(CommandManager.literal("unassign")
                        .then(CommandManager.argument("bots", EntityArgumentType.entities()).executes(ctx -> {
                            Collection<? extends Entity> bots = EntityArgumentType.getEntities(ctx, "bots");
                            for (Entity e : bots) Kingdoms.clear(e);
                            feedback(ctx.getSource(), "Removed the kingdom role from " + bots.size() + " bot(s)");
                            return bots.size();
                        })))
                .then(CommandManager.literal("link")
                        .then(CommandManager.argument("team", StringArgumentType.string())
                                .then(kingdomArg()
                                        .then(CommandManager.literal(Kingdoms.GUARD).executes(ctx -> link(ctx, Kingdoms.GUARD)))
                                        .then(CommandManager.literal(Kingdoms.ATTACKER).executes(ctx -> link(ctx, Kingdoms.ATTACKER)))
                                        .then(CommandManager.literal(Kingdoms.KING).executes(ctx -> link(ctx, Kingdoms.KING))))))
                .then(CommandManager.literal("unlink")
                        .then(CommandManager.argument("team", StringArgumentType.string()).executes(ctx -> {
                            String team = StringArgumentType.getString(ctx, "team");
                            boolean removed = ChatConfig.get().teamLinks.keySet().removeIf(t -> t.equalsIgnoreCase(team));
                            ChatConfig.save();
                            feedback(ctx.getSource(), removed ? "Unlinked VexBot team " + team : "That team wasn't linked");
                            return removed ? 1 : 0;
                        })))
                .then(CommandManager.literal("links").executes(ctx -> {
                    var links = ChatConfig.get().teamLinks;
                    if (links.isEmpty()) feedback(ctx.getSource(), "No links yet. /vexchat kingdom link <vexbot team> <kingdom> guard|attacker");
                    for (var e : links.entrySet()) {
                        feedback(ctx.getSource(), "VexBot team " + e.getKey() + " -> " + e.getValue().role + "s of " + e.getValue().kingdom);
                    }
                    return links.size();
                }))
                .then(CommandManager.literal("spawnmode")
                        .then(CommandManager.literal("off").executes(ctx -> {
                            TeamSync.setSpawnMode(ctx.getSource().getServer(), null, null);
                            feedback(ctx.getSource(), "Spawn mode off. New bots won't join a kingdom automatically.");
                            return 1;
                        }))
                        .then(kingdomArg()
                                .then(CommandManager.literal(Kingdoms.GUARD).executes(ctx -> spawnMode(ctx, Kingdoms.GUARD)))
                                .then(CommandManager.literal(Kingdoms.ATTACKER).executes(ctx -> spawnMode(ctx, Kingdoms.ATTACKER)))
                                .then(CommandManager.literal(Kingdoms.KING).executes(ctx -> spawnMode(ctx, Kingdoms.KING)))))
                .then(CommandManager.literal("war")
                        .then(CommandManager.argument("a", StringArgumentType.word()).suggests(KINGDOMS)
                                .then(CommandManager.argument("b", StringArgumentType.word()).suggests(KINGDOMS)
                                        .executes(ctx -> war(ctx, true)))))
                .then(CommandManager.literal("peace")
                        .then(CommandManager.argument("a", StringArgumentType.word()).suggests(KINGDOMS)
                                .then(CommandManager.argument("b", StringArgumentType.word()).suggests(KINGDOMS)
                                        .executes(ctx -> war(ctx, false)))));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<ServerCommandSource, String> kingdomArg() {
        return CommandManager.argument("kingdom", StringArgumentType.word()).suggests(KINGDOMS);
    }

    private static LiteralArgumentBuilder<ServerCommandSource> roleCommand(String role) {
        return CommandManager.literal(role)
                .then(kingdomArg()
                        .then(CommandManager.argument("bots", EntityArgumentType.entities()).executes(ctx -> {
                            Kingdoms.Kingdom k = kingdom(ctx);
                            if (k == null) return 0;
                            Collection<? extends Entity> bots = EntityArgumentType.getEntities(ctx, "bots");
                            int n = 0;
                            for (Entity e : bots) {
                                if (e instanceof ServerPlayerEntity && !BotDetector.isBot(e)) continue; // skip real people
                                if (!(e instanceof LivingEntity)) continue;
                                Kingdoms.assign(e, k, role);
                                n++;
                            }
                            feedback(ctx.getSource(), "Made " + n + " bot(s) " + role + (n == 1 ? "" : "s") + " of " + k.name);
                            if (role.equals(Kingdoms.KING) && n > 0) {
                                Brain.announce(Text.literal("\u2654 Long live the King of " + k.name + "! \u2654").formatted(Formatting.GOLD, Formatting.BOLD));
                            }
                            return n;
                        })));
    }

    // ------------------------------------------------------------------

    private static int spawnMode(CommandContext<ServerCommandSource> ctx, String role) {
        Kingdoms.Kingdom k = kingdom(ctx);
        if (k == null) return 0;
        TeamSync.setSpawnMode(ctx.getSource().getServer(), k, role);
        feedback(ctx.getSource(), "Spawn mode ON: every bot you spawn now joins " + k.name + " as a " + role
                + ". Spawn them with VexBot, then run /vexchat kingdom spawnmode off");
        return 1;
    }

    private static int link(CommandContext<ServerCommandSource> ctx, String role) {
        Kingdoms.Kingdom k = kingdom(ctx);
        if (k == null) return 0;
        String team = StringArgumentType.getString(ctx, "team");
        ChatConfig.get().teamLinks.keySet().removeIf(t -> t.equalsIgnoreCase(team));
        ChatConfig.get().teamLinks.put(team, new TeamSync.TeamLink(k.name, role));
        ChatConfig.save();
        feedback(ctx.getSource(), "Linked! Bots on VexBot team '" + team + "' will join " + k.name + " as " + role
                + "s within 2 seconds. Not working? Stand by a bot and run /vexchat debug to see its team name.");
        return 1;
    }

    private static int create(CommandContext<ServerCommandSource> ctx) {
        ServerCommandSource src = ctx.getSource();
        String name = StringArgumentType.getString(ctx, "name");
        if (Kingdoms.get(name) != null) {
            feedback(src, name + " already exists");
            return 0;
        }
        Kingdoms.Kingdom k = new Kingdoms.Kingdom();
        k.name = name;
        k.color = StringArgumentType.getString(ctx, "color");
        k.radius = IntegerArgumentType.getInteger(ctx, "radius");
        Vec3d pos = src.getPosition();
        k.x = pos.x;
        k.z = pos.z;
        k.dimension = Kingdoms.dimId(src.getWorld());
        Kingdoms.all().put(Kingdoms.key(name), k);
        Kingdoms.save();
        Brain.announce(Text.literal("⚑ The kingdom of ").formatted(Formatting.GRAY)
                .append(Text.literal(k.name).formatted(k.formatting(), Formatting.BOLD))
                .append(Text.literal(" has been founded!").formatted(Formatting.GRAY)));
        feedback(src, "Territory: " + k.radius + " blocks around you. Next: /vexchat kingdom join " + k.name);
        return 1;
    }

    private static int join(CommandContext<ServerCommandSource> ctx, Collection<ServerPlayerEntity> players) {
        Kingdoms.Kingdom k = kingdom(ctx);
        if (k == null) return 0;
        for (ServerPlayerEntity p : players) {
            Kingdoms.setCitizen(p, k);
            Brain.announce(Text.literal(p.getName().getString()).formatted(Formatting.WHITE)
                    .append(Text.literal(" has joined ").formatted(Formatting.GRAY))
                    .append(Text.literal(k.name).formatted(k.formatting(), Formatting.BOLD)));
        }
        return players.size();
    }

    private static int leave(ServerCommandSource src, Collection<ServerPlayerEntity> players) {
        for (ServerPlayerEntity p : players) Kingdoms.setCitizen(p, null);
        feedback(src, players.size() + " player(s) are now kingdomless");
        return players.size();
    }

    private static int war(CommandContext<ServerCommandSource> ctx, boolean war) {
        ServerCommandSource src = ctx.getSource();
        Kingdoms.Kingdom a = Kingdoms.get(StringArgumentType.getString(ctx, "a"));
        Kingdoms.Kingdom b = Kingdoms.get(StringArgumentType.getString(ctx, "b"));
        if (a == null || b == null || a == b) {
            feedback(src, "Pick two different existing kingdoms. /vexchat kingdom list");
            return 0;
        }
        String ka = Kingdoms.key(a.name), kb = Kingdoms.key(b.name);
        a.enemies.remove(kb);
        b.enemies.remove(ka);
        if (war) {
            a.enemies.add(kb);
            b.enemies.add(ka);
        }
        Kingdoms.save();

        if (war) {
            Brain.announce(Text.literal("⚔ ").formatted(Formatting.DARK_RED)
                    .append(Text.literal(a.name).formatted(a.formatting(), Formatting.BOLD))
                    .append(Text.literal(" has declared WAR on ").formatted(Formatting.RED, Formatting.BOLD))
                    .append(Text.literal(b.name).formatted(b.formatting(), Formatting.BOLD))
                    .append(Text.literal("! ⚔").formatted(Formatting.DARK_RED)));
        } else {
            Brain.announce(Text.literal("⚑ ").formatted(Formatting.GREEN)
                    .append(Text.literal(a.name).formatted(a.formatting(), Formatting.BOLD))
                    .append(Text.literal(" and ").formatted(Formatting.GREEN))
                    .append(Text.literal(b.name).formatted(b.formatting(), Formatting.BOLD))
                    .append(Text.literal(" have made peace.").formatted(Formatting.GREEN)));
        }
        String cat = war ? "war_cry" : "peace_reaction";
        shout(a, b, cat, war ? 3 : 1);
        shout(b, a, cat, war ? 3 : 1);
        return 1;
    }

    /** A few of a kingdom's bots react out loud. */
    private static void shout(Kingdoms.Kingdom k, Kingdoms.Kingdom enemy, String cat, int max) {
        if (Brain.server == null) return;
        List<Entity> bots = new ArrayList<>();
        for (ServerWorld w : Brain.server.getWorlds()) {
            for (Entity e : w.iterateEntities()) {
                if (e instanceof LivingEntity && Kingdoms.ofBot(e) == k) bots.add(e);
            }
        }
        Collections.shuffle(bots);
        bots.sort((x, y) -> Boolean.compare(Kingdoms.KING.equals(Kingdoms.roleOf(y)), Kingdoms.KING.equals(Kingdoms.roleOf(x))));
        for (int i = 0; i < Math.min(max, bots.size()); i++) {
            Brain.sayAbout(bots.get(i), cat, null, enemy.name, true);
        }
    }

    private static int list(ServerCommandSource src) {
        if (Kingdoms.all().isEmpty()) {
            feedback(src, "No kingdoms yet. Stand in the middle of your base and run /vexchat kingdom create <name> <color> <radius>");
            return 0;
        }
        for (Kingdoms.Kingdom k : Kingdoms.all().values()) {
            Text line = Text.literal(k.name).formatted(k.formatting(), Formatting.BOLD)
                    .append(Text.literal(" | " + (int) k.x + ", " + (int) k.z + " r" + k.radius + " " + k.dimension
                            + (k.ruler != null ? " | ruler: " + k.ruler : "")
                            + " | citizens: " + (k.citizens.isEmpty() ? "none" : String.join(", ", k.citizens))
                            + " | at war with: " + (k.enemies.isEmpty() ? "nobody" : String.join(", ", k.enemies)))
                            .formatted(Formatting.GRAY));
            src.sendFeedback(() -> line, false);
        }
        return Kingdoms.all().size();
    }

    private static Kingdoms.Kingdom kingdom(CommandContext<ServerCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "kingdom");
        Kingdoms.Kingdom k = Kingdoms.get(name);
        if (k == null) feedback(ctx.getSource(), "No kingdom called " + name + ". /vexchat kingdom list");
        return k;
    }

    private static Collection<ServerPlayerEntity> self(ServerCommandSource src) {
        ServerPlayerEntity p = src.getPlayer();
        return p == null ? List.of() : List.of(p);
    }

    private static void feedback(ServerCommandSource src, String msg) {
        src.sendFeedback(() -> Text.literal(msg), false);
    }
}
