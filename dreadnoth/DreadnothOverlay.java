package net.runelite.client.plugins.fracturedarchive.dreadnoth;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.util.Map;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.GameObject;
import net.runelite.api.NPC;
import net.runelite.api.Perspective;
import net.runelite.api.Point;
import net.runelite.api.Projectile;
import net.runelite.api.TileObject;
import net.runelite.api.coords.LocalPoint;
import net.runelite.client.plugins.fracturedarchive.EncounterOverlay;
import net.runelite.client.plugins.fracturedarchive.FracturedArchiveConfig;

@Singleton
public class DreadnothOverlay extends EncounterOverlay
{
	private static final int CYCLES_PER_TICK = 30;

	/** Colors (the colors you had saved). */
	/** The splatter outline, faded (about 45% opacity) so it doesn't drown out the rest. */
	private static final Color SPLATTER_BORDER = new Color(255, 0, 0, 115);
	private static final Color SPLATTER_FILL = new Color(255, 0, 0, 0);
	private static final Color INCOMING_COLOR = Color.GREEN;
	private static final Color JUMP_COLOR = Color.RED;
	private static final Color COOLDOWN_COLOR = Color.YELLOW;
	private static final Color RANGED_COLOR = Color.GREEN;
	/** The diagonal line through his south-west tile (pink), and how far it runs each way. */
	private static final Color LINE_COLOR = new Color(255, 0, 200, 115);
	private static final int LINE_LENGTH = 20;
	/** Enraged: the tiles this far from him, in the arena and clear of blood (green, faded). */
	private static final int RING_DISTANCE = 6;
	private static final Color RING_COLOR = new Color(0, 255, 0, 115);

	@Inject
	private Dreadnoth encounter;

	@Inject
	protected DreadnothOverlay(FracturedArchiveConfig config)
	{
		super(config);
	}

	@Override
	protected void renderEncounter(Graphics2D graphics)
	{
		// Drawn whether or not Dreadnoth himself has been picked up yet
		if (config.dreadnothSplatter())
		{
			for (TileObject object : encounter.getSplatter())
			{
				Polygon poly;
				if (object instanceof GameObject)
				{
					GameObject g = (GameObject) object;
					poly = Perspective.getCanvasTileAreaPoly(client, g.getLocalLocation(), Math.max(g.sizeX(), g.sizeY()));
				}
				else
				{
					poly = Perspective.getCanvasTilePoly(client, object.getLocalLocation());
				}
				renderPoly(graphics, poly, SPLATTER_BORDER, SPLATTER_FILL, (float) config.borderWidth());
			}
		}

		if (config.dreadnothRangedProjectiles())
		{
			for (Projectile shot : encounter.getRangedShots())
			{
				renderShot(graphics, shot);
			}
		}

		NPC dreadnoth = encounter.getBoss();
		// Only while he's really here (a stale reference from his room mustn't draw in the next)
		NPC here = dreadnoth != null && !dreadnoth.isDead() && isHere(dreadnoth) ? dreadnoth : null;
		if (config.dreadnothTangentLine() && here != null && !encounter.isEnraged())
		{
			// The diagonal just outside his south-west corner, north-west to south-east
			// (stopping at the first tile you can't stand on each way, so it stays in the arena).
			// From his true (server) south-west tile, not where he's drawn. The line runs through the
			// tile just west of it and the tile just south of it (his own tile is off it)
			LocalPoint corner = LocalPoint.fromWorld(client, here.getWorldLocation().dx(-1));
			if (corner != null)
			{
				renderPoly(graphics, Perspective.getCanvasTilePoly(client, corner), LINE_COLOR, null, (float) config.borderWidth());
				for (int dir = -1; dir <= 1; dir += 2)
				{
					for (int k = 1; k <= LINE_LENGTH; k++)
					{
						LocalPoint lp = corner.plus(dir * k * Perspective.LOCAL_TILE_SIZE, -dir * k * Perspective.LOCAL_TILE_SIZE);
						if (!walkable(lp))
						{
							break;
						}
						renderPoly(graphics, Perspective.getCanvasTilePoly(client, lp), LINE_COLOR, null, (float) config.borderWidth());
					}
				}
			}
		}

		if (config.dreadnothEnrageRing() && here != null && encounter.isEnraged())
		{
			renderEnrageRing(graphics, here);
		}

		if (config.dreadnothJumpCounter() && dreadnoth != null && encounter.getJumpTicks() > 0)
		{
			String text = Integer.toString(encounter.getJumpTicks());
			renderText(graphics, dreadnoth.getCanvasTextLocation(graphics, text, config.textZ()), text, JUMP_COLOR);
		}
		else if (config.dreadnothJumpCounter() && dreadnoth != null && encounter.getCooldownTicks() > 0)
		{
			// The jump cooldown after a fast jump, in cyan
			String text = Integer.toString(encounter.getCooldownTicks());
			renderText(graphics, dreadnoth.getCanvasTextLocation(graphics, text, config.textZ()), text, COOLDOWN_COLOR);
		}
		else if (config.dreadnothMeleeCounter() && here != null && encounter.getMeleeTicks() > 0)
		{
			// Ticks until his next melee (red)
			String text = Integer.toString(encounter.getMeleeTicks());
			renderText(graphics, here.getCanvasTextLocation(graphics, text, config.textZ()), text, Color.RED);
		}

		if (config.dreadnothMoveTimer() && dreadnoth != null && encounter.getMoveTicks() > 0)
		{
			// Before 25%: ticks until his next step, small (size 12) under his counters
			renderStackedText(graphics, dreadnoth, Integer.toString(encounter.getMoveTicks()), Color.WHITE, 12f);
		}

		if (config.dreadnothIncoming())
		{
			for (Map.Entry<Projectile, LocalPoint> entry : encounter.getIncoming().entrySet())
			{
				LocalPoint target = entry.getValue();
				renderPoly(graphics, Perspective.getCanvasTilePoly(client, target), INCOMING_COLOR, null, (float) config.borderWidth());

				int cycles = entry.getKey().getRemainingCycles();
				if (config.dreadnothIncomingTicks() && cycles > 0)
				{
					// 30 client cycles (20 ms each) per game tick, rounded up
					String text = Integer.toString((cycles + CYCLES_PER_TICK - 1) / CYCLES_PER_TICK);
					renderText(graphics, Perspective.getCanvasTextLocation(client, graphics, target, text, 0), text, INCOMING_COLOR);
				}
			}
		}
	}

	/**
	 * Like Projectile Ticks: only when it's aimed at you, the ticks until it hits drawn on the
	 * projectile itself.
	 */
	private void renderShot(Graphics2D graphics, Projectile shot)
	{
		int cycles = shot.getRemainingCycles();
		if (cycles <= 0 || shot.getTargetActor() != client.getLocalPlayer())
		{
			return;
		}

		Point p = Perspective.localToCanvas(client, (int) shot.getX(), (int) shot.getY(), (int) shot.getZ());
		if (p != null)
		{
			renderText(graphics, p, Integer.toString(cycles / CYCLES_PER_TICK), RANGED_COLOR);
		}
	}

	/**
	 * Enraged: the tiles exactly 6 from him (from his true tiles, diagonals counting as 1) that are
	 * in the arena and have no blood splatter on them.
	 */
	private void renderEnrageRing(Graphics2D graphics, NPC dreadnoth)
	{
		LocalPoint sw = LocalPoint.fromWorld(client, dreadnoth.getWorldLocation());
		if (sw == null)
		{
			return;
		}
		int size = dreadnoth.getComposition() == null ? 1 : dreadnoth.getComposition().getSize();

		// Tiles under blood splatter (a splatter object can cover more than one tile)
		java.util.Set<Long> blood = new java.util.HashSet<>();
		for (TileObject object : encounter.getSplatter())
		{
			LocalPoint lp = object.getLocalLocation();
			int sx = lp.getSceneX();
			int sy = lp.getSceneY();
			int w = 1;
			if (object instanceof GameObject)
			{
				GameObject g = (GameObject) object;
				w = Math.max(g.sizeX(), g.sizeY());
				sx = g.getSceneMinLocation().getX();
				sy = g.getSceneMinLocation().getY();
			}
			for (int x = sx; x < sx + w; x++)
			{
				for (int y = sy; y < sy + w; y++)
				{
					blood.add(((long) x << 16) | y);
				}
			}
		}

		// The arena: every tile you can walk to from him without crossing the gap (so the walkway
		// around the outside, which is walkable too, doesn't count)
		java.util.Set<Long> arena = new java.util.HashSet<>();
		java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
		int reach = size + RING_DISTANCE + 2;
		queue.add(new int[]{sw.getSceneX(), sw.getSceneY()});
		arena.add(((long) sw.getSceneX() << 16) | sw.getSceneY());
		while (!queue.isEmpty())
		{
			int[] t = queue.poll();
			int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
			for (int[] d : steps)
			{
				int nx = t[0] + d[0];
				int ny = t[1] + d[1];
				if (Math.abs(nx - sw.getSceneX()) > reach || Math.abs(ny - sw.getSceneY()) > reach)
				{
					continue;
				}
				long key = ((long) nx << 16) | ny;
				if (arena.contains(key))
				{
					continue;
				}
				LocalPoint lp = sw.plus((nx - sw.getSceneX()) * Perspective.LOCAL_TILE_SIZE, (ny - sw.getSceneY()) * Perspective.LOCAL_TILE_SIZE);
				if (walkable(lp))
				{
					arena.add(key);
					queue.add(new int[]{nx, ny});
				}
			}
		}

		int minX = sw.getSceneX() - RING_DISTANCE;
		int minY = sw.getSceneY() - RING_DISTANCE;
		int maxX = sw.getSceneX() + size - 1 + RING_DISTANCE;
		int maxY = sw.getSceneY() + size - 1 + RING_DISTANCE;
		for (int x = minX; x <= maxX; x++)
		{
			for (int y = minY; y <= maxY; y++)
			{
				// Only the edge of that square: exactly 6 away
				if (x != minX && x != maxX && y != minY && y != maxY)
				{
					continue;
				}
				LocalPoint lp = sw.plus((x - sw.getSceneX()) * Perspective.LOCAL_TILE_SIZE, (y - sw.getSceneY()) * Perspective.LOCAL_TILE_SIZE);
				if (blood.contains(((long) x << 16) | y) || !arena.contains(((long) x << 16) | y))
				{
					continue;
				}
				renderPoly(graphics, Perspective.getCanvasTilePoly(client, lp), RING_COLOR, null, (float) config.borderWidth());
			}
		}
	}

	/**
	 * Whether this NPC is in the scene right now and in the same room as you (the raid can have
	 * the next room loaded alongside, so being in the scene isn't enough).
	 */
	private boolean isHere(NPC npc)
	{
		net.runelite.api.WorldView wv = client.getTopLevelWorldView();
		net.runelite.api.Player me = client.getLocalPlayer();
		if (wv == null || me == null)
		{
			return false;
		}
		boolean inScene = false;
		for (NPC n : wv.npcs())
		{
			if (n == npc)
			{
				inScene = true;
				break;
			}
		}
		if (!inScene)
		{
			return false;
		}
		net.runelite.api.coords.WorldPoint mine = net.runelite.api.coords.WorldPoint.fromLocalInstance(client, me.getLocalLocation());
		net.runelite.api.coords.WorldPoint his = net.runelite.api.coords.WorldPoint.fromLocalInstance(client, npc.getLocalLocation());
		return mine != null && his != null && mine.getRegionID() == his.getRegionID();
	}

	/** Whether this tile is in the scene and can be stood on (not a wall, ledge or gap). */
	private boolean walkable(LocalPoint lp)
	{
		if (lp == null || !lp.isInScene())
		{
			return false;
		}
		net.runelite.api.WorldView wv = client.getTopLevelWorldView();
		net.runelite.api.CollisionData[] maps = wv == null ? null : wv.getCollisionMaps();
		if (maps == null)
		{
			return true;
		}
		int flags = maps[wv.getPlane()].getFlags()[lp.getSceneX()][lp.getSceneY()];
		return (flags & (net.runelite.api.CollisionDataFlag.BLOCK_MOVEMENT_FULL
			| net.runelite.api.CollisionDataFlag.BLOCK_MOVEMENT_FLOOR
			| net.runelite.api.CollisionDataFlag.BLOCK_MOVEMENT_FLOOR_DECORATION)) == 0;
	}
}
