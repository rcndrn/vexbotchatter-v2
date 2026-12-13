# VexBot Chatter (Fabric 1.21.11)

An add-on for **VexBot**. It makes the bots talk in chat depending on what you're doing.

## Build the .jar
You need **Java 21** (JDK) installed.

1. Unzip this folder.
2. Open a terminal in it and run:
   - Windows: `gradlew.bat build`
   - Mac/Linux: `./gradlew build`
3. The first build downloads Minecraft and Fabric, so it takes a few minutes.
4. Your mod is in `build/libs/vexbot-chatter-1.8.0.jar`. Don't use the `-sources` jar.

Put that jar in your `mods` folder next to **VexBot** and **Fabric API**.

If the build says a version can't be found, open `gradle.properties` and swap in the current
1.21.11 versions from https://fabricmc.net/develop.

## What the bots react to
- Greeting you when they first see you, plus random ambient chatter
- Crouching, sprinting, swimming, being in lava or on fire
- Eating, eating golden apples, drinking potions
- Drawing a bow, holding a crossbow, blocking with a shield
- Taking out a sword or axe, mace falling, crystal and anchor PvP, totem in your offhand
- Low health, going AFK and coming back, entering the Nether or the End
- Mining, finding diamonds or ancient debris
- Getting hit, hitting you, killing you ("gg ez"), dying to you ("lag!!"), you dying, you respawning
- Chat: reacts to gg, ez, hi, questions and insults, and answers you when you say a bot's name or "bot"

## Commands
- `/vexchat on` / `/vexchat off`: turn the talking on or off
- `/vexchat reload`: reload the config after you edit it
- `/vexchat test <category>`: make the nearest bot say a line, e.g. `/vexchat test bot_killed_player`
- `/vexchat debug`: list mobs and players near you and show which ones count as bots
- `/vexchat tag <entities>`: force entities to count as bots, e.g. `/vexchat tag @e[distance=..5,type=!player]`
- `/vexchat untag <entities>`: undo that

## Change what they say
Edit `config/vexchat.json` (it's created the first time you launch), then run `/vexchat reload`.
Each category has a list of lines. You can use these placeholders:
- `{player}`: your name
- `{bot}`: the bot's name
- `{item}`: what you're holding

You can also change `talkRange`, the cooldowns, `ambientChance`, `afkSeconds` and `nameColor`.

## If the bots don't talk
VexBot is closed source, so this mod guesses which entities are VexBot bots. It checks the
entity type, the class, and fake-player connections for "vexbot". If the guess misses:
1. Stand near a bot and run `/vexchat debug`.
2. If the bot doesn't say `BOT`, run `/vexchat tag @e[distance=..5,type=!player]` (or `@p` if the bot is a fake player),
   or put the bot's name in `extraBotNames` in the config.

## Kingdoms: guards and attackers (Unstable SMP style)
You can turn bots into the army of a civilisation. **Guards** protect a kingdom's land, and **attackers** raid other kingdoms.

### Setup
1. Stand in the middle of your base and run `/vexchat kingdom create Orion gold 80`
   (name, colour, radius in blocks). Everything within 80 blocks belongs to Orion.
2. Join it yourself with `/vexchat kingdom join Orion`, or add a friend with `/vexchat kingdom join Orion Steve`.
3. Make a rival kingdom somewhere else, e.g. `/vexchat kingdom create Vexia red 60`.
4. Assign roles to bots (they also count as bots automatically after this):
   - `/vexchat kingdom guard Orion @e[distance=..10,type=!player]`
   - `/vexchat kingdom attacker Vexia @e[distance=..10,type=!player]`
   - If VexBot bots are fake players, use their names instead, e.g. `/vexchat kingdom guard Orion Bot1`.
5. Declare war: `/vexchat kingdom war Vexia Orion`. Make peace again with `/vexchat kingdom peace Vexia Orion`.

### What happens
- You get a "Now entering Orion" message when you cross a border.
- Guards greet citizens ("Welcome home"), yell HALT at strangers, and sound the alarm when someone from an enemy kingdom walks in.
- Attackers hype up their own citizens and threaten enemies.
- When attackers walk onto another kingdom's land, the server announces "Vexia is raiding Orion!". The attackers shout war cries and that kingdom's guards yell "RAID! DEFEND THE WALLS!".
- Declaring war broadcasts the war, and bots from both sides shout battle cries.
- Bot chat shows their kingdom: `[Orion] Guard <Bot1> HALT!` or `[Vexia] ⚔ <Bot2> FOR Vexia!!`
- All the normal reactions still work, but with role versions. A guard says "Who said you could mine in Orion?" instead of "find anything good?".

Other commands: `/vexchat kingdom list`, `/vexchat kingdom leave`, `/vexchat kingdom unassign <bots>`, `/vexchat kingdom delete <name>`.

### Making them actually fight
This mod only controls what bots *say*. Who they fight is still up to VexBot. Use VexBot teams to match the roles:
- Put your guards in one VexBot team that targets the enemy players.
- Put your attackers in another team that targets the rival kingdom's players.

### Editing the lines
In `config/vexchat.json`, any category can get a `guard_...` or `attacker_...` version. Those bots use it first.
Kingdom lines can also use `{kingdom}` (the bot's kingdom) and `{enemy}` (the rival kingdom).
Kingdoms are saved in `config/vexchat_kingdoms.json`.

## Secret missions and stealth
Drink an invisibility potion (or start a mission) and the bots can't see you, but they can **hear** you.
While you're invisible near bots, a **suspicion meter** shows on your action bar:

| Suspicion | What the bots do |
|---|---|
| Hidden | Nothing, they have no idea |
| 25+ | "{b}... did you hear something?" "Hear what?" |
| 60+ | They start searching: "Someone's in here with us. Check every corner!" |
| 100 | **SPOTTED!** "THERE! I SEE THEM!" |

**What makes noise:** being close to them, sprinting, standing right next to them, eating, mining, hitting them ("WHO HIT ME?!") and typing in chat ("WHO SAID THAT?!").
**What gets you seen:** wearing armour ("Is that... FLOATING ARMOR?") and holding items.
**How to stay hidden:** sneak, keep your distance, take your armour off and keep your hands empty. Suspicion drops when you're quiet, and the bots relax: "Must've been the wind."
If your invisibility wears off while they're suspicious, they react: "Wait... Steve?! They were here the WHOLE time?!"

### Missions
1. Stand where the spy has to get to (the enemy's throne room, a chest, and so on) and run `/vexchat mission settarget`.
2. Run `/vexchat mission start` (or `/vexchat mission start Steve 180` for 180 seconds of invisibility).
3. You get the title **SECRET MISSION**, invisibility with no particles, and "Target: 42m" on your action bar.
4. Reach within 3 blocks of the target for **MISSION COMPLETE**. If you get spotted or your invisibility runs out, it's **MISSION FAILED**.

`/vexchat mission stop` cancels it.

## Bots talking to each other
When 2 or more bots are near you, they sometimes start their own conversations:
> <Bot1> who took my golden apples
> <Bot2> not me
> <Bot1> Bot2 you have crumbs on your face
> <Bot2> ...not me

Guards of the same kingdom talk about guard duty, and attackers talk about raids.
Add your own in the `conversations` section of `config/vexchat.json`. Start each line with `A:`, `B:` or `C:` for who says it, and use `{a}` `{b}` `{c}` for their names.
`conversationChance` and `conversationCooldownSeconds` control how often they chat.

## Sync VexBot teams with kingdoms
Link a VexBot team to a kingdom, and every bot from that team automatically joins it as a guard or attacker, including bots you spawn later.

```
/vexchat kingdom link Knights Orion guard
/vexchat kingdom link Raiders Vexia attacker
```
- Use the VexBot team name exactly as you made it with `/vexbot createteam <name>`. Put names with spaces in quotes: `"Red Army"`.
- Within 2 seconds, chat shows `+5 guards joined Orion`.
- If a bot is moved to an unlinked team, it leaves the kingdom again. Bots you assigned by hand are never touched.
- `/vexchat kingdom links` lists all links, and `/vexchat kingdom unlink Knights` removes one.

**Not working?** Stand next to a bot and run `/vexchat debug`. It shows `team=...` for each bot.
- If it shows the team name, link that exact name.
- If it shows `team=none`, the mod can't see VexBot's team data. Send the debug output to get it fixed.

## Kings and rulers
**King bots:** make a bot the king of a kingdom:
```
/vexchat kingdom king Orion <bot>
```
or link a whole VexBot team: `/vexchat kingdom link Royals Orion king`.
- The king's chat tag is `[Orion] ♔ King <Name>` in gold.
- He greets his subjects ("Rise, Steve. You need not kneel... but you can."), questions strangers, and yells "GUARDS! SEIZE THEM!" at enemies.
- If anyone attacks him, he shouts "TREASON!" and nearby guards answer "PROTECT THE KING!".
- If he dies, the whole server sees "The King of Orion has been slain by ...!" and his guards cry "THE KING IS DEAD!".
- He holds court with his guards: "Who ate my royal cake?" "..." "GUARDS. Arrest yourselves."
- He speaks first when war is declared ("By royal decree, we march on Vexia!") and shouts "DEFEND THE THRONE!" during raids.

**Player rulers:** crown yourself or a friend:
```
/vexchat kingdom crown Orion Steve
```
Guards then greet you with "ALL HAIL Steve, RULER OF Orion!" and call you "Your Majesty", and attackers ask for your orders.
`/vexchat kingdom uncrown Orion` removes the crown.

## Updating your lines
When you update the mod, new lines are added to your existing `config/vexchat.json` automatically, and your own edits are kept.

## Spawn mode (always works)
Choose which kingdom and role new bots get, then spawn them with VexBot:
```
/vexchat kingdom spawnmode Vexia attacker
   ...spawn your 30 enemy bots with VexBot...
/vexchat kingdom spawnmode off
```
Every bot that appears while spawn mode is on joins that kingdom. Bots that already existed aren't affected.
Switch modes between teams: `spawnmode Orion guard`, spawn your guards, then `spawnmode Vexia attacker`, spawn the enemies, then `spawnmode off`.

## Team links with VexBot's own teams
VexBot keeps its teams inside its own memory, not on the bots. `/vexchat kingdom link` searches VexBot's data for them.
Run `/vexchat vexbotscan` to see which teams and bots the mod found. If it finds nothing, use spawn mode instead.

## Walking around (patrols, wandering, going home)
Bots in a kingdom walk around whenever they aren't fighting:
- **Guards patrol.** They walk a route around their kingdom, stop at each point, and sometimes report ("East side clear.").
- **Everyone else wanders** near their home spot. Kings stay close to their throne.
- **After a fight**, every bot walks back home first ("Back to my post.").

While a bot is fighting, VexBot is fully in charge. The mod only moves a bot when all of these are true:
- It hasn't hit anyone or been hit in the last 8 seconds.
- VexBot isn't targeting anyone.
- No **non-citizen** player and no enemy kingdom bot is within 12 blocks.

So to watch your own guards walk around, join their kingdom first: `/vexchat kingdom join Orion`.

### Patrol routes
By default, guards walk a ring around the kingdom. To give them your own route (along your walls, for example):
1. Stand at the first spot and run `/vexchat patrol add Orion`.
2. Walk to the next spot and run it again. Repeat all the way around.
3. Guards walk the points in order and loop back to the start.

`/vexchat patrol list Orion` shows the route, and `/vexchat patrol clear Orion` goes back to the ring.

### Commands
- `/vexchat move on` / `off`: turn walking on or off for everyone.
- `/vexchat move stay <bots>`: these bots stand still, like a throne guard. `/vexchat move free <bots>` undoes it.
- `/vexchat move sethome <bots>`: their home becomes where you're standing, and they walk there.
- `/vexchat move debug`: shows what each nearby bot is doing and why, e.g. `Bot1: fight - stranger nearby (Steve)`.

### Settings (config/vexchat.json)
- `walkSpeed`: 0.16 is a walk, 0.25 is about sprint speed.
- `wanderRadius`: how far bots wander from home, in blocks.
- `combatCooldownSeconds`: how long after a fight before they start walking again.
- `strangerRange`: how close an outsider has to be before bots stop and stand ready.
- `wanderUnassigned`: set to `true` so bots without a kingdom wander too.

Note: this is experimental. VexBot also moves its bots, so if they twitch or stand still, check `/vexchat move debug`.

### Ordering bots to walk somewhere
- `/vexchat move here <bots>`: walk to where you're standing.
- `/vexchat move goto <bots> <x> <y> <z>`: walk to those coordinates. `~` works too, e.g. `~ ~ ~50`.
- `/vexchat move walk <bots> north 30`: walk 30 blocks north. You can also use `south`, `east` or `west`.
- `/vexchat move walk <bots> forward 50`: walk 50 blocks in the direction **you're looking**.

Examples:
```
/vexchat move walk @e[tag=vexbot,distance=..10] forward 40
/vexchat move here CleverOak
```
Bots answer ("Yes, sir!", "Moving out!"), walk there, and **hold that spot** ("In position.") until you run `/vexchat move free <bots>`.
Orders work even if you aren't in their kingdom and even for bots with no kingdom. If a fight breaks out on the way, VexBot takes over, and the bot carries on afterwards.
If the path is blocked by lava, a cliff or a wall it can't climb, the bot stops and says so ("Path's blocked, I'll wait here.").

## Recorded roads (walk it once, bots follow it)
Roads made of lots of different blocks? No problem. Bots follow where **you** walked, not the blocks.

1. Stand at the start of the road and run `/vexchat roads record main`.
2. Walk, sprint or fly along the road. Green sparkles show where points are dropped: one every 4 blocks, plus extra on bends.
3. Run `/vexchat roads stop`.
   - If you end near where you started, the route is a **loop**.
   - Otherwise the bots walk it **there and back**.
4. Give it to bots: `/vexchat roads assign main @e[tag=vexbot,distance=..15]`.

Bots walk the route smoothly, pause now and then to look around ("All quiet here."), and walk back onto it after a fight.
Bots don't need a kingdom to walk a route.

Other commands:
- `/vexchat roads show main`: sparkles along the whole route.
- `/vexchat roads list`: all your routes.
- `/vexchat roads unassign <bots>`: take bots off their route.
- `/vexchat roads delete main`: delete a route.

Routes are saved in `config/vexchat_routes.json`.
