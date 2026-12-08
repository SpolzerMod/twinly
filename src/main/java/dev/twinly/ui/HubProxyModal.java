package dev.twinly.ui;

import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import dev.twinly.account.Account;
import dev.twinly.account.AccountStore;
import dev.twinly.net.ProxySpec;
import net.minecraft.client.gui.GuiGraphics;
import org.jspecify.annotations.Nullable;

/** Proxy for one account, or the global one when {@code account} is null. */
final class HubProxyModal implements HubModal {
	private static final Account.ProxyMode[] MODES = Account.ProxyMode.values();

	private final HubScreen hub;
	private final @Nullable Account account;
	private final TwinlyScreen.TextField field = new TwinlyScreen.TextField(300, cp -> cp > ' ' && cp < 0x7F);
	private Account.ProxyMode mode;

	HubProxyModal(HubScreen hub, @Nullable Account account) {
		this.hub = hub;
		this.account = account;
		String current = account != null ? account.proxy : TwinlyConfig.get().proxy;
		field.value = current.equals("?") ? "" : current;
		mode = account != null ? account.proxyMode : Account.ProxyMode.CUSTOM;
		field.onEnter = this::save;
	}

	@Override
	public void opened() {
		if (mode == Account.ProxyMode.CUSTOM) hub.focused = field;
	}

	@Override
	public int width() {
		return 320;
	}

	@Override
	public int height() {
		return account != null ? 176 : 146;
	}

	private boolean valid() {
		if (mode != Account.ProxyMode.CUSTOM) return true;
		if (account != null && field.value.isBlank()) return false;
		return ProxySpec.valid(field.value);
	}

	private void save() {
		if (!valid()) return;
		String value = field.value.strip();
		if (account != null) {
			account.proxyMode = mode;
			account.proxy = mode == Account.ProxyMode.CUSTOM ? value : "";
			AccountStore.save();
		} else {
			TwinlyConfig.get().proxy = value;
			TwinlyConfig.save();
		}
		hub.openModal(null);
	}

	static String describe(@Nullable String proxy) {
		try {
			ProxySpec p = ProxySpec.parse(proxy);
			return p != null ? p.label() : L10n.t("twinly.proxy.off");
		} catch (IllegalArgumentException e) {
			return L10n.t("twinly.proxy.invalid");
		}
	}

	@Override
	public void draw(GuiGraphics g, int x, int y, int w, int h) {
		String title = account != null ? L10n.t("twinly.proxy.title_account", account.name) : L10n.t("twinly.proxy.title");
		hub.modalHeader(g, x, y, w, title);
		int ix = x + 16, iw = w - 32;
		int sy = y + 40;

		if (account != null) {
			String[] labels = {L10n.t("twinly.proxy.mode.global"), L10n.t("twinly.proxy.mode.none"), L10n.t("twinly.proxy.mode.custom")};
			hub.segmented(g, ix, sy - 8, 18, labels, mode.ordinal(), i -> {
				mode = MODES[i];
				if (mode == Account.ProxyMode.CUSTOM) hub.focused = field;
			});
			sy += 20;
		}

		if (mode == Account.ProxyMode.CUSTOM) {
			Gfx.textMid(g, L10n.t("twinly.proxy.hint"), Gfx.R, 7, ix, sy, Theme.TEXT_DIM);
			hub.field(g, field, ix, sy + 8, iw, 20, "socks5://user:pass@host:1080");
			if (!field.value.isBlank() && !ProxySpec.valid(field.value)) {
				Gfx.textMid(g, L10n.t("twinly.proxy.invalid"), Gfx.R, 7, ix, sy + 38, Theme.DANGER);
			} else if (account == null && field.value.isBlank()) {
				Gfx.textMid(g, L10n.t("twinly.proxy.empty_global"), Gfx.R, 7, ix, sy + 38, Theme.TEXT_MUTED);
			}
		} else {
			String line = mode == Account.ProxyMode.NONE
				? L10n.t("twinly.proxy.direct")
				: L10n.t("twinly.proxy.uses_global", describe(TwinlyConfig.get().proxy));
			Gfx.textMid(g, Gfx.ellipsize(line, Gfx.R, 7, iw), Gfx.R, 7, ix, sy + 4, Theme.TEXT_DIM);
		}

		int by = y + h - 32;
		String cancel = L10n.t("twinly.btn.cancel");
		hub.button(g, ix, by, hub.buttonWidth(cancel), 20, cancel, TwinlyScreen.Style.GHOST, () -> hub.openModal(null));
		String save = L10n.t("twinly.btn.save");
		hub.button(g, ix + iw - hub.buttonWidth(save), by, hub.buttonWidth(save), 20, save, 0, TwinlyScreen.Style.PRIMARY, valid(), this::save);
	}
}
