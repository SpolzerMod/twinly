package dev.twinly.ui;

import dev.twinly.TwinlyClient;
import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.util.List;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.ARGB;
import org.lwjgl.glfw.GLFW;

/**
 * In-game accounts widget (top-left), Twinly toasts (bottom-right) and the switch banner.
 * Drawn at {@link Gfx#hudScale()}, so it keeps its size relative to the window.
 */
public final class Hud {
	private static final Anim ANIM = new Anim();
	private static final int MAX_ROWS = 9;
	public static final int W = 140;

	private Hud() {}

	public static void render(GuiGraphics g, DeltaTracker delta) {
		Minecraft mc = Minecraft.getInstance();
		ANIM.frame();
		boolean hidden = mc.options.hideGui || mc.getDebugOverlay().showDebugScreen();
		boolean overScreen = mc.screen instanceof TwinlyScreen;
		int hs = Gfx.hudScale();
		Gfx.begin(g, hs);
		try {
			int sw = Gfx.uiWidth(hs), sh = Gfx.uiHeight(hs);
			if (!hidden && TwinlyConfig.get().hud && SessionManager.liveCount() > 1 && !overScreen) {
				int[] b = bounds(sw, sh, false);
				renderWidget(g, b[0], b[1], false);
			}
			if (!hidden && !overScreen) Notifications.render(g, sw, sh);
			Notifications.renderBanner(g, sw);
		} finally {
			Gfx.end(g);
		}
	}

	private static final int MARGIN = 6;
	private static final int ROW_H = 13;

	/** Widget size; with preview, at least two placeholder rows. */
	public static int[] size(boolean preview) {
		int live = SessionManager.liveCount();
		int rows = Math.min(Math.max(live, preview ? 2 : 0), MAX_ROWS);
		boolean hints = TwinlyConfig.get().hudHints && !"OFF".equals(TwinlyConfig.get().switchModifier);
		int h = 19 + rows * ROW_H + (live > MAX_ROWS ? 11 : 0) + (hints ? 13 : 0) + 3;
		return new int[] {W, h};
	}

	/** Widget rectangle {x, y, w, h} in HUD units for the saved position. */
	public static int[] bounds(int sw, int sh, boolean preview) {
		int[] sz = size(preview);
		TwinlyConfig c = TwinlyConfig.get();
		int x = MARGIN + Math.round(c.hudX * Math.max(0, sw - sz[0] - MARGIN * 2));
		int y = MARGIN + Math.round(c.hudY * Math.max(0, sh - sz[1] - MARGIN * 2));
		return new int[] {x, y, sz[0], sz[1]};
	}

	/** Saves a position (top-left in HUD units) as fractions of the free space. */
	public static void place(int sw, int sh, float x, float y, boolean preview) {
		int[] sz = size(preview);
		TwinlyConfig c = TwinlyConfig.get();
		float fw = Math.max(1, sw - sz[0] - MARGIN * 2), fh = Math.max(1, sh - sz[1] - MARGIN * 2);
		c.hudX = Math.max(0, Math.min(1, (x - MARGIN) / fw));
		c.hudY = Math.max(0, Math.min(1, (y - MARGIN) / fh));
	}

	/** Toasts over Twinly screens and over menus (where the in-game HUD is not drawn). */
	public static void renderOverScreen(GuiGraphics g) {
		int hs = Gfx.hudScale();
		Gfx.begin(g, hs);
		try {
			Notifications.render(g, Gfx.uiWidth(hs), Gfx.uiHeight(hs));
		} finally {
			Gfx.end(g);
		}
	}

	public static String keyName(KeyMapping key) {
		String name = key.getTranslatedKeyMessage().getString();
		if (key.isUnbound()) return "-";
		if ("`".equals(name) || key.saveString().endsWith("grave.accent")) {
			String lang = Minecraft.getInstance().getLanguageManager().getSelected();
			if (lang != null && (lang.startsWith("ru_") || lang.startsWith("be_") || lang.startsWith("uk_"))) return "Ё";
		}
		return name;
	}

	/** The accounts widget; preview draws placeholder rows when nobody is online (for positioning). */
	public static void renderWidget(GuiGraphics g, int x, int y, boolean preview) {
		List<Session> sessions = SessionManager.sessions();
		int[] sz = size(preview);
		int h = sz[1];
		int live = SessionManager.liveCount();
		Gfx.panel(g, x, y, W, h, 5, 0xE60C0C11, 0x16FFFFFF);

		float hy = y + 9.5f;
		String hudTitle = L10n.t("twinly.hud.title");
		Gfx.textMid(g, hudTitle, Gfx.S, 7, x + 8, hy, Theme.TEXT);
		Gfx.textMid(g, String.valueOf(live), Gfx.S, 7, x + 10 + Gfx.width(hudTitle, Gfx.S, 7), hy, Theme.TEXT_MUTED);
		String key = keyName(TwinlyClient.hubKey());
		float kw = Math.max(10, Gfx.width(key, Gfx.S, 7) + 6);
		Gfx.round(g, x + W - 7 - kw, hy - 5, kw, 10, 2.5f, 0x1CFFFFFF);
		Gfx.textCenter(g, key, Gfx.S, 7, x + W - 7 - kw / 2f, hy, Theme.TEXT_DIM);
		Gfx.rect(g, x + 1, y + 18, W - 2, 1f / Gfx.scale(), 0x10FFFFFF);

		int ry = y + 19;
		int slot = 0;
		for (Session s : sessions) {
			if (s.closed) continue;
			slot++;
			if (slot > MAX_ROWS) break;
			boolean active = s.isActive();
			float t = ANIM.to(s, active);
			if (t > 0.01f) {
				Gfx.rect(g, x + 1, ry, W - 2, ROW_H, ARGB.multiplyAlpha(Theme.ACCENT_SOFT, t * 1.3f));
				Gfx.rect(g, x + 1, ry + 2, 1.5f, ROW_H - 4, ARGB.multiplyAlpha(Theme.ACCENT_HI, t));
			}
			float mid = ry + ROW_H / 2f;
			Gfx.textCenter(g, String.valueOf(slot), Gfx.S, 7, x + 9, mid, active ? Theme.ACCENT_HI : Theme.TEXT_MUTED);
			Faces.draw(g, Faces.skin(s), x + 15, Math.round(mid) - 4, 8);
			float r = x + W - 7;
			Session.Status st = s.status();
			if (st == Session.Status.ONLINE) {
				int ping = s.ping();
				String p = ping >= 0 ? String.valueOf(ping) : "-";
				r -= Gfx.pingBars(g, r, mid + 3.5f, ping) + 3;
				Gfx.textRight(g, p, Gfx.R, 7, r, mid, ping >= 0 ? Theme.TEXT_DIM : Theme.TEXT_MUTED);
				r -= Gfx.width(p, Gfx.R, 7) + 5;
			} else {
				Gfx.dots(g, r - 10, mid, Theme.WARN);
				r -= 15;
			}
			if (!active && (s.unreadChat > 0 || s.pendingScreen() != null)) {
				Gfx.circle(g, r - 2, mid, 2, s.pendingScreen() != null ? Theme.WARN : Theme.ACCENT_HI);
				r -= 7;
			}
			float nx = x + 27;
			String name = Gfx.ellipsize(s.name(), active ? Gfx.S : Gfx.R, 7, r - nx - 3);
			Gfx.textMid(g, name, active ? Gfx.S : Gfx.R, 7, nx, mid, active ? Theme.TEXT : Theme.TEXT_DIM);
			ry += ROW_H;
		}
		if (preview) {
			for (int i = slot; i < 2; i++) {
				float mid = ry + ROW_H / 2f;
				Gfx.textCenter(g, String.valueOf(i + 1), Gfx.S, 7, x + 9, mid, Theme.TEXT_MUTED);
				Gfx.round(g, x + 15, mid - 4, 8, 8, 1.5f, 0x22FFFFFF);
				Gfx.round(g, x + 27, mid - 2, 46 - i * 12, 4, 2, 0x18FFFFFF);
				ry += ROW_H;
			}
		}
		if (live > MAX_ROWS) {
			Gfx.textMid(g, L10n.t("twinly.hud.more", live - MAX_ROWS), Gfx.R, 7, x + 8, ry + 4, Theme.TEXT_MUTED);
			ry += 11;
		}
		if (TwinlyConfig.get().hudHints && !"OFF".equals(TwinlyConfig.get().switchModifier)) {
			Gfx.rect(g, x + 1, ry + 1, W - 2, 1f / Gfx.scale(), 0x10FFFFFF);
			Gfx.textMid(g, L10n.t("twinly.hud.hint", modifierLabel()), Gfx.R, 7, x + 8, ry + 8, Theme.TEXT_MUTED);
		}
	}

	public static String modifierLabel() {
		return switch (TwinlyConfig.get().switchModifier) {
			case "CTRL" -> "Ctrl";
			case "SHIFT" -> "Shift";
			case "OFF" -> "";
			default -> "Alt";
		};
	}

	/** Slot (0-based) for modifier+1..9 (modifier from the settings, no others held), else -1. */
	public static int altDigit(int key, int modifiers) {
		int need = switch (TwinlyConfig.get().switchModifier) {
			case "CTRL" -> GLFW.GLFW_MOD_CONTROL;
			case "SHIFT" -> GLFW.GLFW_MOD_SHIFT;
			case "OFF" -> 0;
			default -> GLFW.GLFW_MOD_ALT;
		};
		if (need == 0) return -1;
		int all = GLFW.GLFW_MOD_ALT | GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SHIFT | GLFW.GLFW_MOD_SUPER;
		if ((modifiers & all) != need) return -1;
		if (key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_9) return key - GLFW.GLFW_KEY_1;
		if (key >= GLFW.GLFW_KEY_KP_1 && key <= GLFW.GLFW_KEY_KP_9) return key - GLFW.GLFW_KEY_KP_1;
		return -1;
	}
}
