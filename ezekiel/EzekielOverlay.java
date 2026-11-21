package net.runelite.client.plugins.fracturedarchive.ezekiel;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.geom.Area;
import java.util.Map;
import java.util.Set;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.CollisionData;
import net.runelite.api.CollisionDataFlag;
import net.runelite.api.Constants;
import net.runelite.api.GraphicsObject;
import net.runelite.api.NPC;
import net.runelite.api.NPCComposition;
import net.runelite.api.Perspective;
import net.runelite.api.Point;
import net.runelite.api.WorldView;
import net.runelite.api.coords.LocalPoint;
import net.runelite.api.gameval.SpotanimID;
import net.runelite.client.plugins.fracturedarchive.EncounterOverlay;
import net.runelite.client.plugins.fracturedarchive.FracturedArchiveConfig;

@Singleton
public class EzekielOverlay extends EncounterOverlay
{
	/** Longest lane drawn, in tiles, in case a sword's path never hits a wall. */
	private static final int MAX_LANE_LENGTH = 30;
	private static final int BLOCKED = CollisionDataFlag.BLOCK_MOVEMENT_FULL;

	/** A sword's lane only shows for its last 5 ticks. */
	private static final int LANE_TICKS = 5;

	/** The special's star: the crack, then the marker, before it explodes. */
	private static final Set<Integer> STAR_GRAPHICS = Set.of(
		SpotanimID.EZEKIEL_SPECIAL_CRACK_VFX01,
		SpotanimID.VFX_EZEKIEL_STAR_EXPLOSION_SPAWN01,
		SpotanimID.VFX_EZEKIEL_STAR_EXPLOSION_MARKER01);

	/** Colors (the colors you had saved). */
	private static final Color SWORD_BORDER = new Color(255, 115, 0, 200);
	private static final Color SWORD_FILL = new Color(255, 115, 0, 15);
	private static final Color STAR_BORDER = new Color(255, 115, 0, 220);
	private static final Color STAR_FILL = new Color(255, 115, 0, 50);
	private static final Color DODGE_COLOR = new Color(255, 255, 255, 180);

	@Inject
	private Ezekiel encounter;

	@Inject
	protected EzekielOverlay(FracturedArchiveConfig config)
	{
		super(config);
	}

	@Override
	protected void renderEncounter(Graphics2D graphics)
	{
		WorldView wv = client.getTopLevelWorldView();
		if (wv == null)
		{
			return;
		}

		// Each sword keeps the order it's given, so the 2nd and 3rd keep theirs after the 1st goes
		for (Map.Entry<NPC, Integer> e : swordOrder().entrySet())
		{
			fixedOrder.putIfAbsent(e.getKey(), e.getValue());
		}
		fixedOrder.keySet().retainAll(encounter.getSwords().keySet());
		for (Map.Entry<NPC, Ezekiel.SwordTrack> entry : encounter.getSwords().entrySet())
		{
			NPC sword = entry.getKey();
			Ezekiel.SwordTrack track = entry.getValue();
			Integer step = fixedOrder.get(sword);
			// In a set of three on one side they go a tick apart: 15, 16, 17
			int ticks = encounter.ticksUntilLaunch(track) + (step != null ? step - 1 : 0);
			if (ticks <= 0)
			{
				// Already gone off
				continue;
			}

			boolean showLane = ticks <= LANE_TICKS;
			if (config.ezekielSwordLanes() && showLane && track.hasDirection())
			{
				renderLane(graphics, wv, sword, track);
			}

			if (config.ezekielSwordTimer())
			{
				String text = Integer.toString(ticks);
				Point point = sword.getCanvasTextLocation(graphics, text, config.textZ());
				renderText(graphics, point, text, showLane ? SWORD_BORDER : Color.WHITE);
			}

			// Which goes 1st, 2nd, 3rd in a set on one side, under the countdown
			if (config.ezekielSwordTimer() && step != null)
			{
				Color c = step == 1 ? Color.GREEN : step == 2 ? Color.YELLOW : Color.RED;
				renderStackedText(graphics, sword, Integer.toString(step), c, 20f);
			}
		}

		if (config.ezekielSwordCrossing())
		{
			renderSwordCrossing(graphics, wv);
		}

		// (not in the finale/enrage)
		if (config.ezekielLureSpot() && encounter.getSwords().isEmpty() && encounter.getFinaleTicks() < 0
			&& client.getLocalPlayer() != null)
		{
			// No swords up: where to lure him, the 3x3 against the middle of the west wall, right
			// above your "start" tile (27,29): where four swords cross there
			renderLureArea(graphics, wv, client.getLocalPlayer().getWorldLocation().getPlane());
		}

		if (config.ezekielStarTicks())
		{
			// Each star tile's explosion is queued the moment he casts it (about 3.2 ticks ahead) and
			// hits twice, 2 ticks apart: the ticks until the next hit, small and white, on the tile
			java.awt.Font font = graphics.getFont();
			graphics.setFont(font.deriveFont(12f));
			int now = client.getGameCycle();
			for (java.util.Map.Entry<LocalPoint, Integer> e : encounter.getStarExplosions().entrySet())
			{
				int first = e.getValue() - now;
				boolean second = first <= 0;
				int cycles = second ? first + Ezekiel.STAR_SECOND_HIT_CYCLES : first;
				if (cycles <= 0)
				{
					continue;
				}
				String text = Integer.toString((cycles + 29) / 30);
				Point p = Perspective.getCanvasTextLocation(client, graphics, e.getKey(), text, 0);
				if (p != null)
				{
					renderText(graphics, p, text, Color.WHITE);
				}
			}
			graphics.setFont(font);
		}

		if (config.ezekielStarCracks())
		{
			// Every star tile until its second hit (2 ticks after the explosion, which has no
			// graphic of its own), plus any crack/marker graphics
			java.util.Set<LocalPoint> starTiles = new java.util.HashSet<>(encounter.getStarExplosions().keySet());
			for (GraphicsObject g : wv.getGraphicsObjects())
			{
				if (STAR_GRAPHICS.contains(g.getId()))
				{
					starTiles.add(g.getLocation());
				}
			}
			for (LocalPoint lp : starTiles)
			{
				renderPoly(graphics, Perspective.getCanvasTilePoly(client, lp), STAR_BORDER, STAR_FILL, (float) config.borderWidth());
			}
		}

		NPC ezekiel = encounter.getBoss();
		if (ezekiel == null)
		{
			return;
		}

		if (config.ezekielFinaleFront() && encounter.getFinaleTicks() >= 0)
		{
			renderFinaleFront(graphics, ezekiel);
		}

		int star = encounter.getStarCount();
		if (config.ezekielStarCounter() && star > 0)
		{
			// Stacked directly under the tick counter (like Theatre), in a smaller font
			renderStackedText(graphics, ezekiel, Integer.toString(star), star >= 3 ? Ezekiel.SPECIAL_COLOR : Ezekiel.MELEE_COLOR, 20f);
		}

		if (config.ezekielAttackCounter() && encounter.getAttackTicks() > 0)
		{
			String text = Integer.toString(encounter.getAttackTicks());
			renderText(graphics, ezekiel.getCanvasTextLocation(graphics, text, config.textZ()), text, encounter.getAttackColor());
		}
	}

	/**
	 * Swords on the same side that went down together go off one after another: flying east or
	 * west, the northern one first, then the middle, then the southern; flying north or south,
	 * the western one first, then the middle, then the eastern.
	 */
	private final Map<NPC, Integer> fixedOrder = new java.util.HashMap<>();

	private Map<NPC, Integer> swordOrder()
	{
		// Group by direction, then split where the drops are more than 2 ticks apart
		Map<String, java.util.List<NPC>> byDirection = new java.util.HashMap<>();
		for (Map.Entry<NPC, Ezekiel.SwordTrack> entry : encounter.getSwords().entrySet())
		{
			Ezekiel.SwordTrack track = entry.getValue();
			if (!track.hasDirection() || encounter.ticksUntilLaunch(track) <= 0 || entry.getKey().getWorldLocation() == null)
			{
				continue;
			}
			byDirection.computeIfAbsent(track.getDx() + "," + track.getDy(), k -> new java.util.ArrayList<>()).add(entry.getKey());
		}
		java.util.List<java.util.List<NPC>> setList = new java.util.ArrayList<>();
		for (java.util.List<NPC> group : byDirection.values())
		{
			group.sort(java.util.Comparator.comparingInt(n -> encounter.getSwords().get(n).getSpawnTick()));
			java.util.List<NPC> current = null;
			int last = Integer.MIN_VALUE;
			for (NPC n : group)
			{
				int spawn = encounter.getSwords().get(n).getSpawnTick();
				if (current == null || spawn - last > 2)
				{
					current = new java.util.ArrayList<>();
					setList.add(current);
				}
				current.add(n);
				last = spawn;
			}
		}
		Map<String, java.util.List<NPC>> sets = new java.util.HashMap<>();
		for (int i = 0; i < setList.size(); i++)
		{
			sets.put(Integer.toString(i), setList.get(i));
		}

		Map<NPC, Integer> order = new java.util.HashMap<>();
		for (java.util.List<NPC> set : sets.values())
		{
			if (set.size() < 3)
			{
				// Only sets of three on one side
				continue;
			}
			Ezekiel.SwordTrack track = encounter.getSwords().get(set.get(0));
			if (track.getDx() != 0)
			{
				// Flying east or west: north first
				set.sort((a, b) -> Integer.compare(b.getWorldLocation().getY(), a.getWorldLocation().getY()));
			}
			else
			{
				// Flying north or south: west first
				set.sort((a, b) -> Integer.compare(a.getWorldLocation().getX(), b.getWorldLocation().getX()));
			}
			for (int i = 0; i < set.size(); i++)
			{
				order.put(set.get(i), i + 1);
			}
		}
		return order;
	}

	/**
	 * During the finale: the far row of the 3x3 in front of Ezekiel, which is where to dodge to.
	 * "In front" is the way he's facing, rounded to north, south, east or west.
	 */
	private void renderFinaleFront(Graphics2D graphics, NPC ezekiel)
	{
		LocalPoint center = ezekiel.getLocalLocation();
		if (center == null)
		{
			return;
		}

		NPCComposition comp = ezekiel.getTransformedComposition();
		int size = comp != null ? Math.max(1, comp.getSize()) : 3;
		int half = (size - 1) / 2;
		int[] dir = Ezekiel.cardinal(ezekiel.getOrientation());
		int dx = dir[0];
		int dy = dir[1];
		int tile = Perspective.LOCAL_TILE_SIZE;

		// The far row, across the way he's facing
		int toLastRow = half + size;
		LocalPoint rowMiddle = center.plus(dx * toLastRow * tile, dy * toLastRow * tile);
		Color safe = DODGE_COLOR;
		Color safeFill = new Color(safe.getRed(), safe.getGreen(), safe.getBlue(), 110);
		java.util.Map<net.runelite.api.coords.WorldPoint, Integer> order = encounter.getStrikeOrder();
		for (int i = -half; i <= size - 1 - half; i++)
		{
			LocalPoint lp = rowMiddle.plus(dy * i * tile, dx * i * tile);
			renderPoly(graphics, Perspective.getCanvasTilePoly(client, lp), safe, safeFill, (float) config.borderWidth());

			// Once this round's strikes are known: which back-row tile to stand on 1st, 2nd, 3rd
			Integer step = order.get(net.runelite.api.coords.WorldPoint.fromLocal(client, lp));
			if (step != null)
			{
				// Size 20
				java.awt.Font font = graphics.getFont();
				graphics.setFont(font.deriveFont(20f));
				String text = Integer.toString(step);
				renderText(graphics, Perspective.getCanvasTextLocation(client, graphics, lp, text, 0), text,
					step == 1 ? Color.GREEN : step == 2 ? Color.YELLOW : Color.RED);
				graphics.setFont(font);
			}
		}
	}


	/**
	 * With four swords up, the area where all four of their lanes cross (outlined in the lane
	 * color), from when their
	 * directions are known until the first one goes off.
	 */
	private void renderSwordCrossing(Graphics2D graphics, WorldView wv)
	{
		java.util.Set<Long> crossing = null;
		int count = 0;
		for (Map.Entry<NPC, Ezekiel.SwordTrack> entry : encounter.getSwords().entrySet())
		{
			Ezekiel.SwordTrack track = entry.getValue();
			if (!track.hasDirection() || encounter.ticksUntilLaunch(track) <= 0)
			{
				continue;
			}
			java.util.Set<Long> tiles = laneTiles(wv, entry.getKey(), track);
			if (tiles.isEmpty())
			{
				continue;
			}
			count++;
			if (crossing == null)
			{
				crossing = tiles;
			}
			else
			{
				crossing.retainAll(tiles);
			}
		}
		if (count < 4 || crossing == null || crossing.isEmpty())
		{
			return;
		}
		Area area = new Area();
		for (long key : crossing)
		{
			LocalPoint lp = LocalPoint.fromScene((int) (key >> 16), (int) (key & 0xFFFF), wv);
			Polygon poly = lp == null ? null : Perspective.getCanvasTilePoly(client, lp);
			if (poly != null)
			{
				area.add(new Area(poly));
			}
		}
		if (!area.isEmpty())
		{
			// Outline only, in the sword lane color
			graphics.setStroke(new BasicStroke((float) config.borderWidth()));
			graphics.setColor(SWORD_BORDER);
			graphics.draw(area);

			// "X-section" (size 12) on its middle tile
			long sumX = 0, sumY = 0;
			for (long key : crossing)
			{
				sumX += key >> 16;
				sumY += key & 0xFFFF;
			}
			LocalPoint middle = LocalPoint.fromScene((int) Math.round((double) sumX / crossing.size()),
				(int) Math.round((double) sumY / crossing.size()), wv);
			if (middle != null)
			{
				java.awt.Font font = graphics.getFont();
				graphics.setFont(font.deriveFont(12f));
				Point p = Perspective.getCanvasTextLocation(client, graphics, middle, "X-section", 0);
				renderText(graphics, p, "X-section", SWORD_BORDER);
				graphics.setFont(font);

				if (config.ezekielCrossingSpots())
				{
					renderCrossingSpots(graphics, wv, middle);
				}
			}
		}
	}

	/** The lure area: the 3x3 at x 27-29, y 30-32 in the room (directly above the start tile at 27,29). */
	private void renderLureArea(Graphics2D graphics, WorldView wv, int plane)
	{
		java.util.List<int[]> tiles = new java.util.ArrayList<>();
		for (int x = LURE_CENTER_X - 1; x <= LURE_CENTER_X + 1; x++)
		{
			for (int y = ARENA_MIDDLE - 1; y <= ARENA_MIDDLE + 1; y++)
			{
				tiles.add(new int[]{x, y});
			}
		}

		Area area = new Area();
		for (int[] t : tiles)
		{
			net.runelite.api.coords.WorldPoint template = net.runelite.api.coords.WorldPoint.fromRegion(EZEKIEL_REGION, t[0], t[1], plane);
			for (net.runelite.api.coords.WorldPoint wp : net.runelite.api.coords.WorldPoint.toLocalInstance(wv, template))
			{
				LocalPoint lp = LocalPoint.fromWorld(wv, wp);
				Polygon poly = lp == null ? null : Perspective.getCanvasTilePoly(client, lp);
				if (poly != null)
				{
					area.add(new Area(poly));
				}
			}
		}
		if (!area.isEmpty())
		{
			// Red, green once he's standing exactly on it (his middle tile on its middle tile)
			graphics.setStroke(new BasicStroke((float) config.borderWidth()));
			graphics.setColor(ezekielOnLureSpot() ? Color.GREEN : Color.RED);
			graphics.draw(area);
		}
	}

	/** Whether Ezekiel (3x3) is standing exactly on the lure spot. */
	private boolean ezekielOnLureSpot()
	{
		NPC ezekiel = encounter.getBoss();
		LocalPoint lp = ezekiel == null ? null : ezekiel.getLocalLocation();
		net.runelite.api.coords.WorldPoint at = lp == null ? null : net.runelite.api.coords.WorldPoint.fromLocalInstance(client, lp);
		return at != null && at.getRegionID() == EZEKIEL_REGION
			&& at.getRegionX() == LURE_CENTER_X && at.getRegionY() == ARENA_MIDDLE;
	}

	/** Ezekiel's room, as a template region. */
	private static final int EZEKIEL_REGION = 16214;
	/** The arena's middle tile (region coords): the floor inside the edge is 27-35 each way. */
	private static final int ARENA_MIDDLE = 31;
	/** The middle of the lure spot (3x3, against the west wall). */
	private static final int LURE_CENTER_X = 28;
	private static final Color SPOT_COLOR = Color.WHITE;

	/**
	 * Where to stand when the four-sword crossing is in a corner: three numbered tiles for that
	 * corner, as {label, region x, region y}. Your own tile markers, so they line up with the room.
	 */
	private static final int[][] SW_SPOTS = {{1, 29, 27}, {2, 27, 27}, {3, 27, 30}};
	private static final int[][] SE_SPOTS = {{1, 33, 27}, {2, 35, 27}, {3, 35, 30}};
	private static final int[][] NE_SPOTS = {{1, 33, 35}, {2, 35, 33}, {3, 35, 32}};
	private static final int[][] NW_SPOTS = {{1, 29, 35}, {2, 27, 33}, {3, 27, 32}};
	/** In the middle of the south or north edge: the two tiles either side of it, the eastern one as 1 (label 0 = none). */
	private static final int[][] SOUTH_SPOTS = {{0, 29, 27}, {1, 33, 27}};
	private static final int[][] NORTH_SPOTS = {{0, 29, 35}, {1, 33, 35}};
	/** The middle of the east wall: the tile south of it as 1, then the one below that as 2. */
	private static final int[][] EAST_SPOTS = {{1, 35, 30}, {2, 35, 29}};
	/** The middle of the west wall: 1 at 30,29, 2 on the start tile (27,29), and 27,33 unnumbered. */
	private static final int[][] WEST_SPOTS = {{1, 30, 29}, {2, 27, 29}, {0, 27, 33}};

	/** The numbered tiles for where the four-sword crossing is: a corner, or the middle of an edge. */
	private void renderCrossingSpots(Graphics2D graphics, WorldView wv, LocalPoint middle)
	{
		net.runelite.api.coords.WorldPoint at = net.runelite.api.coords.WorldPoint.fromLocalInstance(client, middle);
		if (at == null || at.getRegionID() != EZEKIEL_REGION)
		{
			return;
		}
		int dx = at.getRegionX() - ARENA_MIDDLE;
		int dy = at.getRegionY() - ARENA_MIDDLE;
		int[][] spots;
		if (Math.abs(dx) <= 1 && Math.abs(dy) <= 1)
		{
			// In the middle of the room: nothing to show
			return;
		}
		else if (Math.abs(dx) <= 1)
		{
			spots = dy < 0 ? SOUTH_SPOTS : NORTH_SPOTS;
		}
		else if (Math.abs(dy) <= 1)
		{
			spots = dx < 0 ? WEST_SPOTS : EAST_SPOTS;
		}
		else if (dx < 0)
		{
			spots = dy < 0 ? SW_SPOTS : NW_SPOTS;
		}
		else
		{
			spots = dy < 0 ? SE_SPOTS : NE_SPOTS;
		}

		renderSpots(graphics, wv, spots, at.getPlane());
	}

	/** Outlines these room tiles ({label, x, y} in the room; label 0 = none), numbered if labelled. */
	private void renderSpots(Graphics2D graphics, WorldView wv, int[][] spots, int plane)
	{
		for (int[] spot : spots)
		{
			net.runelite.api.coords.WorldPoint template =
				net.runelite.api.coords.WorldPoint.fromRegion(EZEKIEL_REGION, spot[1], spot[2], plane);
			for (net.runelite.api.coords.WorldPoint wp : net.runelite.api.coords.WorldPoint.toLocalInstance(wv, template))
			{
				LocalPoint lp = LocalPoint.fromWorld(wv, wp);
				if (lp == null)
				{
					continue;
				}
				Polygon poly = Perspective.getCanvasTilePoly(client, lp);
				if (poly != null)
				{
					renderPoly(graphics, poly, SPOT_COLOR, null, (float) config.borderWidth());
				}
				if (spot[0] > 0)
				{
					String label = Integer.toString(spot[0]);
					Point p = Perspective.getCanvasTextLocation(client, graphics, lp, label, 0);
					renderText(graphics, p, label, SPOT_COLOR);
				}
			}
		}
	}

	/** The scene tiles a sword's lane covers (the same stepping as renderLane), as x << 16 | y. */
	private java.util.Set<Long> laneTiles(WorldView wv, NPC sword, Ezekiel.SwordTrack track)
	{
		java.util.Set<Long> tiles = new java.util.HashSet<>();
		LocalPoint start = sword.getLocalLocation();
		if (start == null)
		{
			return tiles;
		}
		NPCComposition composition = sword.getTransformedComposition();
		int size = composition != null ? Math.max(1, composition.getSize()) : 1;
		CollisionData[] maps = wv.getCollisionMaps();
		int[][] flags = maps != null ? maps[wv.getPlane()].getFlags() : null;
		LocalPoint step = start;
		boolean reachedFloor = false;
		for (int i = 0; i <= MAX_LANE_LENGTH; i++)
		{
			if (i > 0)
			{
				step = step.plus(track.getDx() * Perspective.LOCAL_TILE_SIZE, track.getDy() * Perspective.LOCAL_TILE_SIZE);
			}
			boolean blocked = isBlocked(flags, step);
			if (blocked && reachedFloor || isOutsideScene(step))
			{
				break;
			}
			reachedFloor |= !blocked;
			// The footprint is centered on the step (getCanvasTileAreaPoly's convention)
			int low = -(size - 1) / 2;
			int high = size / 2;
			for (int x = low; x <= high; x++)
			{
				for (int y = low; y <= high; y++)
				{
					tiles.add(((long) (step.getSceneX() + x) << 16) | (step.getSceneY() + y));
				}
			}
		}
		return tiles;
	}

	private void renderLane(Graphics2D graphics, WorldView wv, NPC sword, Ezekiel.SwordTrack track)
	{
		LocalPoint start = sword.getLocalLocation();
		if (start == null)
		{
			return;
		}

		int dx = track.getDx();
		int dy = track.getDy();

		NPCComposition composition = sword.getTransformedComposition();
		int size = composition != null ? Math.max(1, composition.getSize()) : 1;

		CollisionData[] maps = wv.getCollisionMaps();
		int[][] flags = maps != null ? maps[wv.getPlane()].getFlags() : null;

		// Step tile by tile from the sword until it hits a wall or the edge of the scene. Swords can
		// start inside a wall at the edge of the room, so walls are only a stop once the lane has
		// reached open floor.
		Area lane = new Area();
		LocalPoint step = start;
		boolean reachedFloor = false;
		for (int i = 0; i <= MAX_LANE_LENGTH; i++)
		{
			if (i > 0)
			{
				step = step.plus(dx * Perspective.LOCAL_TILE_SIZE, dy * Perspective.LOCAL_TILE_SIZE);
			}

			boolean blocked = isBlocked(flags, step);
			if (blocked && reachedFloor || isOutsideScene(step))
			{
				break;
			}
			reachedFloor |= !blocked;

			Polygon poly = Perspective.getCanvasTileAreaPoly(client, step, size);
			if (poly != null)
			{
				lane.add(new Area(poly));
			}
		}

		if (!lane.isEmpty())
		{
			graphics.setStroke(new BasicStroke((float) config.borderWidth()));
			graphics.setColor(SWORD_FILL);
			graphics.fill(lane);
			graphics.setColor(SWORD_BORDER);
			graphics.draw(lane);
		}
	}

	private static boolean isOutsideScene(LocalPoint lp)
	{
		int x = lp.getSceneX();
		int y = lp.getSceneY();
		return x < 0 || y < 0 || x >= Constants.SCENE_SIZE || y >= Constants.SCENE_SIZE;
	}

	private static boolean isBlocked(int[][] flags, LocalPoint lp)
	{
		return !isOutsideScene(lp) && flags != null && (flags[lp.getSceneX()][lp.getSceneY()] & BLOCKED) != 0;
	}
}
