package dev.twinly.session;

import dev.twinly.TwinlyConfig;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Util;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Runs what {@link SessionAuto} describes. Client thread; background sessions go through
 * {@link SessionManager#runIn}, the one on screen is ticked as is.
 */
final class SessionAutomation {
	private static final long JOIN_CMD_DELAY_MS = 1500;
	private static final long DEATH_CMD_FALLBACK_MS = 1500;
	private static final long EAT_TIMEOUT_MS = 4500;

	static final class State {
		long nextAntiAfkAt;
		int antiAfkStep;
		long nextClickAt;
		boolean eating;
		int prevHotbarSlot = -1;
		long eatingStartedAt;
		boolean joinCmdDone;
		long joinedAt;
		boolean pendingDeathCmd;
		long diedAt;
		final Map<SessionAuto.CommandRule, Timer> timers = new IdentityHashMap<>();
		/** Rules are edited in place in the automation dialog: timers wait until it closes. */
		boolean editing;
	}

	/** When a timer rule runs next, and the command/interval it was scheduled for. */
	private record Timer(long next, String command, int intervalSec) {}

	private SessionAutomation() {}

	static void onLogin(Session s) {
		State st = s.autoState;
		st.joinCmdDone = false;
		st.joinedAt = Util.getMillis();
		st.timers.clear();
		st.nextAntiAfkAt = 0;
		st.nextClickAt = 0;
		st.eating = false;
		st.prevHotbarSlot = -1;
		st.pendingDeathCmd = false;
	}

	static void onDeath(Session s) {
		State st = s.autoState;
		st.eating = false;
		st.prevHotbarSlot = -1;
		for (SessionAuto.CommandRule r : s.auto.commands) {
			if (r.trigger == SessionAuto.Trigger.ON_DEATH && !r.command.isBlank()) {
				st.pendingDeathCmd = true;
				st.diedAt = Util.getMillis();
				break;
			}
		}
	}

	static void onSwitchAway(Session prev, Minecraft mc) {
		State st = prev.autoState;
		if (st.eating) {
			mc.options.keyUse.setDown(false);
		}
	}

	static void tick(Session s, Minecraft mc) {
		LocalPlayer player = mc.player;
		if (player == null || mc.level == null || mc.gameMode == null) return;
		long now = Util.getMillis();
		boolean active = s.isActive();

		tickCommands(s, player, now);

		if (player.isDeadOrDying() || player.isSpectator()) {
			stopEating(s, mc, player);
			return;
		}

		// on screen with a menu open: no clicks, eating or anti-AFK moves
		if (active && mc.screen != null) {
			if (s.autoState.eating) stopEating(s, mc, player);
			return;
		}

		tickAutoEat(s, mc, player, now, active);
		if (!s.autoState.eating) {
			tickClicker(s, mc, player, now);
		}
		tickAntiAfk(s, player, now);
	}

	private static void tickCommands(Session s, LocalPlayer player, long now) {
		State st = s.autoState;
		SessionAuto auto = s.auto;

		if (!st.joinCmdDone) {
			if (st.joinedAt == 0) st.joinedAt = now;
			if (now - st.joinedAt >= JOIN_CMD_DELAY_MS) {
				st.joinCmdDone = true;
				runByTrigger(s, SessionAuto.Trigger.ON_JOIN);
			}
		}

		if (st.pendingDeathCmd) {
			boolean alive = !player.isDeadOrDying();
			boolean fallback = !TwinlyConfig.get().autoRespawn && now - st.diedAt >= DEATH_CMD_FALLBACK_MS;
			if (alive || fallback) {
				st.pendingDeathCmd = false;
				runByTrigger(s, SessionAuto.Trigger.ON_DEATH);
			}
		}

		// first run right away (once the join delay is over), then every interval; a rule whose
		// command or interval changed counts as new
		if (!st.editing && st.joinCmdDone && !player.isDeadOrDying()) {
			for (SessionAuto.CommandRule r : auto.commands) {
				if (r.trigger != SessionAuto.Trigger.TIMER || r.command.isBlank()) continue;
				Timer t = st.timers.get(r);
				if (t == null || now >= t.next() || !t.command().equals(r.command) || t.intervalSec() != r.intervalSec) {
					st.timers.put(r, new Timer(now + r.intervalSec * 1000L, r.command, r.intervalSec));
					runCommand(s, r.command);
				}
			}
		}
		if (!st.timers.isEmpty()) {
			st.timers.keySet().removeIf(r -> r.trigger != SessionAuto.Trigger.TIMER || !auto.commands.contains(r));
		}
	}

	private static void runByTrigger(Session s, SessionAuto.Trigger trigger) {
		for (SessionAuto.CommandRule r : s.auto.commands) {
			if (r.trigger == trigger && !r.command.isBlank()) {
				runCommand(s, r.command);
			}
		}
	}

	private static void runCommand(Session s, String raw) {
		for (String part : raw.split(";")) {
			String cmd = part.strip();
			if (!cmd.isEmpty()) s.say(cmd);
		}
	}

	private static void tickAutoEat(Session s, Minecraft mc, LocalPlayer player, long now, boolean active) {
		State st = s.autoState;
		SessionAuto auto = s.auto;
		if (!auto.autoEat || player.isCreative()) {
			if (st.eating) stopEating(s, mc, player);
			return;
		}

		int food = player.getFoodData().getFoodLevel();
		if (st.eating) {
			boolean timedOut = now - st.eatingStartedAt >= EAT_TIMEOUT_MS;
			if (food > auto.eatThreshold || !player.isUsingItem() || timedOut) {
				stopEating(s, mc, player);
			} else if (active) {
				mc.options.keyUse.setDown(true);
			}
			return;
		}

		if (food > auto.eatThreshold || player.isUsingItem()) return;

		InteractionHand hand = null;
		int foodSlot = -1;
		if (isGoodFood(player.getOffhandItem())) {
			hand = InteractionHand.OFF_HAND;
		} else if (isGoodFood(player.getMainHandItem())) {
			hand = InteractionHand.MAIN_HAND;
		} else {
			Inventory inv = player.getInventory();
			for (int i = 0; i < 9; i++) {
				if (isGoodFood(inv.getItem(i))) {
					foodSlot = i;
					hand = InteractionHand.MAIN_HAND;
					break;
				}
			}
		}
		if (hand == null) return;

		if (foodSlot >= 0) {
			Inventory inv = player.getInventory();
			st.prevHotbarSlot = inv.getSelectedSlot();
			inv.setSelectedSlot(foodSlot);
		}
		InteractionResult res = mc.gameMode.useItem(player, hand);
		if (res.consumesAction() || player.isUsingItem()) {
			st.eating = true;
			st.eatingStartedAt = now;
			if (active) mc.options.keyUse.setDown(true);
		} else if (st.prevHotbarSlot >= 0) {
			player.getInventory().setSelectedSlot(st.prevHotbarSlot);
			st.prevHotbarSlot = -1;
		}
	}

	private static void stopEating(Session s, Minecraft mc, LocalPlayer player) {
		State st = s.autoState;
		if (!st.eating) return;
		st.eating = false;
		if (s.isActive()) mc.options.keyUse.setDown(false);
		if (st.prevHotbarSlot >= 0 && st.prevHotbarSlot < 9) {
			player.getInventory().setSelectedSlot(st.prevHotbarSlot);
		}
		st.prevHotbarSlot = -1;
	}

	private static boolean isGoodFood(ItemStack stack) {
		if (stack.isEmpty() || !stack.has(DataComponents.FOOD)) return false;
		Item item = stack.getItem();
		return item != Items.ROTTEN_FLESH
			&& item != Items.SPIDER_EYE
			&& item != Items.PUFFERFISH
			&& item != Items.POISONOUS_POTATO
			&& item != Items.CHORUS_FRUIT;
	}

	private static void tickClicker(Session s, Minecraft mc, LocalPlayer player, long now) {
		SessionAuto.ClickMode mode = s.auto.clickMode;
		if (mode == null || mode == SessionAuto.ClickMode.OFF) return;
		State st = s.autoState;
		if (now < st.nextClickAt) return;
		st.nextClickAt = now + s.auto.clickIntervalMs;

		HitResult hit = pickTarget(mc, player);
		if (mode == SessionAuto.ClickMode.LMB) {
			if (hit instanceof EntityHitResult eh) {
				mc.gameMode.attack(player, eh.getEntity());
				player.swing(InteractionHand.MAIN_HAND);
			} else if (hit instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) {
				mc.gameMode.startDestroyBlock(bh.getBlockPos(), bh.getDirection());
				player.swing(InteractionHand.MAIN_HAND);
			} else {
				player.resetAttackStrengthTicker();
				player.swing(InteractionHand.MAIN_HAND);
			}
		} else if (mode == SessionAuto.ClickMode.RMB) {
			for (InteractionHand hand : InteractionHand.values()) {
				InteractionResult res;
				if (hit instanceof EntityHitResult eh) {
					res = mc.gameMode.interactAt(player, eh.getEntity(), eh, hand);
					if (!res.consumesAction()) {
						res = mc.gameMode.interact(player, eh.getEntity(), hand);
					}
					if (res.consumesAction()) {
						swingIfClient(player, hand, res);
						return;
					}
				} else if (hit instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK) {
					res = mc.gameMode.useItemOn(player, hand, bh);
					if (res.consumesAction()) {
						swingIfClient(player, hand, res);
						return;
					}
				}
				if (!player.getItemInHand(hand).isEmpty()) {
					res = mc.gameMode.useItem(player, hand);
					if (res.consumesAction()) {
						swingIfClient(player, hand, res);
						return;
					}
				}
			}
		}
	}

	private static void swingIfClient(LocalPlayer player, InteractionHand hand, InteractionResult res) {
		if (res instanceof InteractionResult.Success success && success.swingSource() == InteractionResult.SwingSource.CLIENT) {
			player.swing(hand);
		}
	}

	private static @Nullable HitResult pickTarget(Minecraft mc, LocalPlayer player) {
		double blockRange = player.blockInteractionRange();
		double entityRange = player.entityInteractionRange();
		double maxRange = Math.max(blockRange, entityRange);
		Vec3 eye = player.getEyePosition(1.0F);
		Vec3 look = player.getViewVector(1.0F);
		Vec3 blockEnd = eye.add(look.scale(blockRange));
		BlockHitResult blockHit = mc.level.clip(new ClipContext(eye, blockEnd, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
		double limitSq = entityRange * entityRange;
		if (blockHit.getType() != HitResult.Type.MISS) {
			double blockDistSq = blockHit.getLocation().distanceToSqr(eye);
			if (blockDistSq < limitSq) limitSq = blockDistSq;
		}
		Vec3 entityEnd = eye.add(look.scale(maxRange));
		AABB box = player.getBoundingBox().expandTowards(look.scale(maxRange)).inflate(1.0);
		EntityHitResult entityHit = ProjectileUtil.getEntityHitResult(
			player, eye, entityEnd, box,
			(Entity e) -> !e.isSpectator() && e.isPickable(),
			limitSq
		);
		return entityHit != null ? entityHit : blockHit;
	}

	private static void tickAntiAfk(Session s, LocalPlayer player, long now) {
		if (!s.auto.effectiveAntiAfk()) {
			s.autoState.nextAntiAfkAt = 0;
			return;
		}
		State st = s.autoState;
		long interval = s.auto.effectiveAntiAfkIntervalSec() * 1000L;
		if (st.nextAntiAfkAt == 0) {
			st.nextAntiAfkAt = now + interval;
			return;
		}
		if (now < st.nextAntiAfkAt) return;
		st.nextAntiAfkAt = now + interval;
		float delta = (st.antiAfkStep++ & 1) == 0 ? 0.5f : -0.5f;
		player.setYRot(player.getYRot() + delta);
		player.swing(InteractionHand.MAIN_HAND);
	}
}
