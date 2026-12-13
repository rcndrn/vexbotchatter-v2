package dev.vexchat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Settings + every line the bots can say. Saved to config/vexchat.json so you can edit it. */
public class ChatConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("vexchat.json");

    /** Lets new versions of the mod add their new lines to your existing file. Don't change this. */
    public int configVersion = 0;
    public static final int CURRENT_VERSION = 7;

    public boolean enabled = true;
    /** Bots only talk about you if they are this close (blocks). */
    public double talkRange = 32;
    /** Minimum seconds between two lines from the same bot. */
    public int botCooldownSeconds = 6;
    /** Minimum seconds before the same kind of line can repeat. */
    public int categoryCooldownSeconds = 25;
    /** Chance (0-1) that a bot says something random each check while near you. */
    public double ambientChance = 0.01;
    /** Seconds standing still before bots call you AFK. */
    public int afkSeconds = 60;
    /** Colour of the bot's name in chat (any Minecraft colour name, e.g. aqua, red, gold). */
    public String nameColor = "aqua";
    /** Extra entity names that should count as bots (for if auto-detect misses them). */
    public List<String> extraBotNames = new ArrayList<>();
    /** Placeholders: {player} = you, {bot} = the bot talking, {item} = what you're holding. */
    public Map<String, List<String>> messages = defaults();

    /** Chance (0-1) every 2 seconds that 2+ bots near you start chatting with each other. */
    public double conversationChance = 0.03;
    /** Minimum seconds between two random bot conversations. */
    public int conversationCooldownSeconds = 45;
    /** VexBot team name -> kingdom + role. Set with /vexchat kingdom link. */
    public Map<String, TeamSync.TeamLink> teamLinks = new LinkedHashMap<>();
    /** Bots walk around (patrol / wander / go home) when they aren't fighting. */
    public boolean movementEnabled = true;
    /** Walking speed in blocks per tick (0.16 is a walk, 0.25 is about sprinting). */
    public double walkSpeed = 0.16;
    /** How far kingdom bots wander from their home spot (blocks). */
    public double wanderRadius = 10;
    /** Seconds after a fight before a bot starts walking again. */
    public int combatCooldownSeconds = 8;
    /** A bot stands still (so VexBot can fight) if a non-citizen player is this close. */
    public double strangerRange = 12;
    /** Let bots that aren't in a kingdom wander too. */
    public boolean wanderUnassigned = false;
    /** Bots get suspicious of invisible players. */
    public boolean stealthEnabled = true;
    /**
     * Bot-to-bot dialogues. Each line starts with A:, B: or C: for who says it.
     * Placeholders: {a} {b} {c} = the bots' names, {kingdom}, {enemy}, {player} (nearest player).
     */
    public Map<String, List<List<String>>> conversations = defaultConversations();

    private static ChatConfig current = new ChatConfig();

    public static ChatConfig get() {
        return current;
    }

    public static void load() {
        ChatConfig cfg = new ChatConfig();
        try {
            if (Files.exists(FILE)) {
                try (Reader r = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
                    ChatConfig read = GSON.fromJson(r, ChatConfig.class);
                    if (read != null) cfg = read;
                }
            }
        } catch (Exception e) {
            VexChat.LOGGER.error("Couldn't read vexchat.json, using defaults", e);
        }
        if (cfg.messages == null) cfg.messages = new LinkedHashMap<>();
        if (cfg.extraBotNames == null) cfg.extraBotNames = new ArrayList<>();
        // Add any new categories that an older config file doesn't have yet.
        for (Map.Entry<String, List<String>> e : defaults().entrySet()) {
            cfg.messages.putIfAbsent(e.getKey(), e.getValue());
        }
        if (cfg.configVersion < 7 && cfg.walkSpeed == 0.12) cfg.walkSpeed = 0.16; // new walking method
        if (cfg.configVersion < CURRENT_VERSION) {
            // Mod update: add the new default lines and conversations without touching your own ones
            for (Map.Entry<String, List<String>> e : defaults().entrySet()) {
                List<String> mine = cfg.messages.computeIfAbsent(e.getKey(), k -> new ArrayList<>());
                for (String line : e.getValue()) if (!mine.contains(line)) mine.add(line);
            }
            if (cfg.conversations != null) {
                for (Map.Entry<String, List<List<String>>> e : defaultConversations().entrySet()) {
                    List<List<String>> mine = cfg.conversations.computeIfAbsent(e.getKey(), k -> new ArrayList<>());
                    for (List<String> script : e.getValue()) if (!mine.contains(script)) mine.add(script);
                }
            }
            cfg.configVersion = CURRENT_VERSION;
        }
        if (cfg.teamLinks == null) cfg.teamLinks = new LinkedHashMap<>();
        if (cfg.conversations == null) cfg.conversations = new LinkedHashMap<>();
        for (Map.Entry<String, List<List<String>>> e : defaultConversations().entrySet()) {
            cfg.conversations.putIfAbsent(e.getKey(), e.getValue());
        }
        current = cfg;
        save();
    }

    public static void save() {
        try {
            Files.createDirectories(FILE.getParent());
            try (Writer w = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
                GSON.toJson(current, w);
            }
        } catch (Exception e) {
            VexChat.LOGGER.error("Couldn't save vexchat.json", e);
        }
    }

    private static void put(Map<String, List<String>> m, String key, String... lines) {
        m.put(key, new ArrayList<>(List.of(lines)));
    }

    /** Adds more lines to a category (or creates it). */
    private static void add(Map<String, List<String>> m, String key, String... lines) {
        m.computeIfAbsent(key, k -> new ArrayList<>()).addAll(List.of(lines));
    }

    private static Map<String, List<String>> defaults() {
        Map<String, List<String>> m = new LinkedHashMap<>();
        put(m, "greet", "yo {player}", "oh look who it is", "{player} wanna 1v1?", "hi {player} :)", "ready to lose {player}?");
        put(m, "ambient", "bored", "anyone got food", "i'm practicing my combos", "who wants to fight", "this server is laggy", "i could beat technoblade", "*clicks loudly*");
        put(m, "sneaking", "why are you crouching lol", "stop crouching at me", "crouch spam is not a strat", "are you trying to be sneaky?");
        put(m, "sprinting", "where are you running to?", "come back!", "running away already?", "zoom zoom");
        put(m, "eating_gapple", "gapple?? scared?", "eating gaps already lol", "nice gap, it won't save you", "how many gaps do you have");
        put(m, "eating", "eating mid fight?", "snack break?", "hungry {player}?", "save me some");
        put(m, "drinking_potion", "potion?? nerd", "drinking already?", "what's in the bottle {player}", "pot up, it won't help");
        put(m, "drawing_bow", "bow?? really?", "you can't aim anyway", "go on, shoot", "i'll dodge it");
        put(m, "crossbow", "crossbow user detected", "pew pew", "that crossbow won't save you");
        put(m, "shield", "hiding behind a shield?", "i have an axe for that shield", "shield camper", "drop the shield coward");
        put(m, "mace_falling", "MACE INCOMING", "oh no not the mace", "wind charge mace?? really?", "don't you dare");
        put(m, "crystal", "crystal pvp? let's go", "don't blow us both up", "careful with those crystals", "crystals out, it's serious now");
        put(m, "anchor", "anchor?? in the overworld??", "anchor pvp time", "you'll blow yourself up");
        put(m, "totem", "totem in offhand, smart", "oh you have totems?", "pop pop pop", "totem won't save you forever");
        put(m, "pull_sword", "sword out, ok", "nice sword, is it enchanted?", "fight me then");
        put(m, "pull_axe", "the axe comes out", "axe? sure", "watch out for my shield, oh wait");
        put(m, "low_health", "you're so low lol", "{player} is one-shot", "half a heart?", "run while you can", "heal up, I'll wait... no I won't");
        put(m, "in_water", "swimming? really?", "water won't save you", "fishy fishy", "you look like a fish");
        put(m, "in_lava", "{player} is in LAVA", "LOL lava", "that's hot", "get out of the lava!!");
        put(m, "on_fire", "you're on fire lol", "stop drop and roll", "something smells cooked");
        put(m, "mining", "mining? we're supposed to be fighting", "find anything good?", "dig dig dig", "you're such a miner");
        put(m, "mining_diamond", "DIAMONDS?? share", "give me one", "nice diamonds, mine now", "ooh shiny");
        put(m, "mining_ancient_debris", "netherite?? no way", "ancient debris!! gimme", "you're getting rich");
        put(m, "afk", "{player} are you afk?", "hello??", "did {player} fall asleep", "free kill incoming", "{player}?? you there?");
        put(m, "back_from_afk", "oh you're back", "welcome back {player}", "finally you moved");
        put(m, "nether", "the nether? spooky", "it's hot here", "watch out for ghasts");
        put(m, "end", "the END?", "dragon fight? i'm in", "don't fall into the void lol");
        put(m, "bot_hurt", "ow", "hey!", "that hurt", "lucky hit", "ok now I'm mad", "rude", "stop that");
        put(m, "bot_hits_player", "get rekt", "too easy", "combo'd", "how does it feel {player}", "you're slow", "click faster");
        put(m, "bot_killed_player", "gg ez", "get good {player}", "too easy", "L", "that was quick", "rematch? you'll lose again", "1-0");
        put(m, "player_killed_bot", "gg", "lag", "i was lagging", "nooooo", "you got lucky", "I'll be back", "hacker!!");
        put(m, "player_died", "lol {player} died", "rip {player}", "f", "how did you die to that");
        put(m, "player_respawned", "welcome back from the dead", "round 2?", "ready to lose again?");
        put(m, "reply_hello", "hi {player}", "hey", "yo", "hello there");
        put(m, "reply_gg", "gg", "gg wp", "ggs", "gg ez");
        put(m, "reply_ez", "you're not ez", "ez? I was lagging", "fight me again then");
        put(m, "reply_question", "idk", "why are you asking me", "maybe?", "no clue {player}");
        put(m, "reply_insult", "says you", "cope", "ok and?", "that's not very nice");
        put(m, "reply_mention", "what {player}?", "yes?", "you called?", "what do you want", "i'm here");

        // ---------------- Kingdom guards ----------------
        // Any normal category can get a guard_ or attacker_ version; those bots use it instead.
        put(m, "guard_greet", "Hail, {player}.", "Stay out of trouble, {player}.", "The guard of {kingdom} is watching.");
        put(m, "guard_welcome_citizen", "Welcome home, {player}.", "The gates are open for you, {player}.", "{kingdom} is safe while we stand.", "Good to see you back, {player}.");
        put(m, "guard_trespass", "HALT! You're entering {kingdom}!", "State your business, stranger.", "These are the lands of {kingdom}. Tread carefully.", "Who goes there?", "Outsider spotted near the walls.");
        put(m, "guard_warn", "Leave {kingdom} now, {player}.", "I'm keeping my eye on you.", "One wrong move and you're done.", "You've stayed long enough, outsider.", "Don't touch anything.");
        put(m, "guard_enemy_spotted", "ENEMY IN OUR LANDS! TO ARMS!", "It's {player} from {enemy}! Sound the alarm!", "{enemy} scum! Get out of {kingdom}!", "Guards! Intruder from {enemy}!", "You picked the wrong kingdom, {player}.");
        put(m, "guard_raid_alarm", "RAID! DEFEND THE WALLS!", "{enemy} is attacking! Everyone to the gate!", "Hold the line for {kingdom}!", "They're breaking through! Guards, form up!");
        put(m, "guard_citizen_chat", "Quiet day on the walls.", "I heard {enemy} is planning something.", "Need anything, {player}?", "Long live {kingdom}.", "My shift ends at sunrise.");
        put(m, "guard_mining", "Who said you could mine in {kingdom}?", "Stop digging, that's kingdom land!", "Mining our land? Bold.");
        put(m, "guard_mining_diamond", "Those diamonds belong to {kingdom}!", "Hand over the diamonds. Kingdom tax.");
        put(m, "guard_sneaking", "Sneaking around? I see you, thief.", "Crouching won't hide you from the guard.");
        put(m, "guard_sprinting", "Running from the guard? Suspicious.", "Halt! Walk in the city!");
        put(m, "guard_bot_hurt", "You dare strike a guard of {kingdom}?!", "Treason!", "Attacking the guard? You're done.", "That's a crime in {kingdom}!");
        put(m, "guard_bot_hits_player", "Stand down!", "Leave now!", "By order of {kingdom}!", "Yield!");
        put(m, "guard_bot_killed_player", "Another intruder falls. {kingdom} stands!", "Justice served.", "That's what happens in {kingdom}.", "Drag them outside the walls.");
        put(m, "guard_player_killed_bot", "The walls... must... hold...", "Avenge me, brothers...", "{kingdom} will remember this, {player}.", "Tell the king I fought well...");
        put(m, "guard_player_died", "Rest in peace, {player}.", "We'll get them next time.");
        put(m, "guard_ambient", "All clear on the east wall.", "Long live {kingdom}!", "Another quiet shift...", "Keep your torches lit.");

        // ---------------- Kingdom attackers ----------------
        put(m, "attacker_greet", "Soldier of {kingdom}, reporting.", "Ready to march.", "Point me at the enemy.");
        put(m, "attacker_ally", "Give the order and we raid, {player}.", "The army of {kingdom} is ready.", "Who are we attacking today?", "{enemy} won't know what hit them.", "I'm itching for a war.");
        put(m, "attacker_threat", "{player} from {enemy}... your kingdom will fall.", "Run back to {enemy} while you can.", "We're coming for {enemy}.", "Your walls won't save you.", "You're first, {player}.");
        put(m, "attacker_raid", "FOR {kingdom}!!", "RAID! RAID! RAID!", "Burn their walls!", "Take everything!", "Charge!", "{enemy} is ours now!");
        put(m, "attacker_bot_hurt", "Is that all you've got?", "You'll pay for that!", "Hit me again, I dare you.");
        put(m, "attacker_bot_hits_player", "{kingdom} doesn't lose.", "Fall!", "Surrender!", "Too slow!");
        put(m, "attacker_bot_killed_player", "{player} has fallen to {kingdom}!", "One down!", "Who's next?", "{enemy} is losing soldiers!", "Victory for {kingdom}!");
        put(m, "attacker_player_killed_bot", "Retreat... retreat...", "{kingdom} will avenge me!", "This isn't over!", "Lucky shot...");
        put(m, "attacker_ambient", "When do we attack?", "Sharpening my sword.", "War is coming.", "Long live {kingdom}!");
        put(m, "war_cry", "WAR! For {kingdom}!", "To battle!", "Death to {enemy}!", "{enemy} will fall!");
        put(m, "peace_reaction", "Peace? Fine...", "Peace with {enemy}. For now.", "I was just getting started.");

        // ---------------- Stealth (invisible players) - used when only ONE bot is nearby ----------------
        put(m, "stealth_hear", "...did I just hear something?", "Hello? Anyone there?", "Huh. Footsteps?", "Weird. I could've sworn...");
        put(m, "stealth_search", "Someone's here. I can feel it.", "Show yourself!", "I know you're here somewhere...", "Checking the corners...");
        put(m, "stealth_relax", "Must've been the wind.", "Probably just a rat.", "Nothing. I'm going crazy.", "Back to guard duty I guess.");
        put(m, "stealth_spotted", "THERE! INTRUDER!", "I SEE YOU!", "Got you! Invisible sneak!", "ALARM! SOMEONE INVISIBLE IS HERE!");
        put(m, "stealth_lost", "Where did they go?!", "Lost them...", "They vanished again!", "Spread out, they're still here!");
        put(m, "floating_armor", "Is that... FLOATING ARMOR?", "Why is a chestplate walking by itself?", "Uh. Armour doesn't float, right?");
        put(m, "floating_item", "Is that sword floating??", "I see an item hovering... weird.", "Since when do items fly?");
        put(m, "reveal", "THERE THEY ARE! It was {player} all along!", "{player}?! You were invisible the whole time?!", "The potion wore off, GET THEM!", "Caught you, {player}!");
        put(m, "invisible_hit", "WHO HIT ME?!", "Something invisible is attacking!", "OW! Where did that come from?!", "There's a ghost here!!");
        put(m, "invisible_kill", "I... can't... see them...", "Killed by... nothing?", "A ghost got me...");
        put(m, "invisible_chat", "WHO SAID THAT?!", "...did the wall just talk?", "I heard a voice!", "Someone's whispering...");
        put(m, "invisible_mining", "Was that a block breaking?", "Who's digging?", "I heard mining nearby...");
        put(m, "invisible_eating", "Who's eating? I hear munching.", "Is someone... chewing?");

        // ================= MORE DIALOGUE (v4) =================
        add(m, "greet", "{player}! finally someone to fight", "sup {player}", "oh no it's {player}", "{player} came back for more", "you again?", "hey {player}, nice skin", "look who decided to show up");
        add(m, "ambient", "anyone wanna trade?", "i need more arrows", "who keeps placing dirt everywhere", "i think i'm lost", "my sword is getting dull", "it's too quiet...", "i just saw a creeper staring at me", "one day i'll get netherite", "is it lunch time yet", "i'm the best bot here btw", "has anyone seen my shield", "*yawns*", "i miss my bed", "brb, thinking about combos");
        add(m, "sneaking", "crouch walking? ok ninja", "shift key warrior", "you look like a goblin", "sneaky sneaky");
        add(m, "sprinting", "slow down!", "why are you always running", "gotta go fast huh", "cardio day?", "you run like a chicken");
        add(m, "eating_gapple", "that's your 5th gap", "gapple addict", "golden apple?? fancy");
        add(m, "eating", "share some", "what are you eating?", "crumbs everywhere", "chew with your mouth closed");
        add(m, "drinking_potion", "potion of skill issue?", "is that strength?", "what flavour is it");
        add(m, "drawing_bow", "arrows? coward weapon", "go on, miss", "i'm not standing still for that");
        add(m, "shield", "shield up? scared?", "i'll break that shield", "turtle mode activated");
        add(m, "mace_falling", "THE MACE THE MACE", "i'm not standing under that", "duck!");
        add(m, "crystal", "this is going to explode isn't it", "crystals?? are you insane");
        add(m, "totem", "how many totems do you have", "totem? cheater", "that's like 3 extra lives");
        add(m, "pull_sword", "ooh, scary", "netherite? no? ok", "sword fight time");
        add(m, "pull_axe", "axe crits hurt, stop", "lumberjack mode", "that axe has my name on it");
        add(m, "low_health", "one more hit", "you're flashing red lol", "eat something {player}!", "almost got you");
        add(m, "in_water", "the water is cold", "you can't fight in water", "splash");
        add(m, "on_fire", "you're literally burning", "who set {player} on fire", "toasty");
        add(m, "mining", "you're making holes everywhere", "careful, lava down there", "mining is boring, fight me", "get me some iron");
        add(m, "afk", "should i steal their stuff?", "free loot?", "{player} went to get snacks", "AFK? i'll wait... or not");
        add(m, "back_from_afk", "where did you go?", "did you get snacks?", "we missed you. not really.");
        add(m, "bot_hurt", "watch it!", "that's gonna bruise", "cheap shot", "my armour is crying", "ouch!!");
        add(m, "bot_hits_player", "bonk", "sit down", "that's a crit", "you felt that one", "first hit wins");
        add(m, "bot_killed_player", "sit", "skill issue", "back to spawn {player}", "you dropped your stuff btw", "clip that", "gg go next");
        add(m, "player_killed_bot", "my mouse died", "i wasn't even trying", "best of 3?", "i'm telling my team", "that doesn't count", "ugh, fine, gg");
        add(m, "player_died", "how", "rip bozo", "that was embarrassing", "pressed F");
        add(m, "player_respawned", "back so soon?", "fresh spawn, no armour lol");
        add(m, "reply_hello", "hi hi", "yooo", "greetings {player}", "hey, wanna fight?");
        add(m, "reply_gg", "gg", "good fight {player}", "gg, rematch?");
        add(m, "reply_question", "ask someone smarter", "probably", "nope", "i'm just a bot, how would i know", "yes. no. maybe.");
        add(m, "reply_insult", "you're bad too", "rude", "i'm telling", "you started it", "says the one who died to me");
        add(m, "reply_mention", "huh?", "i'm listening", "talking about me?", "that's my name, don't wear it out");

        add(m, "guard_greet", "Move along, citizen.", "Keep your weapons sheathed.", "Nothing to see here.");
        add(m, "guard_welcome_citizen", "Safe travels were had, I hope?", "The city missed you, {player}.", "All quiet while you were gone.");
        add(m, "guard_trespass", "Stop right there!", "You're not from around here, are you?", "Name and business. Now.", "Strangers aren't welcome in {kingdom}.");
        add(m, "guard_warn", "I won't tell you again.", "My sword is getting impatient.", "Out. Now.", "The king doesn't like visitors.");
        add(m, "guard_enemy_spotted", "We've got a spy from {enemy}!", "Lock the gates!", "Enemy soldier in the streets!");
        add(m, "guard_raid_alarm", "Archers to the walls!", "Protect the citizens!", "Ring the bells! RAID!");
        add(m, "guard_citizen_chat", "Mind the creepers by the gate.", "The king seems in a good mood today.", "Want to hear about my shift? No? Ok.", "I've been standing here for 9 hours.");
        add(m, "guard_ambient", "Another day, another wall.", "My feet hurt.", "Has anyone seen the captain?", "I swear that chicken is a spy.");
        add(m, "guard_bot_hurt", "Assaulting the guard is a crime!", "You'll rot in the dungeon for that!", "Backup! I need backup!");
        add(m, "guard_bot_killed_player", "Lock them in the dungeon. Oh wait, they're dead.", "Order restored.", "Next time, respect the law.");
        add(m, "guard_player_killed_bot", "I served {kingdom} well...", "Tell my family... I liked the walls...");
        add(m, "guard_mining", "That's royal stone you're digging!", "Put that block back!");

        add(m, "attacker_greet", "Reporting for war.", "Where's the fight?", "Blade's sharp, let's go.");
        add(m, "attacker_ally", "Point me at {enemy}.", "I've been practicing my battle cry. AAAAH!", "When we win, I want the biggest house.");
        add(m, "attacker_threat", "Enjoy your walls while they're standing.", "I can smell fear.", "Tell {enemy} we're coming.", "Nice kingdom. Shame if it burned.");
        add(m, "attacker_raid", "TAKE THE GATE!", "Loot the chests!", "NO MERCY!", "Their guards are weak!", "Push forward!");
        add(m, "attacker_ambient", "I'm bored. Let's raid someone.", "My axe wants blood.", "Tactics? Just hit harder.");
        add(m, "attacker_bot_killed_player", "That's for {kingdom}!", "Mark one more for the war tally.");
        add(m, "war_cry", "No surrender!", "Today we make history!", "Sharpen your swords!");
        add(m, "peace_reaction", "Peace is boring.", "I'll keep my sword close anyway.");

        // ---------------- Rulers (players crowned with /vexchat kingdom crown) ----------------
        put(m, "guard_welcome_ruler", "ALL HAIL {player}, RULER OF {kingdom}!", "Your Majesty! The gates are open.", "Welcome home, my liege.", "Make way for the ruler of {kingdom}!", "Your Majesty, the walls held while you were away.");
        put(m, "guard_ruler_chat", "At your service, Your Majesty.", "Shall I double the guard tonight, my liege?", "Nothing gets past us, Your Majesty.", "Long may you reign, {player}.");
        put(m, "attacker_ruler_ally", "Your Majesty! Give the order and {enemy} falls.", "My blade is yours, my liege.", "We await your command, {player}.", "For the crown!");

        // ---------------- King bots ----------------
        put(m, "king_greet", "A visitor in my presence...", "Speak, {player}.", "You stand before a king.");
        put(m, "king_citizen", "Ah, {player}. A loyal subject.", "Welcome, child of {kingdom}.", "My people! It warms my heart to see you, {player}.", "Rise, {player}. You need not kneel... but you can.");
        put(m, "king_ruler", "Ah, my fellow ruler {player}. Shall we discuss the kingdom?", "{player}! Together we rule {kingdom}.", "The crown suits you, {player}.");
        put(m, "king_stranger", "Who dares approach the King of {kingdom}?", "Bow before me, stranger.", "State your business with the crown.");
        put(m, "king_enemy", "You... from {enemy}. You have courage, I'll give you that.", "An agent of {enemy}, in MY court?", "Tell your master {enemy} will kneel before {kingdom}.");
        put(m, "king_trespass", "Who let this stranger into my kingdom?!", "GUARDS! We have a visitor.", "You walk on royal land, {player}.");
        put(m, "king_enemy_spotted", "GUARDS! SEIZE THEM!", "An enemy of the crown! Arrest them!", "{enemy} dares send spies into {kingdom}?!", "Off with their head!");
        put(m, "king_warn", "My patience wears thin, stranger.", "Leave my lands before I lose my temper.", "The dungeon has room for one more.");
        put(m, "king_citizen_chat", "Taxes are due on Friday, {player}.", "I am thinking of building a bigger throne.", "Have you seen my crown? Oh, it's on my head.", "A king's work is never done.", "Tell the cooks I want cake.", "Is the kingdom happy, {player}? It had better be.");
        put(m, "king_ambient", "Heavy is the head that wears the crown.", "I should declare a holiday.", "Where is my royal advisor?", "Someone fetch me a golden apple.", "I am the greatest king {kingdom} has ever had.");
        put(m, "king_bot_hurt", "GUARDS! I'M UNDER ATTACK!", "You dare strike the KING?!", "TREASON! TREASON!", "Protect your king, you fools!");
        put(m, "king_bot_hits_player", "Kneel!", "The crown strikes back!", "You'll learn respect.");
        put(m, "king_bot_killed_player", "Let that be a lesson to all.", "Nobody defies the crown.", "Clean that up, guards.", "Such is the fate of traitors.");
        put(m, "king_dies", "My kingdom... my crown...", "Avenge... your king...", "{kingdom}... will endure...", "Who... will rule... now...");
        put(m, "king_raid", "DEFEND THE THRONE!", "{enemy} attacks my kingdom?! To arms!", "All soldiers, to the castle! Protect {kingdom}!", "They'll never take my crown!");
        put(m, "king_war_cry", "By royal decree, we march on {enemy}!", "{kingdom}, to war! {enemy} will kneel!", "Sound the horns! War has come!");
        put(m, "king_peace_reaction", "Peace with {enemy}... for now.", "Let it be known: {kingdom} is merciful.", "Lower your weapons. The crown has spoken.");
        put(m, "king_stealth_hear", "Guards... did you hear that?", "Someone is in my throne room...");
        put(m, "king_invisible_hit", "AN INVISIBLE ASSASSIN! GUARDS!", "Something struck the king!");
        put(m, "guard_protect_king", "PROTECT THE KING!", "Get away from His Majesty!", "Guards, surround the king!", "Nobody touches the king!");
        put(m, "guard_king_died", "THE KING IS DEAD!", "No... the king...", "Who will lead {kingdom} now?", "Avenge the king!");

        // ---------------- Walking (v5) ----------------
        add(m, "going_home", "Heading back.", "Back to my spot.", "That's enough fighting for now.", "Walking home.", "Time to go back.");
        add(m, "guard_going_home", "Back to my post.", "Returning to the patrol.", "Threat handled. Resuming patrol.", "Back on the walls.");
        add(m, "attacker_going_home", "Regrouping.", "Back to camp.", "Fall back, we'll hit them again later.");
        add(m, "king_going_home", "Return me to my throne.", "Enough. Back to the castle.", "The king must return to his court.");
        add(m, "guard_patrol", "East side clear.", "All quiet here.", "Checkpoint reached.", "Nothing suspicious.", "Walls look good.", "Keep moving.", "Gate is secure.", "No sign of {enemy}.");
        add(m, "wander", "Nice day for a walk.", "Just stretching my legs.", "Hmm, what's over here?", "Where did I leave my sword...", "Pretty quiet today.");
        add(m, "attacker_wander", "Waiting for orders...", "Sharpening my sword while I walk.", "When do we march?");
        add(m, "king_wander", "My kingdom looks splendid today.", "A king must inspect his lands.", "Hmm. This floor needs more gold.");

        // ---------------- Orders (v6) ----------------
        add(m, "order_ack", "On my way!", "Moving out.", "Got it.", "Going!", "Heading there now.");
        add(m, "guard_order_ack", "Yes, sir!", "Understood. Moving.", "Right away.", "On it, boss.");
        add(m, "attacker_order_ack", "Let's go!", "Forward march!", "Moving out, boys!");
        add(m, "king_order_ack", "Very well. I shall go.", "A king does not usually take orders... but fine.");
        add(m, "order_done", "In position.", "I'm here.", "Holding this spot.", "Arrived. What now?");
        add(m, "guard_order_done", "In position, sir.", "Post secured.", "Holding the line here.");
        add(m, "order_stuck", "I can't get through!", "Path's blocked, I'll wait here.", "Can't go any further.", "Not walking into that!");
        return m;
    }

    private static List<String> c(String... lines) {
        return new ArrayList<>(List.of(lines));
    }

    private static Map<String, List<List<String>>> defaultConversations() {
        Map<String, List<List<String>>> m = new LinkedHashMap<>();
        m.put("random", new ArrayList<>(List.of(
                c("A: {b}, you ever think about why we fight?", "B: no", "A: fair"),
                c("A: who took my golden apples", "B: not me", "A: {b} you have crumbs on your face", "B: ...not me"),
                c("A: bet I can beat you in a 1v1", "B: you lost to a zombie yesterday", "A: that zombie was cracked"),
                c("A: what's for dinner?", "B: steak", "C: steak again??", "B: you want rotten flesh instead?"),
                c("A: i got a new sword", "B: enchanted?", "A: ...no", "B: lol"),
                c("A: {b}, do you think {player} is good at pvp?", "B: honestly? kinda mid", "A: don't let them hear you"),
                c("A: my shift ends in like 3 days", "B: shifts don't end here", "A: oh."),
                c("A: has anyone seen my horse", "B: what horse", "A: exactly. it's gone."),
                c("A: i heard there's diamonds under spawn", "B: who told you that", "A: a villager", "B: villagers lie, {a}"),
                c("A: {b} why are you staring at that wall", "B: it looked at me first"),
                c("A: crystal pvp or sword pvp?", "B: sword. crystals are cheating", "C: crystals are skill", "B: crystals are cheating, {c}"),
                c("A: i keep hearing creepers at night", "B: that's me", "A: what", "B: i hiss when i'm bored"),
                c("A: if {player} ever gives us armor i'm gonna cry", "B: same"),
                c("A: do you think we're real?", "B: {a} please not this again"))));
        m.get("random").addAll(List.of(
                c("A: {b} i bet i can hold my breath longer than you", "B: we don't breathe", "A: ...i win then"),
                c("A: favourite block?", "B: obsidian", "C: dirt", "A: {c} why", "C: it's humble"),
                c("A: i had a dream last night", "B: bots don't dream", "A: it was about cake"),
                c("A: {b} you've got a creeper behind you", "B: WHAT", "A: jk", "B: not funny"),
                c("A: what would you do with a diamond", "B: sword", "A: boring", "B: what would you do", "A: eat it", "B: please don't"),
                c("A: if we win the next fight we get a raise", "B: we don't get paid", "A: then the raise is 0 times 2"),
                c("A: {player} looks strong today", "B: {player} looks hungry today", "C: {player} looks like they're about to hit us"),
                c("A: knock knock", "B: who's there", "A: creeper", "B: creeper wh-", "A: SSSSSS"),
                c("A: has anyone seen the end?", "B: of what", "A: the End. the dimension.", "B: oh. no. sounds dark."),
                c("A: i'm gonna build a house", "B: with what", "A: ...{b} can i borrow some blocks"),
                c("A: {b}, rate my combo", "B: 3 out of 10", "A: that's generous of you"),
                c("A: why does {player} always win", "B: hacks", "C: skill", "B: hacks.")));
        m.put("guard_random", new ArrayList<>(List.of(
                c("A: anything on the east wall?", "B: a chicken.", "A: suspicious chicken?", "B: very."),
                c("A: if {enemy} attacks tonight, I'm calling in sick", "B: you can't call in sick, we're guards", "A: watch me"),
                c("A: long live {kingdom}", "B: long live {kingdom}", "A: ...that's all I had"),
                c("A: {b}, did you lock the gate?", "B: ...yes", "A: did you though", "B: I'll go check"),
                c("A: heard {enemy} has spies everywhere", "B: spies? here?", "A: could be anyone", "B: could be YOU", "A: could be you!"),
                c("A: what's the password for the gate?", "B: it's 'password'", "A: that's terrible", "B: that's why nobody guesses it"),
                c("A: the king wants us to polish the walls", "B: the WALLS?", "A: the walls."),
                c("A: if {enemy} attacks, what's the plan?", "B: scream", "A: and then?", "B: scream louder"),
                c("A: change of shift?", "B: you just got here", "A: felt like hours", "B: it's been 2 minutes"),
                c("A: {b}, are you sleeping on duty?", "B: no", "A: your eyes are closed", "B: i'm resting them aggressively"),
                c("A: we should get a dog for the gate", "B: we have a wolf", "A: that's not a dog, that's {c}", "C: hey"))));
        m.put("attacker_random", new ArrayList<>(List.of(
                c("A: when are we raiding {enemy}?", "B: when the boss says so", "A: the boss is taking FOREVER"),
                c("A: i've been sharpening this sword for 3 days", "B: it's a wooden sword", "A: SHARPLY wooden"),
                c("A: what's the plan?", "B: run in, hit things", "A: i love this plan"),
                c("A: {enemy} walls are made of dirt lol", "B: so are ours", "A: ours is GOOD dirt"),
                c("A: for {kingdom}!", "B: we're not even fighting right now", "A: i'm practising"),
                c("A: how many {enemy} guards are there?", "B: like 3", "A: we can take 3", "B: 3 hundred", "A: ...oh"),
                c("A: what are you gonna loot first?", "B: their food", "A: not the diamonds?", "B: i'm hungry, {a}"),
                c("A: i'm writing a war song", "B: let's hear it", "A: 'we hit them, they fall'", "B: ...beautiful"),
                c("A: they say {enemy}'s king is scary", "B: they say our king is scary", "A: our king is scary"),
                c("A: if i die in battle, you can have my sword", "B: can i have it now", "A: no"))));
        m.put("king_court", new ArrayList<>(List.of(
                c("A: Guard! Report.", "B: All quiet, Your Majesty.", "A: Too quiet. Double the patrols.", "B: Yes, my king."),
                c("A: {b}, what news of {enemy}?", "B: Their army grows, sire.", "A: Then ours must grow faster.", "B: I'll tell the blacksmith."),
                c("A: I have decided to build a bigger castle.", "B: Bigger than the last one, sire?", "A: Bigger than the MOUNTAIN.", "B: ...of course, Your Majesty."),
                c("A: Who ate my royal cake?", "B: ...", "C: ...", "A: GUARDS. Arrest yourselves."),
                c("A: Am I a good king, {b}?", "B: The best, sire.", "A: You're just saying that.", "B: ...yes, sire."),
                c("A: Kneel before your king!", "B: *kneels*", "C: my knees hurt", "A: KNEEL, {c}."),
                c("A: Prepare the army. We march on {enemy} at dawn.", "B: Dawn, sire? That's very early.", "A: ...noon then."),
                c("A: {b}, fetch me my crown.", "B: It's on your head, Your Majesty.", "A: I knew that. I was testing you."),
                c("A: The people love me, yes?", "B: They wrote a song about you, sire.", "A: Is it a nice song?", "B: ...it rhymes."),
                c("A: When I was young, I defeated a hundred creepers.", "B: A hundred, sire?", "A: Well. Three. But they were big."))));
        m.put("stealth_hear", new ArrayList<>(List.of(
                c("A: {b}... did you hear something?", "B: hear what?", "A: footsteps.", "B: I don't hear anything."),
                c("A: did you hear that?", "B: yeah... what was that?", "A: I don't know. Stay close."),
                c("A: psst. {b}.", "B: what", "A: I think someone's here", "B: there's nobody here, {a}"),
                c("A: something just brushed past me", "B: probably the wind", "A: indoors?"),
                c("A: {b}, are you breathing loudly?", "B: no?", "A: then WHO IS"),
                c("A: did that door just open by itself?", "B: doors don't do that", "A: exactly."),
                c("A: {b}, something stepped on my foot", "B: i'm over here", "A: then who-", "B: stop it, you're scaring me"),
                c("A: i hear footsteps", "B: those are your footsteps", "A: i'm standing still, {b}"),
                c("A: is it just me or is it cold in here", "B: it's just you", "A: ...ghosts are cold"))));
        m.put("stealth_search", new ArrayList<>(List.of(
                c("A: okay that was definitely something", "B: spread out", "C: I'll check behind the walls"),
                c("A: someone's in here with us", "B: an invisible spy?", "A: from {enemy}, I bet", "B: check every corner!"),
                c("A: I swear something moved", "B: I saw it too", "A: on three, we swing. one... two..."),
                c("A: {b}, cover me", "B: covering. What are we looking for?", "A: nothing. literally nothing. that's the problem."),
                c("A: everyone swing your swords in the air", "B: why", "A: if we hit nothing, it's nothing. if we hit something, it's a spy"),
                c("A: there's a potion bottle on the floor", "B: an empty invisibility potion...", "A: they're HERE.", "C: search everywhere!"),
                c("A: I see footprints in the dust", "B: footprints of WHAT", "A: of nobody. that's the problem."))));
        m.put("stealth_relax", new ArrayList<>(List.of(
                c("A: ...I think it's gone", "B: told you. the wind.", "A: yeah... the wind."),
                c("A: false alarm?", "B: false alarm.", "A: still creeps me out"),
                c("A: we're getting paranoid", "B: you're getting paranoid", "A: you were scared too", "B: was not"),
                c("A: nothing here", "B: back to work then", "A: keep your eyes open though"),
                c("A: okay, I'm officially scared", "B: it was nothing, {a}", "A: that's what they always say in movies"),
                c("A: we should tell the captain", "B: tell him what? we heard nothing?", "A: ...good point"))));
        m.put("stealth_spotted", new ArrayList<>(List.of(
                c("A: THERE! I SEE THEM!", "B: GET THEM!"),
                c("A: INTRUDER!", "B: where?!", "A: RIGHT THERE! ATTACK!"),
                c("A: floating armor! it's a spy!", "B: SOUND THE ALARM!"))));
        m.put("reveal", new ArrayList<>(List.of(
                c("A: wait... {player}?!", "B: they were here the WHOLE time?!", "A: GET THEM!"),
                c("A: the potion wore off!", "B: it's {player}! I KNEW something was here!"))));
        m.put("invisible_chat", new ArrayList<>(List.of(
                c("A: ...{b}, did you say something?", "B: no. did you?", "A: no...", "B: then who"),
                c("A: WHO SAID THAT", "B: the voices are back", "A: there are no voices", "B: then who talked?!"))));
        return m;
    }
}
