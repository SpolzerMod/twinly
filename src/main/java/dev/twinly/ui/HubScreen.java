package dev.twinly.ui;

import dev.twinly.TwinlyClient;
import dev.twinly.L10n;
import dev.twinly.account.AccountStore;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ARGB;
import net.minecraft.util.StringUtil;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

public final class HubScreen extends TwinlyScreen {
	public enum Tab {
		SESSIONS("twinly.tab.sessions", Icon.PLAY),
		ACCOUNTS("twinly.tab.accounts", Icon.ACCOUNT),
		SETTINGS("twinly.tab.settings", Icon.GEAR);

		final String key;
		final int icon;

		Tab(String key, int icon) {
			this.key = key;
			this.icon = icon;
		}

		String label() {
			return L10n.t(key);
		}
	}

	static final int ROW = 24;
	static final int LINE = 0x0CFFFFFF;

	private final HubSessionsTab sessionsTab = new HubSessionsTab(this);
	private final HubAccountsTab accountsTab = new HubAccountsTab(this);
	private final HubSettingsTab settingsTab = new HubSettingsTab(this);

	private Tab tab;
	private @Nullable HubModal modal;
	private int headerLeft;

	public HubScreen(@Nullable Screen parent) {
		this(parent, null);
	}

	public HubScreen(@Nullable Screen parent, @Nullable Tab tab) {
		super(Component.literal("Twinly"), parent);
		if (tab == null) {
			boolean inGame = Minecraft.getInstance().level != null || SessionManager.liveCount() > 0;
			tab = inGame ? Tab.SESSIONS : Tab.ACCOUNTS;
		}
		this.tab = tab;
	}

	@Override
	public void tick() {
		if (modal != null) modal.tick();
	}

	Minecraft mc() {
		return this.minecraft;
	}

	boolean hasModal() {
		return modal != null;
	}

	boolean isModal(HubModal m) {
		return modal == m;
	}

	void setTab(Tab t) {
		this.tab = t;
		accountsTab.resetConfirm();
	}

	void openModal(@Nullable HubModal m) {
		if (modal != null && modal != m) modal.closed();
		modal = m;
		focused = null;
		resetScroll("modal");
		if (m != null) m.opened();
	}

	void closeModal() {
		HubModal m = modal;
		openModal(m != null ? m.back() : null);
	}

	boolean inMenu() {
		return this.minecraft.level == null;
	}

	String hubKey() {
		return Hud.keyName(TwinlyClient.hubKey());
	}

	boolean canAdd() {
		return !this.minecraft.isLocalServer();
	}

	static boolean chatChar(int cp) {
		return StringUtil.isAllowedChatCharacter(cp);
	}

	static void caption(GuiGraphics g, String text, float x, float cy) {
		Gfx.textMid(g, text, Gfx.S, 7, x, cy, Theme.TEXT_MUTED);
	}

	static void captionRight(GuiGraphics g, String text, float right, float cy) {
		Gfx.textRight(g, text, Gfx.S, 7, right, cy, Theme.TEXT_MUTED);
	}

	void footer(GuiGraphics g, String text, int cx, int cw, float y) {
		Gfx.textMid(g, Gfx.ellipsize(text, Gfx.R, 7, cw), Gfx.R, 7, cx, y, Theme.TEXT_MUTED);
	}

	int action(GuiGraphics g, int right, int top, String label, int icon, Style style, Runnable run) {
		int w = buttonWidth(label, icon);
		if (right - w < headerLeft) {
			headerLeft = Integer.MAX_VALUE;
			return right;
		}
		button(g, right - w, top, w, 18, label, icon, style, true, run);
		return right - w - 6;
	}

	void modalHeader(GuiGraphics g, int x, int y, int w, String title) {
		Gfx.textMid(g, Gfx.ellipsize(title, Gfx.S, 10, w - 60), Gfx.S, 10, x + 16, y + 18, Theme.TEXT);
		HubModal m = modal;
		String tip = L10n.t(m != null && m.back() != null ? "twinly.btn.back" : "twinly.btn.close");
		iconButton(g, x + w - 28, y + 9, 18, Icon.CLOSE, Theme.TEXT_DIM, Theme.TEXT, tip, this::closeModal);
	}

	@Override
	protected void draw(GuiGraphics g, float delta) {
		int pw = Math.min(640, uiW - 16);
		int ph = Math.min(400, uiH - 16);
		int px = (uiW - pw) / 2;
		int py = (uiH - ph) / 2;
		Gfx.shadow(g, px, py, pw, ph, 8, 14, 1f);
		Gfx.panel(g, px, py, pw, ph, 8, Theme.PANEL, Theme.PANEL_BORDER);

		boolean compact = pw < 480;
		int sb = compact ? 40 : 128;
		drawSidebar(g, px, py, sb, ph, compact);
		Gfx.rect(g, px + sb, py + 1, 1f / Gfx.scale(), ph - 2, LINE);

		int cx = px + sb + 14, cw = pw - sb - 28;
		int top = py + 12;
		iconButton(g, px + pw - 28, top, 18, Icon.CLOSE, Theme.TEXT_DIM, Theme.TEXT, L10n.t("twinly.tip.close_hub", hubKey()), this::onClose);
		String title = tab.label();
		Gfx.textMid(g, title, Gfx.S, 10, cx, top + 9, Theme.TEXT);
		headerLeft = cx + Math.round(Gfx.width(title, Gfx.S, 10)) + 12;
		int actionsRight = px + pw - 34;
		int cy = py + 42, ch = ph - 42 - 10;
		switch (tab) {
			case SESSIONS -> sessionsTab.draw(g, cx, cy, cw, ch, actionsRight, top);
			case ACCOUNTS -> accountsTab.draw(g, cx, cy, cw, ch, actionsRight, top);
			case SETTINGS -> settingsTab.draw(g, cx, cy, cw, ch);
		}

		HubModal m = modal;
		if (m != null) {
			HubModal under = m.isOverlay() ? m.back() : null;
			if (under != null) {
				suppressHover = true;
				drawModalLayer(g, under, "modal-bg", 0x99050508, () -> {});
				suppressHover = false;
				drawModalLayer(g, m, "modal", 0x77050508, this::closeModal);
			} else {
				drawModalLayer(g, m, "modal", 0x99050508, this::closeModal);
			}
		}
	}

	private void drawModalLayer(GuiGraphics g, HubModal m, String scrollKey, int scrim, Runnable onOutside) {
		Gfx.rect(g, 0, -10, uiW, uiH + 20, scrim);
		int mw = Math.min(m.width(), uiW - 16);
		int full = m.height();
		int mh = Math.min(full, uiH - 16);
		int mx = (uiW - mw) / 2;
		int my = (uiH - mh) / 2;
		block(mx, my, mw, mh, onOutside);
		Gfx.shadow(g, mx, my, mw, mh, 8, 12, 1f);
		Gfx.panel(g, mx, my, mw, mh, 8, Theme.PANEL, 0x24FFFFFF);
		if (full > mh) {
			float off = beginScroll(g, scrollKey, mx, my + 1, mw, mh - 2, full - 2);
			m.draw(g, mx, Math.round(my - off), mw, full);
			endScroll(g, scrollKey, mx, my + 1, mw, mh - 2, mx + mw - 5);
		} else {
			m.draw(g, mx, my, mw, mh);
		}
	}

	private void drawSidebar(GuiGraphics g, int px, int py, int sb, int ph, boolean compact) {
		if (!compact) {
			Gfx.textMid(g, "TWINLY", Gfx.S, 10, px + 14, py + 21, Theme.TEXT);
			Gfx.textMid(g, TwinlyClient.version(), Gfx.R, 7, px + 16 + Gfx.width("TWINLY", Gfx.S, 10), py + 21.5f, Theme.TEXT_MUTED);
		} else {
			Gfx.textCenter(g, "H", Gfx.S, 10, px + sb / 2f, py + 21, Theme.TEXT);
		}
		int live = SessionManager.liveCount();
		int saved = AccountStore.all().size();
		int y = py + 42;
		for (Tab t : Tab.values()) {
			boolean sel = t == tab;
			int ix = px + 6, iw = sb - 12, ih = 22;
			boolean hov = modal == null && hovered(ix, y, iw, ih);
			float a = anim.to("nav:" + t, sel ? 1f : hov ? 0.5f : 0f, 18f);
			if (a > 0.01f) Gfx.round(g, ix, y, iw, ih, 5, ARGB.multiplyAlpha(sel ? 0x16FFFFFF : 0x0CFFFFFF, Math.max(a, sel ? 1 : 0)));
			if (sel) Gfx.round(g, ix, y + 6, 2, ih - 12, 1, Theme.ACCENT_HI);
			int color = sel ? Theme.TEXT : ARGB.srgbLerp(a, Theme.TEXT_DIM, Theme.TEXT);
			String label = t.label();
			if (compact) {
				Gfx.icon(g, t.icon, 10, ix + iw / 2f, y + ih / 2f, color);
				if (hov) tooltip(label);
			} else {
				Gfx.icon(g, t.icon, 8, ix + 12, y + ih / 2f, sel ? Theme.ACCENT_HI : color);
				Gfx.textMid(g, label, Gfx.S, 8, ix + 22, y + ih / 2f, color);
				int count = t == Tab.SESSIONS ? live : t == Tab.ACCOUNTS ? saved : 0;
				if (count > 0) Gfx.textRight(g, String.valueOf(count), Gfx.S, 7, ix + iw - 7, y + ih / 2f, Theme.TEXT_MUTED);
			}
			if (!sel) hit(ix, y, iw, ih, () -> setTab(t));
			y += ih + 2;
		}

		if (compact) return;
		int online = 0, joining = 0;
		for (Session s : SessionManager.sessions()) {
			if (s.closed) continue;
			if (s.isPlayable() || s.isActive()) online++;
			else joining++;
		}
		float by = py + ph - 16;
		Gfx.circle(g, px + 17, by, 2.5f, online > 0 ? Theme.OK : Theme.TEXT_MUTED);
		String status = online > 0 ? L10n.t("twinly.sidebar.online", online) : L10n.t("twinly.sidebar.nobody");
		Gfx.textMid(g, status, Gfx.R, 7, px + 24, by, online > 0 ? Theme.TEXT_DIM : Theme.TEXT_MUTED);
		if (joining > 0) {
			Gfx.textMid(g, L10n.t("twinly.sidebar.joining", joining), Gfx.R, 7, px + 28 + Gfx.width(status, Gfx.R, 7), by, Theme.WARN);
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (focused == null && modal != null && key == GLFW.GLFW_KEY_ESCAPE) {
			closeModal();
			return true;
		}
		if (focused == null && modal == null && tab == Tab.SESSIONS && !event.hasControlDown() && !event.hasShiftDown() && !event.hasAltDown()) {
			int slot = key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_9 ? key - GLFW.GLFW_KEY_1
				: key >= GLFW.GLFW_KEY_KP_1 && key <= GLFW.GLFW_KEY_KP_9 ? key - GLFW.GLFW_KEY_KP_1 : -1;
			if (slot >= 0) {
				if (SessionManager.switchToSlot(slot)) this.minecraft.setScreen(null);
				return true;
			}
		}
		if (focused == null && modal == null && TwinlyClient.hubKey().matches(event)) {
			this.onClose();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void removed() {
		if (modal != null) modal.closed();
		super.removed();
	}
}
