package net.runelite.client.plugins.fracturedarchive.xarth;

import java.awt.Color;
import java.awt.Graphics2D;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.NPC;
import net.runelite.api.Perspective;
import net.runelite.api.Projectile;
import net.runelite.api.coords.LocalPoint;
import net.runelite.client.plugins.fracturedarchive.EncounterOverlay;
import net.runelite.client.plugins.fracturedarchive.FracturedArchiveConfig;

@Singleton
public class XarthOverlay extends EncounterOverlay
{
	private static final Color FIREBALL_BORDER = new Color(255, 115, 0, 220);
	private static final Color FIREBALL_FILL = new Color(255, 115, 0, 50);

	@Inject
	private Xarth encounter;

	@Inject
	protected XarthOverlay(FracturedArchiveConfig config)
	{
		super(config);
	}

	@Override
	protected void renderEncounter(Graphics2D graphics)
	{
		if (config.xarthFireballs())
		{
			// Where each fireball lands (that's where a corpse spawns), with the ticks until it does
			for (Projectile fireball : encounter.getFireballs())
			{
				LocalPoint lp = LocalPoint.fromWorld(client, fireball.getTargetPoint());
				int cycles = fireball.getRemainingCycles();
				if (lp == null || cycles <= 0)
				{
					continue;
				}
				renderPoly(graphics, Perspective.getCanvasTilePoly(client, lp), FIREBALL_BORDER, FIREBALL_FILL, (float) config.borderWidth());
				String text = Integer.toString((cycles + 29) / 30);
				renderText(graphics, Perspective.getCanvasTextLocation(client, graphics, lp, text, 0), text, FIREBALL_BORDER);
			}
		}

		if (config.xarthCorpseDestination())
		{
			// Where each corpse will stop, with the same count as over the corpse
			java.util.Map<NPC, Integer> ticks = encounter.getCorpseTicks();
			for (java.util.Map.Entry<NPC, net.runelite.api.coords.WorldPoint> e : encounter.getCorpseDestinations().entrySet())
			{
				LocalPoint lp = LocalPoint.fromWorld(client, e.getValue());
				Integer left = ticks.get(e.getKey());
				if (lp == null || left == null)
				{
					continue;
				}
				renderPoly(graphics, Perspective.getCanvasTilePoly(client, lp), Color.CYAN, null, (float) config.borderWidth());
				if (left > 0)
				{
					// Same as over the corpse, but gone at 0 (the corpse is on it by then)
					String text = Integer.toString(left);
					renderText(graphics, Perspective.getCanvasTextLocation(client, graphics, lp, text, 0), text, Color.CYAN);
				}
			}
		}

		if (config.xarthCorpseCountdown())
		{
			for (java.util.Map.Entry<NPC, Integer> corpse : encounter.getCorpseTicks().entrySet())
			{
				String text = Integer.toString(corpse.getValue());
				net.runelite.api.Point point = corpse.getKey().getCanvasTextLocation(graphics, text, config.textZ());
				if (point != null)
				{
					renderText(graphics, point, text, Color.CYAN);
				}
			}
		}

		NPC xarth = encounter.getBoss();
		if (xarth == null)
		{
			return;
		}

		if (config.xarthAttackCounter() && encounter.getAttackTicks() > 0)
		{
			String text = Integer.toString(encounter.getAttackTicks());
			renderText(graphics, xarth.getCanvasTextLocation(graphics, text, config.textZ()), text, encounter.getAttackColor());
		}
	}
}
