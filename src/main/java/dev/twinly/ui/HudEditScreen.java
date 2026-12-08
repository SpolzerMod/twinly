package dev.twinly.ui;

import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Drag the accounts widget where it should be. Esc or Done saves. */
public final class HudEditScreen extends TwinlyScreen {
	private boolean dragging;
	private float grabX, grabY;

	public HudEditScreen(@Nullable Screen parent) {
		super(L10n.c("twinly.hud_edit.title"), parent);
	}

	@Override
	protected int unitScale() {
		return Gfx.hudScale();
	}

	@Override
	public void renderBackground(GuiGraphics g, int mx, int my, float delta) {
		if (this.minecraft.level == null) this.renderPanorama(g, delta);
		g.fill(0, 0, this.width, this.height, 0x66000000);
	}

	@Override
	protected void draw(GuiGraphics g, float delta) {
		if (dragging) Hud.place(uiW, uiH, mouseX - grabX, mouseY - grabY, true);
		int[] b = Hud.bounds(uiW, uiH, true);
		boolean hover = dragging || hovered(b[0], b[1], b[2], b[3]);
		float t = anim.to("hud", hover);
		Gfx.round(g, b[0] - 3, b[1] - 3, b[2] + 6, b[3] + 6, 7, frame(t));
		Hud.renderWidget(g, b[0], b[1], true);

		float cy = uiH / 2f;
		Gfx.textCenter(g, L10n.t("twinly.hud_edit.drag"), Gfx.S, 8, uiW / 2f, cy - 22, Theme.TEXT);
		Gfx.textCenter(g, L10n.t("twinly.hud_edit.hint"), Gfx.R, 7, uiW / 2f, cy - 10, Theme.TEXT_DIM);
		int bw = 70, gap = 6;
		int bx = Math.round(uiW / 2f - bw - gap / 2f), by = Math.round(cy);
		button(g, bx, by, bw, 18, L10n.t("twinly.btn.reset"), Style.SECONDARY, () -> {
			TwinlyConfig.get().hudX = 0;
			TwinlyConfig.get().hudY = 0;
		});
		button(g, bx + bw + gap, by, bw, 18, L10n.t("twinly.btn.done"), 0, Style.PRIMARY, true, this::onClose);
		if (!dragging) hit(b[0], b[1], b[2], b[3], () -> {});
	}

	private static int frame(float t) {
		return net.minecraft.util.ARGB.multiplyAlpha(Theme.ACCENT_SOFT, 0.5f + t * 0.8f);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == 0) {
			updateUnits();
			double mx = Gfx.mouseX(ui), my = Gfx.mouseY(ui);
			int[] b = Hud.bounds(uiW, uiH, true);
			if (mx >= b[0] && my >= b[1] && mx < b[0] + b[2] && my < b[1] + b[3]) {
				dragging = true;
				grabX = (float) mx - b[0];
				grabY = (float) my - b[1];
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (dragging && event.button() == 0) {
			dragging = false;
			TwinlyConfig.save();
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public void onClose() {
		TwinlyConfig.save();
		super.onClose();
	}
}
