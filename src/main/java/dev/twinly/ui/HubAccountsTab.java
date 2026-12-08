package dev.twinly.ui;

import dev.twinly.L10n;
import dev.twinly.account.Account;
import dev.twinly.account.AccountStore;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;

final class HubAccountsTab {
	private static final SimpleDateFormat DATE = new SimpleDateFormat("dd.MM HH:mm");

	private final HubScreen hub;
	private @Nullable String confirmRemove;

	HubAccountsTab(HubScreen hub) {
		this.hub = hub;
	}

	void resetConfirm() {
		confirmRemove = null;
	}

	void draw(GuiGraphics g, int cx, int cy, int cw, int ch, int right, int top) {
		List<Account> accounts = AccountStore.all();
		int r = hub.action(g, right, top, "Microsoft", Icon.ADD, TwinlyScreen.Style.PRIMARY, () -> hub.openModal(new HubAuthModals.Microsoft(hub, null)));
		hub.action(g, r, top, L10n.t("twinly.account.offline"), Icon.ADD, TwinlyScreen.Style.SECONDARY, () -> hub.openModal(new HubAuthModals.Offline(hub, null)));

		boolean wide = cw >= 380;
		float nameX = cx + 4, typeX = cx + cw * 0.46f, rightX = cx + cw - 4;
		HubScreen.caption(g, L10n.t("twinly.col.nick"), nameX, cy + 4);
		if (wide) HubScreen.caption(g, L10n.t("twinly.col.type"), typeX, cy + 4);
		HubScreen.captionRight(g, L10n.t("twinly.col.last_used"), rightX, cy + 4);
		int ly = cy + 11;
		Gfx.rect(g, cx, ly, cw, 1f / Gfx.scale(), HubScreen.LINE);
		int footerY = cy + ch - 4;
		int lh = footerY - 10 - ly;
		float offY = hub.beginScroll(g, "accounts", cx, ly + 1, cw, lh, accounts.size() * HubScreen.ROW);
		for (int i = 0; i < accounts.size(); i++) {
			int y = Math.round(ly + 1 + i * HubScreen.ROW - offY);
			if (y + HubScreen.ROW >= ly && y <= ly + lh) {
				drawRow(g, accounts.get(i), cx, y, cw, wide, nameX, typeX, rightX);
			}
		}
		hub.endScroll(g, "accounts", cx, ly + 1, cw, lh, cx + cw + 6);
		hub.footer(g, L10n.t(hub.canAdd() ? "twinly.accounts.footer_connect" : "twinly.accounts.footer_local"), cx, cw, footerY);
	}

	private void drawRow(GuiGraphics g, Account a, int x, int y, int w, boolean wide, float nameX, float typeX, float rightX) {
		boolean hover = !hub.hasModal() && hub.hovered(x, y, w, HubScreen.ROW);
		float t = hub.anim.to(a, hover);
		if (t > 0.01f) Gfx.round(g, x, y + 1, w, HubScreen.ROW - 2, 4, ARGB.multiplyAlpha(0x0DFFFFFF, t));
		Gfx.rect(g, x + 4, y + HubScreen.ROW, w - 8, 1f / Gfx.scale(), 0x08FFFFFF);
		float mid = y + HubScreen.ROW / 2f;
		int fs = 14;
		int fx = Math.round(nameX), fy = Math.round(mid) - fs / 2;
		Faces.draw(g, Faces.skin(a.uuid, a.name), fx, fy, fs);

		float right = rightX;
		int by = Math.round(mid) - 8;
		Session session = SessionManager.sessionOf(a);
		boolean removable = a.type != Account.Type.LAUNCHER && session == null;
		boolean confirm = a.id.equals(confirmRemove);
		if (session != null) {
			String label = L10n.t(session.isActive() ? "twinly.badge.active" : "twinly.badge.in_game");
			int color = session.isActive() ? Theme.ACCENT_HI : Theme.OK;
			float lw = Gfx.width(label, Gfx.S, 7);
			Gfx.textRight(g, label, Gfx.S, 7, right, mid, color);
			Gfx.circle(g, right - lw - 6, mid, 2, color);
			right -= lw + 14;
		} else if (hover) {
			if (removable) {
				if (confirm) {
					String del = L10n.t("twinly.btn.delete");
					int dw = hub.buttonWidth(del);
					hub.button(g, Math.round(right) - dw, by, dw, 16, del, 0, TwinlyScreen.Style.DANGER, true, () -> {
						AccountStore.remove(a);
						confirmRemove = null;
						Notifications.push(Notifications.Kind.INFO, L10n.t("twinly.notify.account_removed"), a.name);
					});
					right -= dw + 4;
					hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.CLOSE, Theme.TEXT_DIM, Theme.TEXT, L10n.t("twinly.tip.keep"), () -> confirmRemove = null);
					right -= 20;
				} else {
					hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.TRASH, Theme.TEXT_DIM, Theme.DANGER, L10n.t("twinly.tip.delete_account"), () -> confirmRemove = a.id);
					right -= 20;
				}
			}
			if (!confirm) {
				hub.iconButton(g, Math.round(right) - 16, by, 16, Icon.GLOBE, Theme.TEXT_DIM, Theme.TEXT, L10n.t("twinly.tip.proxy"),
					() -> hub.openModal(new HubProxyModal(hub, a)));
				right -= 20;
			}
			if (hub.canAdd() && !confirm) {
				String conn = L10n.t("twinly.btn.connect");
				int bw = hub.buttonWidth(conn, Icon.PLUG);
				if (right - bw > x + 90) {
					hub.button(g, Math.round(right) - bw, by, bw, 16, conn, Icon.PLUG, TwinlyScreen.Style.PRIMARY, true, () -> hub.openModal(new HubConnectModal(hub, a)));
					right -= bw + 6;
				}
			}
		} else {
			String last = a.lastUsedAt > 0 ? DATE.format(new Date(a.lastUsedAt)) : "-";
			Gfx.textRight(g, last, Gfx.R, 7, right, mid, Theme.TEXT_MUTED);
			right -= Gfx.width(last, Gfx.R, 7) + 8;
		}
		if (!hover && confirm) confirmRemove = null;

		float tx = fx + fs + 7;
		float nameMax = (wide ? typeX : right) - tx - 8;
		Gfx.textMid(g, Gfx.ellipsize(a.name, Gfx.S, 8, nameMax), Gfx.S, 8, tx, mid, Theme.TEXT);
		if (wide && typeX < right - 20) {
			Gfx.circle(g, typeX + 2, mid, 2, a.isOffline() ? Theme.WARN : Theme.INFO);
			String type = a.typeLabel() + (a.type == Account.Type.LAUNCHER ? " · " + L10n.t("twinly.account.launcher") : "");
			if (a.proxyMode == Account.ProxyMode.CUSTOM) type += " · " + L10n.t("twinly.proxy.badge");
			Gfx.textMid(g, Gfx.ellipsize(type, Gfx.R, 7, right - typeX - 16), Gfx.R, 7, typeX + 8, mid, Theme.TEXT_DIM);
		}
	}
}
