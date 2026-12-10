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
        m.put("guard_random", new ArrayList<>(List.of(
                c("A: anything on the east wall?", "B: a chicken.", "A: suspicious chicken?", "B: very."),
                c("A: if {enemy} attacks tonight, I'm calling in sick", "B: you can't call in sick, we're guards", "A: watch me"),
                c("A: long live {kingdom}", "B: long live {kingdom}", "A: ...that's all I had"),
                c("A: {b}, did you lock the gate?", "B: ...yes", "A: did you though", "B: I'll go check"),
                c("A: heard {enemy} has spies everywhere", "B: spies? here?", "A: could be anyone", "B: could be YOU", "A: could be you!"))));
        m.put("attacker_random", new ArrayList<>(List.of(
                c("A: when are we raiding {enemy}?", "B: when the boss says so", "A: the boss is taking FOREVER"),
                c("A: i've been sharpening this sword for 3 days", "B: it's a wooden sword", "A: SHARPLY wooden"),
                c("A: what's the plan?", "B: run in, hit things", "A: i love this plan"),
                c("A: {enemy} walls are made of dirt lol", "B: so are ours", "A: ours is GOOD dirt"),
                c("A: for {kingdom}!", "B: we're not even fighting right now", "A: i'm practising"))));
        m.put("stealth_hear", new ArrayList<>(List.of(
                c("A: {b}... did you hear something?", "B: hear what?", "A: footsteps.", "B: I don't hear anything."),
                c("A: did you hear that?", "B: yeah... what was that?", "A: I don't know. Stay close."),
                c("A: psst. {b}.", "B: what", "A: I think someone's here", "B: there's nobody here, {a}"),
                c("A: something just brushed past me", "B: probably the wind", "A: indoors?"),
                c("A: {b}, are you breathing loudly?", "B: no?", "A: then WHO IS"))));
        m.put("stealth_search", new ArrayList<>(List.of(
                c("A: okay that was definitely something", "B: spread out", "C: I'll check behind the walls"),
                c("A: someone's in here with us", "B: an invisible spy?", "A: from {enemy}, I bet", "B: check every corner!"),
                c("A: I swear something moved", "B: I saw it too", "A: on three, we swing. one... two..."),
                c("A: {b}, cover me", "B: covering. What are we looking for?", "A: nothing. literally nothing. that's the problem."))));
        m.put("stealth_relax", new ArrayList<>(List.of(
                c("A: ...I think it's gone", "B: told you. the wind.", "A: yeah... the wind."),
                c("A: false alarm?", "B: false alarm.", "A: still creeps me out"),
                c("A: we're getting paranoid", "B: you're getting paranoid", "A: you were scared too", "B: was not"),
                c("A: nothing here", "B: back to work then", "A: keep your eyes open though"))));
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
