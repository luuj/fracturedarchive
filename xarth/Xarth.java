package net.runelite.client.plugins.fracturedarchive.xarth;

import java.awt.Color;
import java.util.Set;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.NPC;
import net.runelite.api.events.AnimationChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.gameval.AnimationID;
import net.runelite.api.gameval.NpcID;
import net.runelite.client.plugins.fracturedarchive.Encounter;
import net.runelite.client.plugins.fracturedarchive.EncounterOverlay;
import net.runelite.client.plugins.fracturedarchive.FracturedArchiveConfig;

/**
 * Xarth. Fourth encounter, paired with the Dagon'hai Trio. A Tormented Demon.
 */
@Singleton
public class Xarth extends Encounter
{
	// Related: TFA_XARTH_RUBBLE_NPC, TFA_XARTH_CORPSE, TFA_XARTH_CORPSE_DOUSED
	private static final Set<Integer> BOSS_IDS = Set.of(NpcID.TFA_XARTH);
	// TODO: map region ID isn't in the game data; read it in game (Developer Tools > Location) if needed.
	static final int REGION_ID = -1;

	/** Ticks between Xarth's attacks. */
	private static final int ATTACK_SPEED = 4;
	/** After his explosion in the ranged phase: ticks until his next attack. */
	private static final int EXPLOSION_TICKS = 10;

	/** His special attacks; they share one color. */
	private static final Set<Integer> SPECIAL_ATTACKS = Set.of(
		AnimationID.XARTH_ATTACK_FLAME_BLAST_01,
		AnimationID.XARTH_ATTACK_ROOT_01,
		AnimationID.XARTH_ATTACK_AOE_01,
		AnimationID.XARTH_ATTACK_SUMMON_01);

	/** Attack counter: ticks remaining (0 = none) and the attack that started it. */
	private int attackTicks;
	private int attackAnimation = -1;
	/**
	 * The tick the corpse volley's first fireball was seen (-1 = none). Its count is worked out
	 * from the tick number: the fireball can show up before or after the game tick event within
	 * a tick, so counting it down in onGameTick sometimes started it one higher.
	 */
	private int volleyStartTick = -1;

	int getAttackTicks()
	{
		if (volleyStartTick >= 0)
		{
			if (client.getTickCount() < volleyStartTick)
			{
				// The volley animation's tick: the count starts on the next one
				return 0;
			}
			int left = config.xarthVolleyTicks() - (client.getTickCount() - volleyStartTick);
			if (left > 0)
			{
				return left;
			}
			volleyStartTick = -1;
		}
		return attackTicks;
	}

	@Inject
	private XarthOverlay overlay;

	@Inject
	protected Xarth(FracturedArchiveConfig config)
	{
		super(config);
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
		attackTicks = 0;
		attackAnimation = -1;
		volleyStartTick = -1;
		fireballs.clear();
		lastAttackTick = -1;
		volleyEndTick = -1;
		rangedPhase = false;
	}

	@Override
	public void onAnimationChanged(AnimationChanged event)
	{
		if (!(event.getActor() instanceof NPC) || !bossIds().contains(((NPC) event.getActor()).getId()))
		{
			return;
		}

		int animation = event.getActor().getAnimation();
		if (animation == AnimationID.XARTH_ATTACK_MELEE_01
			|| animation == AnimationID.XARTH_ATTACK_MAGIC_01
			|| animation == AnimationID.XARTH_ATTACK_RANGED_01
			|| SPECIAL_ATTACKS.contains(animation))
		{
			if (animation == AnimationID.XARTH_ATTACK_MAGIC_01 && client.getTickCount() < volleyEndTick)
			{
				// Part of the fireball volley already being counted
				return;
			}
			if (animation == AnimationID.XARTH_ATTACK_RANGED_01)
			{
				rangedPhase = true;
			}
			attackAnimation = animation;
			lastAttackTick = client.getTickCount();
			if (animation == AnimationID.XARTH_ATTACK_MAGIC_01 && rangedPhase)
			{
				// Once his ranged attacks have started, his magic animation is only ever the corpse
				// volley. Count it from the animation, starting the tick after: his first fireball
				// comes 1 or 2 ticks after it, so counting from the fireball was off by one at times.
				attackTicks = 0;
				volleyStartTick = client.getTickCount() + 1;
				volleyEndTick = client.getTickCount() + VOLLEY_TICKS;
				return;
			}
			// +1 so the first number shown is the full attack speed. His explosion in the ranged
			// phase (corpses got in) holds him for 10 ticks before his next attack (5 of 5 in the logs)
			attackTicks = (animation == AnimationID.XARTH_ATTACK_FLAME_BLAST_01 && rangedPhase
				? EXPLOSION_TICKS : ATTACK_SPEED) + 1;
			volleyStartTick = -1;
		}
	}

	@Override
	public void onGameTick(GameTick event)
	{
		if (attackTicks > 0 && --attackTicks == 0)
		{
			attackAnimation = -1;
		}
		fireballs.removeIf(p -> p.getRemainingCycles() <= 0);
	}

	/**
	 * Xarth's fireballs (projectile 4034, from his 14984 attack) thrown at a tile: each spawns a
	 * corpse there as it lands, 2 ticks later.
	 */
	private static final int FIREBALL = 4034;
	/** How long after the first fireball to ignore his repeated volley animations. */
	private static final int VOLLEY_TICKS = 7;

	private int lastAttackTick = -1;
	private int volleyEndTick = -1;
	/** His ranged attacks have started: from then on he doesn't use magic on players. */
	private boolean rangedPhase;
	private final Set<net.runelite.api.Projectile> fireballs = new java.util.HashSet<>();
	private final Set<net.runelite.api.Projectile> logged = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

	/**
	 * Corpses walking to Xarth (not doused ones), with the ticks until each reaches him: they stand
	 * still for 2 ticks after spawning, then walk a tile a tick, so it's the tiles left until it's
	 * next to him plus whatever's left of that wait. Worked out live, so it holds still while a
	 * corpse is held in place.
	 */
	private static final int CORPSE_WAIT_TICKS = 2;
	private final java.util.Map<NPC, Integer> corpseSpawnTicks = new java.util.WeakHashMap<>();

	/**
	 * The tile a corpse here walks to: a tile a tick toward Xarth, diagonally while it's off on both
	 * axes, until it's next to him (diagonals count). Right for 24 of 24 corpses in the logs.
	 */
	private net.runelite.api.coords.WorldPoint corpseDestination(net.runelite.api.coords.WorldPoint p)
	{
		net.runelite.api.coords.WorldPoint sw = boss.getWorldLocation();
		int size = boss.getComposition() != null ? boss.getComposition().getSize() : 1;
		int x = p.getX();
		int y = p.getY();
		for (int i = 0; i < 64; i++)
		{
			int dx = sw.getX() > x ? sw.getX() - x : x > sw.getX() + size - 1 ? x - (sw.getX() + size - 1) : 0;
			int dy = sw.getY() > y ? sw.getY() - y : y > sw.getY() + size - 1 ? y - (sw.getY() + size - 1) : 0;
			if (Math.max(dx, dy) <= 1)
			{
				break;
			}
			if (dx > 0)
			{
				x += sw.getX() > x ? 1 : -1;
			}
			if (dy > 0)
			{
				y += sw.getY() > y ? 1 : -1;
			}
		}
		return new net.runelite.api.coords.WorldPoint(x, y, p.getPlane());
	}

	/** Where each walking corpse will stop. */
	java.util.Map<NPC, net.runelite.api.coords.WorldPoint> getCorpseDestinations()
	{
		java.util.Map<NPC, net.runelite.api.coords.WorldPoint> out = new java.util.HashMap<>();
		if (boss == null)
		{
			return out;
		}
		for (NPC npc : getCorpseTicks().keySet())
		{
			out.put(npc, corpseDestination(npc.getWorldLocation()));
		}
		return out;
	}

	java.util.Map<NPC, Integer> getCorpseTicks()
	{
		java.util.Map<NPC, Integer> corpses = new java.util.HashMap<>();
		net.runelite.api.WorldView wv = client.getTopLevelWorldView();
		if (boss == null || wv == null)
		{
			return corpses;
		}
		net.runelite.api.coords.WorldPoint sw = boss.getWorldLocation();
		int size = boss.getComposition() != null ? boss.getComposition().getSize() : 1;
		for (NPC npc : wv.npcs())
		{
			if (npc.getId() != net.runelite.api.gameval.NpcID.TFA_XARTH_CORPSE || npc.isDead())
			{
				continue;
			}
			net.runelite.api.coords.WorldPoint p = npc.getWorldLocation();
			int dx = Math.max(0, Math.max(sw.getX() - p.getX(), p.getX() - (sw.getX() + size - 1)));
			int dy = Math.max(0, Math.max(sw.getY() - p.getY(), p.getY() - (sw.getY() + size - 1)));
			Integer spawned = corpseSpawnTicks.get(npc);
			int wait = spawned == null ? 0 : Math.max(0, CORPSE_WAIT_TICKS - (client.getTickCount() - spawned));
			int ticks = Math.max(dx, dy) - 1 + wait;
			// Down to 0 (the tick it reaches him)
			if (ticks >= 0)
			{
				corpses.put(npc, ticks);
			}
		}
		return corpses;
	}

	Set<net.runelite.api.Projectile> getFireballs()
	{
		return java.util.Collections.unmodifiableSet(fireballs);
	}

	@Override
	public void onProjectileMoved(net.runelite.api.events.ProjectileMoved event)
	{
		net.runelite.api.Projectile p = event.getProjectile();
		if (!isActive() || !logged.add(p))
		{
			return;
		}
		// 4034 is also his normal magic attack at a player; the corpse ones are aimed at a tile
		if (p.getId() == FIREBALL && p.getTargetActor() == null && p.getTargetPoint() != null)
		{
			fireballs.add(p);
			if (client.getTickCount() >= volleyEndTick && lastAttackTick >= 0)
			{
				// The corpse volley: count down from the "Corpse volley ticks" setting from the first
				// fireball (his repeated volley animations are ignored until it's over)
				volleyEndTick = client.getTickCount() + VOLLEY_TICKS;
				attackTicks = 0;
				volleyStartTick = client.getTickCount();
			}
		}
	}

	@Override
	public void onNpcSpawned(net.runelite.api.events.NpcSpawned event)
	{
		super.onNpcSpawned(event);
		NPC npc = event.getNpc();
		if (npc.getId() == net.runelite.api.gameval.NpcID.TFA_XARTH_CORPSE)
		{
			corpseSpawnTicks.put(npc, client.getTickCount());
		}
	}

	Color getAttackColor()
	{
		switch (attackAnimation)
		{
			case AnimationID.XARTH_ATTACK_MELEE_01:
				return Color.RED;
			case AnimationID.XARTH_ATTACK_MAGIC_01:
				return Color.CYAN;
			case AnimationID.XARTH_ATTACK_RANGED_01:
				return Color.GREEN;
			default:
				return new Color(255, 115, 0);
		}
	}
}
