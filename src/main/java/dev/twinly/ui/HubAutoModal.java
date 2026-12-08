package dev.twinly.ui;

import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import dev.twinly.session.Session;
import dev.twinly.session.SessionAuto;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

final class HubAutoModal implements HubModal {
	private static final int ROW = 24;
	private static final SessionAuto.ClickMode[] CLICK_MODES = {
		SessionAuto.ClickMode.OFF, SessionAuto.ClickMode.LMB, SessionAuto.ClickMode.RMB
	};

	private final HubScreen hub;
	private final Session session;
	private static final SessionAuto.Trigger[] TRIGGERS = SessionAuto.Trigger.values();

	private final Map<SessionAuto.CommandRule, TwinlyScreen.TextField> cmdFields = new IdentityHashMap<>();
	private final Map<String, TwinlyScreen.TextField> numberFields = new HashMap<>();
	private final Set<TwinlyScreen.TextField> editingNumbers = new HashSet<>();
	private float lastHeight = 320;

	HubAutoModal(HubScreen hub, Session session) {
		this.hub = hub;
		this.session = session;
	}

	private TwinlyScreen.TextField cmdField(SessionAuto.CommandRule rule) {
		return cmdFields.computeIfAbsent(rule, r -> {
			TwinlyScreen.TextField f = new TwinlyScreen.TextField(256, HubScreen::chatChar);
			f.value = r.command;
			f.onEnter = () -> hub.focused = null;
			return f;
		});
	}

	@Override
	public int width() {
		return 380;
	}

	@Override
	public int height() {
		return 340;
	}

	@Override
	public void opened() {
		session.editingAuto(true);
	}

	@Override
	public void closed() {
		syncCommands();
		session.auto.clamp();
		session.editingAuto(false);
	}

	private void syncCommands() {
		for (SessionAuto.CommandRule r : session.auto.commands) {
			TwinlyScreen.TextField f = cmdFields.get(r);
			if (f != null) r.command = f.value.strip();
		}
	}

	private void resetAll() {
		SessionAuto a = session.auto;
		a.antiAfk = false;
		a.antiAfkIntervalSec = 45;
		a.clickMode = SessionAuto.ClickMode.OFF;
		a.clickIntervalMs = 600;
		a.autoEat = false;
		a.eatThreshold = 14;
		a.commands.clear();
		cmdFields.clear();
		editingNumbers.clear();
		hub.focused = null;
	}

	@Override
	public void draw(GuiGraphics g, int x, int y, int w, int h) {
		syncCommands();
		SessionAuto a = session.auto;
		hub.modalHeader(g, x, y, w, L10n.t("twinly.auto.title", session.name()));

		int ix = x + 16, iw = w - 32;
		int top = y + 36, listH = y + h - 42 - top;
		float off = hub.beginScroll(g, "auto:" + session.id, ix - 4, top, iw + 8, listH, lastHeight);
		int sy = Math.round(top - off);
		int start = sy;

		sy = section(g, ix, sy, L10n.t("twinly.auto.section.anti_afk"), true);
		String afkHint = !a.antiAfk && TwinlyConfig.get().antiAfk ? L10n.t("twinly.auto.global_on") : null;
		sy = toggle(g, ix, sy, iw, "auto:afk", L10n.t("twinly.auto.anti_afk"), afkHint, a.antiAfk, v -> a.antiAfk = v);
		if (a.antiAfk) {
			sy = number(g, ix, sy, iw, "auto:afkInt", L10n.t("twinly.auto.interval"), a.antiAfkIntervalSec, 5, 600,
				L10n.t("twinly.unit.sec", "%s"), 3,
				v -> v + (v >= 30 ? 15 : 5), v -> v - (v > 30 ? 15 : 5), v -> a.antiAfkIntervalSec = v);
		}

		sy = section(g, ix, sy, L10n.t("twinly.auto.section.clicker"), false);
		String[] clickLabels = {L10n.t("twinly.settings.off"), L10n.t("twinly.auto.lmb"), L10n.t("twinly.auto.rmb")};
		int cm = a.clickMode == SessionAuto.ClickMode.LMB ? 1 : a.clickMode == SessionAuto.ClickMode.RMB ? 2 : 0;
		sy = segmented(g, ix, sy, iw, L10n.t("twinly.auto.click_button"), clickLabels, cm, i -> a.clickMode = CLICK_MODES[i]);
		if (a.clickMode != SessionAuto.ClickMode.OFF) {
			sy = number(g, ix, sy, iw, "auto:clickInt", L10n.t("twinly.auto.interval"), a.clickIntervalMs, 50, 60_000,
				L10n.t("twinly.unit.ms", "%s"), 5,
				v -> v + (v >= 1000 ? 500 : v >= 200 ? 100 : 50),
				v -> v - (v > 1000 ? 500 : v > 200 ? 100 : 50),
				v -> a.clickIntervalMs = v);
		}

		sy = section(g, ix, sy, L10n.t("twinly.auto.section.auto_eat"), false);
		sy = toggle(g, ix, sy, iw, "auto:eat", L10n.t("twinly.auto.auto_eat"), null, a.autoEat, v -> a.autoEat = v);
		if (a.autoEat) {
			sy = number(g, ix, sy, iw, "auto:eatThr", L10n.t("twinly.auto.eat_threshold"), a.eatThreshold, 1, 19,
				"%s/20", 2, v -> v + 1, v -> v - 1, v -> a.eatThreshold = v);
		}

		sy = section(g, ix, sy, L10n.t("twinly.auto.section.commands"), false);
		String[] triggerLabels = {
			L10n.t("twinly.auto.trigger.join"), L10n.t("twinly.auto.trigger.death"), L10n.t("twinly.auto.trigger.timer")
		};
		for (SessionAuto.CommandRule r : a.commands) {
			String rid = "auto:rule:" + System.identityHashCode(r);
			int tm = r.trigger.ordinal();
			sy = segmented(g, ix, sy, iw - 22, L10n.t("twinly.auto.trigger"), triggerLabels, tm, i -> r.trigger = TRIGGERS[i]);
			hub.iconButton(g, ix + iw - 16, sy - ROW / 2 - 8, 16, Icon.TRASH, Theme.TEXT_DIM, Theme.TEXT, () -> {
				a.commands.remove(r);
				cmdFields.remove(r);
			});
			TwinlyScreen.TextField f = cmdField(r);
			hub.field(g, f, ix, sy + 2, iw, 18, L10n.t("twinly.auto.cmd_hint"));
			sy += 24;
			if (r.trigger == SessionAuto.Trigger.TIMER) {
				sy = number(g, ix, sy, iw, rid + ":int", L10n.t("twinly.auto.period"), r.intervalSec, 5, 3600,
					L10n.t("twinly.unit.sec", "%s"), 4,
					v -> v + (v >= 60 ? 30 : 5), v -> v - (v > 60 ? 30 : 5), v -> r.intervalSec = v);
			}
			sy += 4;
		}
		String add = L10n.t("twinly.auto.add_rule");
		hub.button(g, ix, sy + 4, hub.buttonWidth(add, Icon.ADD), 18, add, Icon.ADD, TwinlyScreen.Style.GHOST, true, () -> {
			SessionAuto.CommandRule r = new SessionAuto.CommandRule();
			a.commands.add(r);
			hub.focused = cmdField(r);
		});
		sy += 26;

		lastHeight = sy - start + 8;
		hub.endScroll(g, "auto:" + session.id, ix - 4, top, iw + 8, listH);

		int by = y + h - 30;
		String done = L10n.t("twinly.btn.done");
		int dw = hub.buttonWidth(done);
		hub.button(g, ix + iw - dw, by, dw, 18, done, 0, TwinlyScreen.Style.PRIMARY, true, () -> hub.openModal(null));
		if (a.hasAny()) {
			String reset = L10n.t("twinly.btn.reset");
			int rw = hub.buttonWidth(reset);
			hub.button(g, ix, by, rw, 18, reset, 0, TwinlyScreen.Style.GHOST, true, this::resetAll);
		}
	}

	private int section(GuiGraphics g, int x, int y, String title, boolean first) {
		y += first ? 2 : 12;
		HubScreen.caption(g, title.toUpperCase(Locale.ROOT), x, y + 4);
		return y + 10;
	}

	private int toggle(GuiGraphics g, int x, int y, int w, String id, String title, @Nullable String hint, boolean value, Consumer<Boolean> set) {
		boolean hover = hub.hovered(x, y, w, ROW);
		float t = hub.anim.to(id, hover);
		if (t > 0.01f) Gfx.round(g, x - 4, y + 1, w + 8, ROW - 2, 4, ARGB.multiplyAlpha(0x0AFFFFFF, t));
		float mid = y + ROW / 2f;
		Gfx.textMid(g, title, Gfx.R, 8, x, mid, Theme.TEXT);
		if (hint != null) {
			Gfx.textMid(g, hint, Gfx.R, 7, x + Gfx.width(title, Gfx.R, 8) + 6, mid + 0.5f, Theme.ACCENT_HI);
		}
		hub.toggleSwitch(g, id, x + w - 22, Math.round(mid) - 5, value);
		hub.hit(x, y, w, ROW, () -> set.accept(!value));
		Gfx.rect(g, x, y + ROW, w, 1f / Gfx.scale(), 0x08FFFFFF);
		return y + ROW;
	}

	private int segmented(GuiGraphics g, int x, int y, int w, String title, String[] labels, int selected, IntConsumer pick) {
		float mid = y + ROW / 2f;
		Gfx.textMid(g, title, Gfx.R, 8, x, mid, Theme.TEXT);
		int total = 2;
		for (String l : labels) total += Math.round(Gfx.width(l, Gfx.S, 7)) + 14;
		hub.segmented(g, x + w - total, Math.round(mid) - 8, 16, labels, selected, pick);
		Gfx.rect(g, x, y + ROW, w, 1f / Gfx.scale(), 0x08FFFFFF);
		return y + ROW;
	}

	private int number(GuiGraphics g, int x, int y, int w, String id, String title, int value, int min, int max,
			String fmt, int maxDigits, IntUnaryOperator up, IntUnaryOperator down, IntConsumer set) {
		TwinlyScreen.TextField f = numberFields.computeIfAbsent(id, k -> new TwinlyScreen.TextField(maxDigits, cp -> cp >= '0' && cp <= '9'));
		IntConsumer apply = v -> set.accept(Math.max(min, Math.min(max, v)));
		if (hub.focused != f && editingNumbers.remove(f) && !f.value.isEmpty()) {
			try {
				apply.accept(Integer.parseInt(f.value));
			} catch (NumberFormatException ignored) {
			}
		}
		boolean editing = hub.focused == f;
		f.onEnter = () -> hub.focused = null;

		float mid = y + ROW / 2f;
		Gfx.textMid(g, title, Gfx.R, 8, x, mid, Theme.TEXT);
		int bw = 82;
		int bx = x + w - bw, by = Math.round(mid) - 8;
		if (editing) Gfx.panel(g, bx, by, bw, 16, 5, Theme.FIELD, Theme.ACCENT);
		else Gfx.round(g, bx, by, bw, 16, 5, Theme.FIELD);
		hub.iconButton(g, bx, by, 16, Icon.REMOVE, Theme.TEXT_DIM, Theme.TEXT, () -> {
			editingNumbers.remove(f);
			apply.accept(down.applyAsInt(value));
		});
		hub.iconButton(g, bx + bw - 16, by, 16, Icon.ADD, Theme.TEXT_DIM, Theme.TEXT, () -> {
			editingNumbers.remove(f);
			apply.accept(up.applyAsInt(value));
		});

		boolean hover = !editing && hub.hovered(bx + 17, by + 1, bw - 34, 14);
		float t = hub.anim.to("num:" + id, hover);
		if (t > 0.01f) Gfx.round(g, bx + 17, by + 1, bw - 34, 14, 4, ARGB.multiplyAlpha(0x0DFFFFFF, t));
		String num = editing ? f.value : String.valueOf(value);
		String shown = String.format(Locale.ROOT, fmt, num);
		Gfx.textCenter(g, shown, Gfx.S, 8, bx + bw / 2f, mid, Theme.TEXT);
		if (editing && (System.currentTimeMillis() / 530) % 2 == 0) {
			float cx = bx + bw / 2f - Gfx.width(shown, Gfx.S, 8) / 2f + Gfx.width(num, Gfx.S, 8) + 0.5f;
			Gfx.rect(g, cx, mid - 4.5f, 1f / Gfx.scale() * Math.max(1, Gfx.scale() / 2), 9, Theme.ACCENT_HI);
		}
		if (!editing) {
			hub.hit(bx + 17, by, bw - 34, 16, () -> {
				f.value = "";
				hub.focused = f;
				editingNumbers.add(f);
			});
		}
		Gfx.rect(g, x, y + ROW, w, 1f / Gfx.scale(), 0x08FFFFFF);
		return y + ROW;
	}
}
