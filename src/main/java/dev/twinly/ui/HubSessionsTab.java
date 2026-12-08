package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.session.Session;
import dev.twinly.session.SessionConnector;
import dev.twinly.session.SessionManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.ARGB;

final class HubSessionsTab {
	private final HubScreen hub;

	HubSessionsTab(HubScreen hub) {
		this.hub = hub;
	}

	void draw(GuiGraphics g, int cx, int cy, int cw, int ch, int right, int top) {
		List<Session> list = new ArrayList<>(SessionManager.sessions());
		int r = right;
		if (hub.canAdd()) {
			r = hub.action(g, r, top, L10n.t("twinly.btn.connect"), Icon.ADD, TwinlyScreen.Style.PRIMARY, () -> hub.openModal(new HubConnectModal(hub, null)));
			r = hub.action(g, r, top, L10n.t("twinly.btn.profiles"), Icon.BOOKMARK, TwinlyScreen.Style.SECONDARY, () -> hub.openModal(new HubProfilesModal(hub)));
		}
		if (list.stream().anyMatch(Session::isPlayable)) {
			r = hub.action(g, r, top, L10n.t("twinly.btn.broadcast"), Icon.SEND, TwinlyScreen.Style.SECONDARY, () -> hub.openModal(new HubChatModals.Broadcast(hub)));
		}
		if (list.stream().anyMatch(s -> s.closed) && hub.canAdd()) {
			hub.action(g, r, top, L10n.t("twinly.btn.clear_disconnected"), 0, TwinlyScreen.Style.GHOST, () -> SessionManager.pruneClosed(false));
		}

		int footerY = cy + ch - 4;
		if (list.isEmpty()) {
			float my = cy + (ch - 20) / 2f;
			boolean local = hub.mc().isLocalServer();
			String title = L10n.t(local ? "twinly.sessions.singleplayer" : "twinly.sessions.empty");
			String sub = L10n.t(local ? "twinly.sessions.singleplayer_sub" : "twinly.sessions.empty_sub");
			Gfx.textCenter(g, title, Gfx.S, 8, cx + cw / 2f, my - 6, Theme.TEXT);
			Gfx.textCenter(g, sub, Gfx.R, 7, cx + cw / 2f, my + 7, Theme.TEXT_DIM);
			return;
		}

		boolean wide = cw >= 380;
		float nameX = cx + 22, serverX = cx + cw * 0.42f, pingR = cx + cw - 4;
		HubScreen.caption(g, "#", cx + 4, cy + 4);
		HubScreen.caption(g, L10n.t("twinly.col.account"), nameX, cy + 4);
		if (wide) HubScreen.caption(g, L10n.t("twinly.col.server"), serverX, cy + 4);
		HubScreen.captionRight(g, L10n.t("twinly.col.ping"), pingR, cy + 4);
		int ly = cy + 11;
		Gfx.rect(g, cx, ly, cw, 1f / Gfx.scale(), HubScreen.LINE);
		int listH = footerY - 10 - ly;
		float off = hub.beginScroll(g, "sessions", cx, ly + 1, cw, listH, list.size() * HubScreen.ROW);
		int slot = 0;
		for (int i = 0; i < list.size(); i++) {
			Session s = list.get(i);
			int number = s.closed ? -1 : ++slot;
			int y = Math.round(ly + 1 + i * HubScreen.ROW - off);
			if (y + HubScreen.ROW >= ly && y <= ly + listH) {
				drawRow(g, s, number, cx, y, cw, wide, nameX, serverX, pingR);
			}
		}
		hub.endScroll(g, "sessions", cx, ly + 1, cw, listH, cx + cw + 6);

		String mod = Hud.modifierLabel();
		String hint = hub.inMenu() ? L10n.t("twinly.sessions.hint_menu")
			: mod.isEmpty() ? L10n.t("twinly.sessions.hint_click")
			: L10n.t("twinly.sessions.hint_hotkey", mod);
		hub.footer(g, L10n.t("twinly.sessions.footer", hint, hub.hubKey()), cx, cw, footerY);
	}

	private void drawRow(GuiGraphics g, Session s, int number, int x, int y, int w, boolean wide, float nameX, float serverX, float pingR) {
		boolean active = s.isActive();
		Session.Status st = s.status();
		boolean online = st == Session.Status.ONLINE;
		boolean playable = online && !active;
		boolean hover = !hub.hasModal() && hub.hovered(x, y, w, HubScreen.ROW);
		float t = hub.anim.to(s, hover);
		if (active) {
			Gfx.round(g, x, y + 1, w, HubScreen.ROW - 2, 4, Theme.ACCENT_SOFT);
			Gfx.round(g, x, y + 7, 2, HubScreen.ROW - 14, 1, Theme.ACCENT_HI);
		} else if (t > 0.01f) {
			Gfx.round(g, x, y + 1, w, HubScreen.ROW - 2, 4, ARGB.multiplyAlpha(0x0DFFFFFF, t));
		}
		Gfx.rect(g, x + 4, y + HubScreen.ROW, w - 8, 1f / Gfx.scale(), 0x08FFFFFF);
		Runnable play = () -> {
			if (SessionManager.switchTo(s)) hub.mc().setScreen(null);
		};
		if (playable) hub.hit(x, y, w, HubScreen.ROW, play);

		float mid = y + HubScreen.ROW / 2f;
		Gfx.textCenter(g, number > 0 ? String.valueOf(number) : "-", Gfx.S, 7, x + 8, mid, active ? Theme.ACCENT_HI : Theme.TEXT_MUTED);
		int fs = 14;
		int fx = Math.round(nameX), fy = Math.round(mid) - fs / 2;
		Faces.draw(g, Faces.skin(s), fx, fy, fs);
		if (!online && !active) Gfx.rect(g, fx, fy, fs, fs, 0xA0121218);

		float right = pingR;
		int by = Math.round(mid) - 8;
		Runnable chat = () -> hub.openModal(new HubChatModals.Chat(hub, s));
		if (st == Session.Status.DISCONNECTED) {
			hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.CLOSE, Theme.TEXT_DIM, Theme.TEXT, L10n.t("twinly.tip.remove_list"), () -> SessionManager.remove(s));
			right -= 18;
			if (s.hasChat()) {
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.COMMENT, Theme.TEXT_DIM, Theme.TEXT, L10n.t("twinly.tip.chat"), chat);
				right -= 18;
			}
			if (s.serverData != null && s.managed && hub.canAdd()) {
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.REFRESH, Theme.TEXT_DIM, Theme.ACCENT_HI, L10n.t("twinly.tip.reconnect"), () -> {
					SessionManager.remove(s);
					String err = SessionConnector.connect(s.account, s.serverData);
					if (err != null) Notifications.push(Notifications.Kind.DANGER, L10n.t("twinly.notify.failed"), err);
				});
				right -= 18;
			}
		} else if (hover) {
			String why = L10n.t(active ? "twinly.tip.leave_server" : online ? "twinly.tip.disconnect" : "twinly.tip.cancel_join");
			hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.SIGN_OUT, Theme.TEXT_DIM, Theme.DANGER, why,
				() -> SessionManager.closeSession(s, L10n.c("twinly.disconnect.user")));
			right -= 20;
			if (online) {
				boolean hasAuto = s.auto.hasAny();
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.GEAR, hasAuto ? Theme.ACCENT_HI : Theme.TEXT_DIM, Theme.ACCENT_HI,
					L10n.t("twinly.tip.auto"), () -> hub.openModal(new HubAutoModal(hub, s)));
				right -= 20;
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.COMMENT, Theme.TEXT_DIM, Theme.TEXT, L10n.t("twinly.tip.chat"), chat);
				right -= 20;
			}
			if (playable) {
				String playLabel = L10n.t("twinly.btn.play");
				int bw = hub.buttonWidth(playLabel);
				hub.button(g, Math.round(right) - bw, by, bw, 16, playLabel, 0, TwinlyScreen.Style.PRIMARY, true, play);
				right -= bw + 6;
			}
		} else if (online) {
			int ping = s.ping();
			right -= Gfx.pingBars(g, right, mid + 3.5f, ping) + 4;
			String p = Gfx.pingLabel(ping);
			Gfx.textRight(g, p, Gfx.R, 7, right, mid, ping >= 0 ? Theme.TEXT_DIM : Theme.TEXT_MUTED);
			right -= Gfx.width(p, Gfx.R, 7) + 8;
		} else {
			Gfx.dots(g, right - 11, mid, Theme.WARN);
			right -= 18;
		}

		float tx = fx + fs + 7;
		float nameMax = (wide ? serverX : right) - tx - 8;
		String badge = active ? L10n.t("twinly.badge.active") : s.unreadChat > 0 ? (s.unreadChat > 99 ? "99+" : String.valueOf(s.unreadChat)) : null;
		float bw = badge != null ? Gfx.width(badge, Gfx.S, 7) + 8 : 0;
		String shown = Gfx.ellipsize(s.name(), Gfx.S, 8, Math.max(20, nameMax - (badge != null ? bw + 5 : 0)));
		Gfx.textMid(g, shown, Gfx.S, 8, tx, mid, online || active ? Theme.TEXT : Theme.TEXT_DIM);
		if (online && !active && !hub.hasModal() && hub.hovered(fx, y, Math.round(tx + Gfx.width(shown, Gfx.S, 8)) - fx, HubScreen.ROW)) {
			hub.tooltip(L10n.t("twinly.sessions.stats", String.format(Locale.ROOT, "%.2f", s.tickMicros() / 1000f), s.packetsPerSecond(), s.deferredChunks()));
		}
		if (badge != null) {
			float bx = tx + Gfx.width(shown, Gfx.S, 8) + 5;
			Gfx.round(g, bx, mid - 5, bw, 10, 3, active ? 0x335E52F2 : 0x1CFFFFFF);
			Gfx.textMid(g, badge, Gfx.S, 7, bx + 4, mid, active ? Theme.ACCENT_HI : Theme.TEXT_DIM);
		}
		if (online && s.auto.hasAny()) {
			float gx = tx + Gfx.width(shown, Gfx.S, 8) + (badge != null ? bw + 9 : 6);
			if (gx + 10 < (wide ? serverX : right)) {
				Gfx.icon(g, Icon.GEAR, 8, gx + 4, mid, Theme.ACCENT_HI);
			}
		}

		String line;
		int color;
		switch (st) {
			case ONLINE -> {
				line = s.serverAddress();
				color = Theme.TEXT_DIM;
				if (!active && s.pendingScreen() != null) {
					line = L10n.t("twinly.status.pending_screen");
					color = Theme.WARN;
				}
			}
			case DISCONNECTED -> {
				int in = SessionManager.reconnectIn(s);
				line = in >= 0 ? L10n.t("twinly.status.reconnect_in", in)
					: s.disconnectReason != null ? s.disconnectReason.getString() : L10n.t("twinly.status.connection_closed");
				color = in >= 0 ? Theme.WARN : 0xFFC2566A;
			}
			default -> {
				line = s.statusMessage != null ? s.statusMessage.getString() : st.label() + "…";
				color = Theme.WARN;
			}
		}
		line = line.replace('\n', ' ');
		if (wide) {
			Gfx.textMid(g, Gfx.ellipsize(line, Gfx.R, 7, right - serverX - 8), Gfx.R, 7, serverX, mid, color);
		} else if (!online || (!active && s.pendingScreen() != null)) {
			if (hover && Gfx.width(line, Gfx.R, 7) > 0) hub.tooltip(line);
		}
	}
}
