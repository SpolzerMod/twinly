package dev.twinly.ui;

import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

final class HubSettingsTab {
	private static final String[] MODIFIERS = {"ALT", "CTRL", "SHIFT", "OFF"};

	private final HubScreen hub;
	private final Map<String, TwinlyScreen.TextField> numberFields = new HashMap<>();
	private final Set<TwinlyScreen.TextField> editingNumbers = new HashSet<>();
	private float lastHeight = 400;

	HubSettingsTab(HubScreen hub) {
		this.hub = hub;
	}

	void draw(GuiGraphics g, int cx, int cy, int cw, int ch) {
		TwinlyConfig c = TwinlyConfig.get();
		Builder s = new Builder(g, cx, cw);
		float off = hub.beginScroll(g, "settings", cx - 6, cy, cw + 12, ch, lastHeight);
		s.y = Math.round(cy - off);
		int start = s.y;

		s.section(L10n.t("twinly.settings.general"));
		s.toggle("keepSessions", L10n.t("twinly.settings.keep_sessions"), null, c.keepSessions, v -> c.keepSessions = v);
		s.toggle("autoRespawn", L10n.t("twinly.settings.auto_respawn"), null, c.autoRespawn, v -> c.autoRespawn = v);
		s.toggle("antiAfk", L10n.t("twinly.settings.anti_afk"), L10n.t("twinly.settings.anti_afk_hint"), c.antiAfk, v -> c.antiAfk = v);
		if (c.antiAfk) {
			s.number("antiAfkInterval", L10n.t("twinly.settings.anti_afk_interval"), c.antiAfkIntervalSec, 5, 600,
				v -> v + (v >= 30 ? 15 : 5), v -> v - (v > 30 ? 15 : 5), v -> c.antiAfkIntervalSec = v);
		}

		s.section(L10n.t("twinly.settings.hud"));
		s.toggle("hud", L10n.t("twinly.settings.hud_show"), null, c.hud, v -> c.hud = v);
		s.toggle("hudHints", L10n.t("twinly.settings.hud_hints"), null, c.hudHints, v -> c.hudHints = v);
		s.buttons(L10n.t("twinly.settings.hud_pos"), c.hudX == 0 && c.hudY == 0 ? L10n.t("twinly.settings.hud_top_left") : null,
			new String[] {L10n.t("twinly.btn.reset"), L10n.t("twinly.btn.edit")},
			new Runnable[] {() -> {
				c.hudX = 0;
				c.hudY = 0;
				TwinlyConfig.save();
			}, () -> hub.mc().setScreen(new HudEditScreen(hub))});

		s.section(L10n.t("twinly.settings.switching"));
		String[] modLabels = {"Alt", "Ctrl", "Shift", L10n.t("twinly.settings.off")};
		int mi = Arrays.asList(MODIFIERS).indexOf(c.switchModifier);
		s.segmented(L10n.t("twinly.settings.modifier"), modLabels, Math.max(0, mi), i -> c.switchModifier = MODIFIERS[i]);
		s.buttons(L10n.t("twinly.settings.keybinds"), L10n.t("twinly.settings.menu_key", hub.hubKey()),
			new String[] {L10n.t("twinly.btn.configure")},
			new Runnable[] {() -> hub.mc().setScreen(new KeyBindsScreen(hub, hub.mc().options))});

		s.section(L10n.t("twinly.settings.notifications"));
		s.toggle("notifications", L10n.t("twinly.settings.notifications"), null, c.notifications, v -> c.notifications = v);
		boolean on = c.notifications;
		s.check("notifyMentions", L10n.t("twinly.settings.notify_mentions"), on, c.notifyMentions, v -> c.notifyMentions = v);
		s.check("notifyJoin", L10n.t("twinly.settings.notify_join"), on, c.notifyJoin, v -> c.notifyJoin = v);
		s.check("notifyLeave", L10n.t("twinly.settings.notify_leave"), on, c.notifyLeave, v -> c.notifyLeave = v);
		s.check("notifyReconnect", L10n.t("twinly.settings.notify_reconnect"), on, c.notifyReconnect, v -> c.notifyReconnect = v);
		s.check("notifyDeaths", L10n.t("twinly.settings.notify_deaths"), on, c.notifyDeaths, v -> c.notifyDeaths = v);
		s.check("notifyPacks", L10n.t("twinly.settings.notify_packs"), on, c.notifyPacks, v -> c.notifyPacks = v);

		s.section(L10n.t("twinly.settings.connection"));
		s.buttons(L10n.t("twinly.settings.proxy"), HubProxyModal.describe(c.proxy),
			new String[] {L10n.t("twinly.btn.configure")},
			new Runnable[] {() -> hub.openModal(new HubProxyModal(hub, null))});
		s.number("connectDelay", L10n.t("twinly.settings.connect_delay"), c.connectDelayMs / 1000, 0, 300,
			v -> v + 1, v -> v - 1, v -> c.connectDelayMs = v * 1000);
		s.toggle("autoReconnect", L10n.t("twinly.settings.auto_reconnect"), L10n.t("twinly.settings.auto_reconnect_hint"), c.autoReconnect, v -> c.autoReconnect = v);
		if (c.autoReconnect) {
			s.number("reconnectDelay", L10n.t("twinly.settings.reconnect_delay"), c.reconnectDelaySec, 3, 120,
				v -> v + (v >= 10 ? 5 : 1), v -> v - (v > 10 ? 5 : 1), v -> c.reconnectDelaySec = v);
		}
		lastHeight = s.y - start + 6;
		hub.endScroll(g, "settings", cx - 6, cy, cw + 12, ch, cx + cw + 7);
	}

	private final class Builder {
		final GuiGraphics g;
		final int x, w;
		int y;
		boolean first = true;

		Builder(GuiGraphics g, int x, int w) {
			this.g = g;
			this.x = x;
			this.w = w;
		}

		void section(String title) {
			y += first ? 4 : 14;
			first = false;
			HubScreen.caption(g, title.toUpperCase(Locale.ROOT), x, y + 4);
			y += 10;
		}

		private float label(String title, @Nullable String hint, boolean enabled, float lx) {
			float mid = y + HubScreen.ROW / 2f;
			Gfx.textMid(g, title, Gfx.R, 8, lx, mid, enabled ? Theme.TEXT : Theme.TEXT_MUTED);
			if (hint != null) {
				Gfx.textMid(g, hint, Gfx.R, 7, lx + Gfx.width(title, Gfx.R, 8) + 6, mid + 0.5f, Theme.TEXT_MUTED);
			}
			return mid;
		}

		private void end() {
			Gfx.rect(g, x, y + HubScreen.ROW, w, 1f / Gfx.scale(), 0x08FFFFFF);
			y += HubScreen.ROW;
		}

		void toggle(String id, String title, @Nullable String hint, boolean value, Consumer<Boolean> set) {
			boolean hover = !hub.hasModal() && hub.hovered(x, y, w, HubScreen.ROW);
			float t = hub.anim.to("row:" + id, hover);
			if (t > 0.01f) Gfx.round(g, x - 4, y + 1, w + 8, HubScreen.ROW - 2, 4, ARGB.multiplyAlpha(0x0AFFFFFF, t));
			float mid = label(title, hint, true, x);
			hub.toggleSwitch(g, id, x + w - 22, Math.round(mid) - 5, value);
			hub.hit(x, y, w, HubScreen.ROW, () -> {
				set.accept(!value);
				TwinlyConfig.save();
			});
			end();
		}

		void check(String id, String title, boolean enabled, boolean value, Consumer<Boolean> set) {
			boolean hover = enabled && !hub.hasModal() && hub.hovered(x, y, w, HubScreen.ROW);
			float t = hub.anim.to("row:" + id, hover);
			if (t > 0.01f) Gfx.round(g, x - 4, y + 1, w + 8, HubScreen.ROW - 2, 4, ARGB.multiplyAlpha(0x0AFFFFFF, t));
			float mid = label(title, null, enabled && value, x + 16);
			hub.checkbox(g, id, x + 2, Math.round(mid) - 5, enabled && value);
			if (enabled) {
				hub.hit(x, y, w, HubScreen.ROW, () -> {
					set.accept(!value);
					TwinlyConfig.save();
				});
			}
			end();
		}

		void number(String id, String title, int value, int min, int max, IntUnaryOperator up, IntUnaryOperator down, IntConsumer set) {
			TwinlyScreen.TextField f = numberFields.computeIfAbsent(id, k -> new TwinlyScreen.TextField(3, cp -> cp >= '0' && cp <= '9'));
			IntConsumer apply = v -> {
				set.accept(Math.max(min, Math.min(max, v)));
				TwinlyConfig.save();
			};
			if (hub.focused != f && editingNumbers.remove(f) && !f.value.isEmpty()) apply.accept(Integer.parseInt(f.value));
			boolean editing = hub.focused == f;
			f.onEnter = () -> hub.focused = null;

			float mid = label(title, null, true, x);
			int bx = x + w - 70, by = Math.round(mid) - 8;
			if (editing) Gfx.panel(g, bx, by, 70, 16, 5, Theme.FIELD, Theme.ACCENT);
			else Gfx.round(g, bx, by, 70, 16, 5, Theme.FIELD);
			hub.iconButton(g, bx, by, 16, Icon.REMOVE, Theme.TEXT_DIM, Theme.TEXT, () -> {
				editingNumbers.remove(f);
				apply.accept(down.applyAsInt(value));
			});
			hub.iconButton(g, bx + 54, by, 16, Icon.ADD, Theme.TEXT_DIM, Theme.TEXT, () -> {
				editingNumbers.remove(f);
				apply.accept(up.applyAsInt(value));
			});

			boolean hover = !editing && !hub.hasModal() && hub.hovered(bx + 17, by + 1, 36, 14);
			float t = hub.anim.to("num:" + id, hover);
			if (t > 0.01f) Gfx.round(g, bx + 17, by + 1, 36, 14, 4, ARGB.multiplyAlpha(0x0DFFFFFF, t));
			String num = editing ? f.value : String.valueOf(value);
			String shown = L10n.t("twinly.unit.sec", num);
			Gfx.textCenter(g, shown, Gfx.S, 8, bx + 35, mid, Theme.TEXT);
			if (editing && (System.currentTimeMillis() / 530) % 2 == 0) {
				float cx = bx + 35 - Gfx.width(shown, Gfx.S, 8) / 2f + Gfx.width(num, Gfx.S, 8) + 0.5f;
				Gfx.rect(g, cx, mid - 4.5f, 1f / Gfx.scale() * Math.max(1, Gfx.scale() / 2), 9, Theme.ACCENT_HI);
			}
			if (!editing) {
				hub.hit(bx + 17, by, 36, 16, () -> {
					f.value = "";
					hub.focused = f;
					editingNumbers.add(f);
				});
			}
			end();
		}

		void segmented(String title, String[] labels, int selected, IntConsumer pick) {
			float mid = label(title, null, true, x);
			int total = 2;
			for (String l : labels) total += Math.round(Gfx.width(l, Gfx.S, 7)) + 14;
			hub.segmented(g, x + w - total, Math.round(mid) - 8, 16, labels, selected, i -> {
				pick.accept(i);
				TwinlyConfig.save();
			});
			end();
		}

		void buttons(String title, @Nullable String hint, String[] labels, Runnable[] actions) {
			float mid = label(title, hint, true, x);
			int bx = x + w;
			for (int i = labels.length - 1; i >= 0; i--) {
				int bw = hub.buttonWidth(labels[i]);
				bx -= bw;
				hub.button(g, bx, Math.round(mid) - 8, bw, 16, labels[i], 0,
					i == labels.length - 1 ? TwinlyScreen.Style.SECONDARY : TwinlyScreen.Style.GHOST, true, actions[i]);
				bx -= 4;
			}
			end();
		}
	}
}
