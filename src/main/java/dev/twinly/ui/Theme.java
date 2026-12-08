package dev.twinly.ui;

/** Twinly palette: near-black panels, one violet accent, quiet text. All colors are ARGB. */
public final class Theme {
	private Theme() {}

	public static final int SCRIM = 0x8C040407;
	public static final int PANEL = 0xF50D0D13;
	public static final int PANEL_BORDER = 0x16FFFFFF;
	public static final int ROW = 0xFF15151D;
	public static final int ROW_HOVER = 0xFF1B1B25;
	public static final int ROW_BORDER = 0x0DFFFFFF;
	public static final int FIELD = 0xFF0A0A0F;
	public static final int CONTROL = 0xFF20202B;
	public static final int CONTROL_HOVER = 0xFF282835;

	public static final int ACCENT = 0xFF5E52F2;
	public static final int ACCENT_HI = 0xFF7468FF;
	public static final int ACCENT_SOFT = 0x2E5E52F2;

	public static final int TEXT = 0xFFF0F0F5;
	public static final int TEXT_DIM = 0xFF9595A6;
	public static final int TEXT_MUTED = 0xFF5B5B6B;

	public static final int OK = 0xFF34D399;
	public static final int WARN = 0xFFF5B942;
	public static final int DANGER = 0xFFF2546B;
	public static final int INFO = 0xFF5AA9FF;
	public static final int TRACK = 0xFF2A2A36;

	public static int ping(int ms) {
		if (ms < 0) return TEXT_MUTED;
		if (ms <= 130) return OK;
		if (ms <= 260) return WARN;
		return DANGER;
	}
}
