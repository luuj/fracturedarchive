package net.runelite.client.plugins.fracturedarchive.dagonhaitrio;

import java.util.Set;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.AnimationChanged;
import net.runelite.api.events.OverheadTextChanged;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.plugins.fracturedarchive.Encounter;
import net.runelite.client.plugins.fracturedarchive.EncounterOverlay;
import net.runelite.client.plugins.fracturedarchive.FracturedArchiveConfig;

/**
 * Dagon'hai Trio. Fourth encounter, paired with Xarth.
 */
@Singleton
public class DagonhaiTrio extends Encounter
{
	// Tracks the leader. Related: TFA_DAGONHAI_MINION_1/2 (+ _UNSHIELDED), TFA_DAGONHAI_FOCUS, TFA_DAGONHAI_DEMON, TFA_DAGONHAI_RIFT
	private static final Set<Integer> BOSS_IDS = Set.of(NpcID.TFA_DAGONHAI_LEADER, NpcID.TFA_DAGONHAI_LEADER_UNSHIELDED);
	// TODO: map region ID isn't in the game data; read it in game (Developer Tools > Location) if needed.
	static final int REGION_ID = -1;

	@Inject
	private DagonhaiTrioOverlay overlay;

	/** The fight's NPCs: while any is around, the fight's going. */
	private static final Set<Integer> FIGHT_IDS = Set.of(NpcID.TFA_DAGONHAI_LEADER, NpcID.TFA_DAGONHAI_LEADER_UNSHIELDED,
		NpcID.TFA_DAGONHAI_MINION_1, NpcID.TFA_DAGONHAI_MINION_1_UNSHIELDED, NpcID.TFA_DAGONHAI_MINION_2,
		NpcID.TFA_DAGONHAI_MINION_2_UNSHIELDED, NpcID.TFA_DAGONHAI_FOCUS, NpcID.TFA_DAGONHAI_DEMON, NpcID.TFA_DAGONHAI_RIFT);
	/** Any of the fight's NPCs is around (checked every tick). */
	private boolean fightPresent;

	@Inject
	protected DagonhaiTrio(FracturedArchiveConfig config)
	{
		super(config);
	}


	/** The three wizards (the elder and the two monks, shielded or not). */
	static final Set<Integer> WIZARD_IDS = Set.of(NpcID.TFA_DAGONHAI_LEADER, NpcID.TFA_DAGONHAI_LEADER_UNSHIELDED,
		NpcID.TFA_DAGONHAI_MINION_1, NpcID.TFA_DAGONHAI_MINION_1_UNSHIELDED, NpcID.TFA_DAGONHAI_MINION_2,
		NpcID.TFA_DAGONHAI_MINION_2_UNSHIELDED);

	enum Element
	{
		FIRE, WATER, AIR, EARTH
	}

	enum God
	{
		ZAMORAK, BANDOS, SARADOMIN
	}

	/**
	 * What each wizard is doing and since when. They're told by what they yell; the highlight goes
	 * when the wizard is stunned ("Argh!"), the tome is blocked ("Curse you!"), it says something
	 * else, or when it would have finished: a channel completes 18 ticks after the yell, and a
	 * tome is blocked 4 ticks after it (8 allowed, for one that isn't blocked).
	 */
	private static final int CHANNEL_TICKS = 18;
	private static final int INCANTATION_TICKS = 8;
	/** "What have we here?": an incantation's coming (the god is called 3 ticks later). */
	private static final int WARNING_TICKS = 5;
	private final java.util.Map<net.runelite.api.NPC, Integer> warnings = new java.util.HashMap<>();

	java.util.Set<net.runelite.api.NPC> getIncantationWarnings()
	{
		int tick = client.getTickCount();
		warnings.entrySet().removeIf(e -> tick - e.getValue() >= WARNING_TICKS || e.getKey().isDead());
		return warnings.keySet();
	}
	private final java.util.Map<net.runelite.api.NPC, Element> channels = new java.util.HashMap<>();
	private final java.util.Map<net.runelite.api.NPC, God> incantations = new java.util.HashMap<>();
	private final java.util.Map<net.runelite.api.NPC, Integer> startTicks = new java.util.HashMap<>();

	java.util.Map<net.runelite.api.NPC, Element> getChannels()
	{
		expire();
		return channels;
	}

	java.util.Map<net.runelite.api.NPC, God> getIncantations()
	{
		expire();
		return incantations;
	}

	private void expire()
	{
		int tick = client.getTickCount();
		startTicks.entrySet().removeIf(e ->
		{
			int limit = incantations.containsKey(e.getKey()) ? INCANTATION_TICKS : CHANNEL_TICKS;
			if (tick - e.getValue() >= limit || e.getKey().isDead())
			{
				channels.remove(e.getKey());
				incantations.remove(e.getKey());
				return true;
			}
			return false;
		});
	}

	/**
	 * The monks' god chants run on a clock from "Ritual time!": the first 26 ticks after it, then
	 * one every 50 ticks, the monks taking turns (the one who said "Ritual time!" first) and the
	 * gods going Zamorak, Bandos, Saradomin. Each chant heard puts the clock back in step; one
	 * that's missed (more than 3 ticks late) is skipped over as if it happened.
	 */
	private static final int FIRST_CHANT_TICKS = 26;
	private static final int CHANT_GAP = 50;
	private static final int CHANT_LATE = 3;
	private int chantTick = -1;
	private God chantGod;
	private int chantMonkId;

	/** The monk who'll chant next (null if not known), the god, and the ticks until it. */
	net.runelite.api.NPC getChantMonk()
	{
		if (chantTick < 0 || chantTick - client.getTickCount() <= 0)
		{
			return null;
		}
		net.runelite.api.WorldView wv = client.getTopLevelWorldView();
		if (wv != null)
		{
			for (net.runelite.api.NPC npc : wv.npcs())
			{
				// Only while shielded: once the ritual's done (or they're broken) there are no more chants
				if (npc.getId() == chantMonkId && !npc.isDead())
				{
					return npc;
				}
			}
		}
		return null;
	}

	God getChantGod()
	{
		return chantGod;
	}

	int getChantTicks()
	{
		return chantTick - client.getTickCount();
	}

	private static God nextGod(God god)
	{
		return god == God.ZAMORAK ? God.BANDOS : god == God.BANDOS ? God.SARADOMIN : God.ZAMORAK;
	}

	private static int otherMonk(int id)
	{
		return id == NpcID.TFA_DAGONHAI_MINION_1 ? NpcID.TFA_DAGONHAI_MINION_2 : NpcID.TFA_DAGONHAI_MINION_1;
	}

	/**
	 * Element surges ("I'll feed the flames!" etc.) also run on clocks from "Ritual time!":
	 * - each monk on its own clock, every 100 ticks: the one who didn't say it 35 ticks after it,
	 *   the other 85 (so between them one every 50);
	 * - the elder: 10 ticks after it, then every 51.
	 * When a wizard's shield is broken ("The power of Zamorak protects us!") it's stunned for 5
	 * ticks, and its surge due in that time waits for it (and its clock stays that much later).
	 * Each surge heard puts its clock back in step; a missed one is skipped over.
	 */
	private static final int FIRST_MONK_SURGE_TICKS = 35;
	private static final int SECOND_MONK_SURGE_TICKS = 85;
	private static final int MONK_SURGE_GAP = 100;
	private static final int FIRST_ELDER_SURGE_TICKS = 10;
	private static final int ELDER_SURGE_GAP = 51;
	private static final int STUN_TICKS = 5;
	/** Each monk's next surge (by NPC id; -1 = not known). */
	private final java.util.Map<Integer, Integer> monkSurgeTicks = new java.util.HashMap<>();
	private int elderSurgeTick = -1;

	/** The monk whose surge is next of the two (-1 if not known). */
	private int nextSurgeMonkId()
	{
		int tick = client.getTickCount();
		int best = -1;
		for (java.util.Map.Entry<Integer, Integer> e : monkSurgeTicks.entrySet())
		{
			if (e.getValue() - tick > 0 && (best < 0 || e.getValue() < monkSurgeTicks.get(best)))
			{
				best = e.getKey();
			}
		}
		return best;
	}

	/** The monk who'll call the next element (null if not known). */
	net.runelite.api.NPC getSurgeMonk()
	{
		int id = nextSurgeMonkId();
		return id < 0 ? null : findNpc(id);
	}

	int getMonkSurgeTicks()
	{
		int id = nextSurgeMonkId();
		return id < 0 ? 0 : monkSurgeTicks.get(id) - client.getTickCount();
	}

	/** The elder, while his next element's coming (null if not known). */
	net.runelite.api.NPC getSurgeElder()
	{
		return elderSurgeTick - client.getTickCount() > 0 ? findNpc(NpcID.TFA_DAGONHAI_LEADER) : null;
	}

	int getElderSurgeTicks()
	{
		return elderSurgeTick - client.getTickCount();
	}

	/** The (shielded) wizard with this id: none once the ritual's done or they're broken. */
	private net.runelite.api.NPC findNpc(int id)
	{
		net.runelite.api.WorldView wv = client.getTopLevelWorldView();
		if (wv != null)
		{
			for (net.runelite.api.NPC npc : wv.npcs())
			{
				if (npc.getId() == id && !npc.isDead())
				{
					return npc;
				}
			}
		}
		return null;
	}

	/**
	 * The cauldron walks clockwise from corner to corner of its square, setting off 33 ticks after
	 * "Ritual time!" and then every 50 (2 ticks before each monk surge). It sometimes moves on early
	 * when it's filled, but the next set-off stays on the clock.
	 */
	private static final int FIRST_CAULDRON_MOVE_TICKS = 33;
	private static final int CAULDRON_MOVE_GAP = 50;
	private int ritualTick = -1;

	/** The cauldron (null if not there or the clock isn't known). */
	net.runelite.api.NPC getCauldron()
	{
		return ritualTick >= 0 ? findNpc(NpcID.TFA_DAGONHAI_FOCUS) : null;
	}

	/** Ticks until the cauldron sets off for its next corner (1 to 50). */
	int getCauldronTicks()
	{
		int sinceFirst = client.getTickCount() - (ritualTick + FIRST_CAULDRON_MOVE_TICKS);
		if (sinceFirst < 0)
		{
			return -sinceFirst;
		}
		int left = CAULDRON_MOVE_GAP - sinceFirst % CAULDRON_MOVE_GAP;
		return left;
	}

	/** The imp portals in the corners. */
	/**
	 * Where the rifts open, by corner, as offsets from where the cauldron spawns (the same in every
	 * fight). Each shield break opens one corner's rifts, going clockwise from the first (north-east
	 * or south-east): two rifts the first three times, three the fourth time (the extra one is only
	 * known for north-east and north-west, the only corners a 4th break has landed on).
	 */
	private static final int[][][] RIFT_OFFSETS = {
		{{4, 10}, {6, 9}},   // NE
		{{10, -2}, {9, -4}}, // SE
		{{-4, -6}, {-2, -8}}, // SW
		{{-9, 3}, {-7, 5}},  // NW
	};
	private static final int[][] FOURTH_RIFT_OFFSETS = {{6, 8}, null, null, {-8, 2}};
	private static final int RIFT_BREAKS = 4;
	/** Where the cauldron spawned this fight (null = not seen). */
	private net.runelite.api.coords.WorldPoint cauldronSpawn;
	/** Corner of the last rifts (0 NE, 1 SE, 2 SW, 3 NW; -1 none yet) and how many times they've opened. */
	private int riftCorner = -1;
	private int riftOpenings;
	private int riftTick = -1;

	/** Where the next rifts will open (empty if not known, still open, or no more to come). */
	java.util.List<net.runelite.api.coords.WorldPoint> getNextRifts()
	{
		java.util.List<net.runelite.api.coords.WorldPoint> next = new java.util.ArrayList<>();
		if (cauldronSpawn == null || riftCorner < 0 || riftOpenings >= RIFT_BREAKS || !getPortals().isEmpty())
		{
			return next;
		}
		int corner = (riftCorner + 1) % 4;
		for (int[] o : RIFT_OFFSETS[corner])
		{
			next.add(cauldronSpawn.dx(o[0]).dy(o[1]));
		}
		int[] fourth = FOURTH_RIFT_OFFSETS[corner];
		if (riftOpenings == RIFT_BREAKS - 1 && fourth != null)
		{
			next.add(cauldronSpawn.dx(fourth[0]).dy(fourth[1]));
		}
		return next;
	}

	@Override
	public void onNpcSpawned(net.runelite.api.events.NpcSpawned event)
	{
		super.onNpcSpawned(event);
		net.runelite.api.NPC npc = event.getNpc();
		if (npc.getId() == NpcID.TFA_DAGONHAI_FOCUS)
		{
			// A new attempt: the rifts start over
			cauldronSpawn = npc.getWorldLocation();
			riftCorner = -1;
			riftOpenings = 0;
			riftTick = -1;
		}
		else if (npc.getId() == NpcID.TFA_DAGONHAI_RIFT && cauldronSpawn != null)
		{
			int tick = client.getTickCount();
			if (tick != riftTick)
			{
				// The rifts of one break all open on the same tick: which corner from where they are
				riftTick = tick;
				riftOpenings++;
				int dx = npc.getWorldLocation().getX() - cauldronSpawn.getX();
				int dy = npc.getWorldLocation().getY() - cauldronSpawn.getY();
				riftCorner = dx > 0 ? (dy > 0 ? 0 : 1) : (dy > 0 ? 3 : 2);
			}
		}
	}

	java.util.List<net.runelite.api.NPC> getPortals()
	{
		java.util.List<net.runelite.api.NPC> portals = new java.util.ArrayList<>();
		net.runelite.api.WorldView wv = client.getTopLevelWorldView();
		if (wv != null)
		{
			for (net.runelite.api.NPC npc : wv.npcs())
			{
				if (npc.getId() == NpcID.TFA_DAGONHAI_RIFT && !npc.isDead())
				{
					portals.add(npc);
				}
			}
		}
		return portals;
	}

	/**
	 * The elder's attacks: ranged (14593) or magic (14597) every 5 ticks, hitting 5 ticks after the
	 * animation (thrown 2 ticks in, 3 ticks to land).
	 */
	private static final int ELDER_ATTACK_TICKS = 5;
	private int elderAttackTick = -1;
	private boolean elderMagic;

	/** Ticks until the elder's attack lands (0 = none). */
	int getElderTicks()
	{
		if (elderAttackTick < 0)
		{
			return 0;
		}
		return Math.max(0, ELDER_ATTACK_TICKS - (client.getTickCount() - elderAttackTick));
	}

	boolean isElderMagic()
	{
		return elderMagic;
	}

	/** The elder's magic and ranged projectiles. */
	private static final int ELDER_MAGIC_PROJECTILE = 1459;
	private static final int ELDER_RANGED_PROJECTILE = 4071;

	/** The elder's projectiles aimed at you, and whether each is his magic one (else ranged). */
	private final java.util.Map<net.runelite.api.Projectile, Boolean> elderProjectiles = new java.util.WeakHashMap<>();

	java.util.Map<net.runelite.api.Projectile, Boolean> getElderProjectiles()
	{
		elderProjectiles.keySet().removeIf(p -> p.getRemainingCycles() <= 0);
		return elderProjectiles;
	}

	/** In the fight: the elder's up, or the room's NPCs are still around. */
	boolean isFightActive()
	{
		return isActive() || fightPresent;
	}

	private void handleYell(net.runelite.api.NPC npc, String text)
	{
		Element element = null;
		God god = null;
		String t = text.toLowerCase();
		if (t.contains("feed the flames"))
		{
			element = Element.FIRE;
		}
		else if (t.contains("guide the flow"))
		{
			element = Element.WATER;
		}
		else if (t.contains("focus the winds"))
		{
			element = Element.AIR;
		}
		else if (t.contains("strengthen the bond"))
		{
			element = Element.EARTH;
		}
		else if (t.contains("zamorak fuels") || t.contains("zamorak empowers"))
		{
			god = God.ZAMORAK;
		}
		else if (t.contains("bandosian strength"))
		{
			god = God.BANDOS;
		}
		else if (t.contains("saradominist zeal"))
		{
			god = God.SARADOMIN;
		}

		int tick = client.getTickCount();
		if (t.contains("ritual time"))
		{
			chantTick = tick + FIRST_CHANT_TICKS;
			chantGod = God.ZAMORAK;
			chantMonkId = npc.getId();
			ritualTick = tick;
			monkSurgeTicks.clear();
			monkSurgeTicks.put(otherMonk(npc.getId()), tick + FIRST_MONK_SURGE_TICKS);
			monkSurgeTicks.put(npc.getId(), tick + SECOND_MONK_SURGE_TICKS);
			elderSurgeTick = tick + FIRST_ELDER_SURGE_TICKS;
		}
		else if (element != null && (npc.getId() == NpcID.TFA_DAGONHAI_MINION_1 || npc.getId() == NpcID.TFA_DAGONHAI_MINION_2))
		{
			monkSurgeTicks.put(npc.getId(), tick + MONK_SURGE_GAP);
		}
		else if (element != null && npc.getId() == NpcID.TFA_DAGONHAI_LEADER)
		{
			elderSurgeTick = tick + ELDER_SURGE_GAP;
		}
		else if (t.contains("power of zamorak protects"))
		{
			// Shield broken, stunned: a surge due meanwhile waits until it's up again
			if (npc.getId() == NpcID.TFA_DAGONHAI_LEADER && elderSurgeTick >= 0 && elderSurgeTick < tick + STUN_TICKS)
			{
				elderSurgeTick = tick + STUN_TICKS;
			}
			Integer due = monkSurgeTicks.get(npc.getId());
			if (due != null && due < tick + STUN_TICKS)
			{
				monkSurgeTicks.put(npc.getId(), tick + STUN_TICKS);
			}
		}
		else if (god != null && (npc.getId() == NpcID.TFA_DAGONHAI_MINION_1 || npc.getId() == NpcID.TFA_DAGONHAI_MINION_2))
		{
			// A chant: the next is the other monk's, the next god, 50 ticks on. Counted from when it
			// was due, not when it came: one held up by a stun (3 ticks late) doesn't move the next
			int now = client.getTickCount();
			chantTick = (chantTick >= 0 && Math.abs(now - chantTick) <= CHANT_LATE ? chantTick : now) + CHANT_GAP;
			chantGod = nextGod(god);
			chantMonkId = otherMonk(npc.getId());
		}

		if (element != null)
		{
			incantations.remove(npc);
			channels.put(npc, element);
			startTicks.put(npc, client.getTickCount());
		}
		else if (god != null)
		{
			warnings.remove(npc);
			channels.remove(npc);
			incantations.put(npc, god);
			startTicks.put(npc, client.getTickCount());
		}
		else if (t.contains("what have we here"))
		{
			warnings.put(npc, client.getTickCount());
		}
		else if (t.contains("argh") || t.contains("curse you"))
		{
			// Stunned by the matching element, or the tome was blocked
			channels.remove(npc);
			incantations.remove(npc);
			startTicks.remove(npc);
		}
	}

	@Override
	protected Set<Integer> bossIds()
	{
		return BOSS_IDS;
	}

	@Override
	protected EncounterOverlay overlay()
	{
		return overlay;
	}

	@Override
	protected void reset()
	{
		super.reset();
	}

	@Override
	public void unload()
	{
		super.unload();
		fightPresent = false;
		channels.clear();
		incantations.clear();
		startTicks.clear();
		warnings.clear();
		elderProjectiles.clear();
		chantTick = -1;
		monkSurgeTicks.clear();
		elderSurgeTick = -1;
		ritualTick = -1;
		cauldronSpawn = null;
		riftCorner = -1;
		riftOpenings = 0;
		riftTick = -1;
	}

	@Override
	public void onGameTick(GameTick event)
	{
		fightPresent = isFightNpcPresent();
		int tick = client.getTickCount();
		if (!fightPresent)
		{
			chantTick = -1;
			monkSurgeTicks.clear();
			elderSurgeTick = -1;
			ritualTick = -1;
		}
		else
		{
			// Didn't hear one: carry on as if it happened
			if (chantTick >= 0 && tick > chantTick + CHANT_LATE)
			{
				chantTick += CHANT_GAP;
				chantGod = nextGod(chantGod);
				chantMonkId = otherMonk(chantMonkId);
			}
			monkSurgeTicks.replaceAll((id, due) -> tick > due + CHANT_LATE ? due + MONK_SURGE_GAP : due);
			if (elderSurgeTick >= 0 && tick > elderSurgeTick + CHANT_LATE)
			{
				elderSurgeTick += ELDER_SURGE_GAP;
			}
		}
	}

	@Override
	public void onAnimationChanged(AnimationChanged event)
	{
		if (event.getActor() instanceof net.runelite.api.NPC
			&& BOSS_IDS.contains(((net.runelite.api.NPC) event.getActor()).getId()))
		{
			// Shielded or not: he keeps attacking after his shield's down at the end
			int anim = event.getActor().getAnimation();
			if (anim == net.runelite.api.gameval.AnimationID.NPC_DAGONHAI_ATTACK_RANGED_01
				|| anim == net.runelite.api.gameval.AnimationID.NPC_DAGONHAI_ATTACK_MAGIC_01)
			{
				elderAttackTick = client.getTickCount();
				elderMagic = anim == net.runelite.api.gameval.AnimationID.NPC_DAGONHAI_ATTACK_MAGIC_01;
			}
		}
	}

	@Override
	public void onProjectileMoved(net.runelite.api.events.ProjectileMoved event)
	{
		net.runelite.api.Projectile p = event.getProjectile();
		net.runelite.api.Actor source = p.getSourceActor();
		if ((p.getId() == ELDER_MAGIC_PROJECTILE || p.getId() == ELDER_RANGED_PROJECTILE)
			&& !elderProjectiles.containsKey(p) && p.getTargetActor() == client.getLocalPlayer()
			&& source instanceof net.runelite.api.NPC && BOSS_IDS.contains(((net.runelite.api.NPC) source).getId()))
		{
			elderProjectiles.put(p, p.getId() == ELDER_MAGIC_PROJECTILE);
		}
	}

	@Override
	public void onOverheadTextChanged(OverheadTextChanged event)
	{
		if (event.getActor() instanceof net.runelite.api.NPC
			&& WIZARD_IDS.contains(((net.runelite.api.NPC) event.getActor()).getId()) && event.getOverheadText() != null)
		{
			handleYell((net.runelite.api.NPC) event.getActor(), event.getOverheadText());
		}
	}

	private boolean isFightNpcPresent()
	{
		net.runelite.api.WorldView wv = client.getTopLevelWorldView();
		if (wv == null)
		{
			return fightPresent;
		}
		for (net.runelite.api.NPC npc : wv.npcs())
		{
			if (FIGHT_IDS.contains(npc.getId()))
			{
				return true;
			}
		}
		return false;
	}
}
