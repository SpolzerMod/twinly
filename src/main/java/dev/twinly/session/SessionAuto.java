package dev.twinly.session;

import dev.twinly.TwinlyConfig;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Automation of one session: anti-AFK, clicker, auto-eat, commands. Plain fields so Gson can
 * keep it in {@link LaunchProfiles}.
 */
public final class SessionAuto {
	public enum ClickMode {
		OFF,
		LMB,
		RMB
	}

	public enum Trigger {
		ON_JOIN,
		ON_DEATH,
		TIMER
	}

	public static final class CommandRule {
		public Trigger trigger = Trigger.ON_JOIN;
		public String command = "";
		/** Seconds between runs for TIMER, 5..3600. */
		public int intervalSec = 60;

		public CommandRule() {}

		public CommandRule(Trigger trigger, String command, int intervalSec) {
			this.trigger = trigger;
			this.command = command;
			this.intervalSec = intervalSec;
			clamp();
		}

		public CommandRule copy() {
			return new CommandRule(trigger, command, intervalSec);
		}

		public void clamp() {
			if (trigger == null) trigger = Trigger.ON_JOIN;
			command = command != null ? command.strip() : "";
			intervalSec = Math.max(5, Math.min(intervalSec, 3600));
		}
	}

	// on top of the global TwinlyConfig.antiAfk
	public boolean antiAfk = false;
	public int antiAfkIntervalSec = 45;

	public ClickMode clickMode = ClickMode.OFF;
	/** ms, 50..60000 */
	public int clickIntervalMs = 600;

	public boolean autoEat = false;
	/** Eats at this food level or lower, 1..19. */
	public int eatThreshold = 14;

	public List<CommandRule> commands = new ArrayList<>();

	// old profiles.json format, moved into commands by clamp()
	private @Nullable String onJoinCmd;
	private @Nullable String onDeathCmd;
	private @Nullable String periodicCmd;
	private @Nullable Integer periodicIntervalSec;

	public SessionAuto copy() {
		SessionAuto c = new SessionAuto();
		c.copyFrom(this);
		return c;
	}

	public void copyFrom(SessionAuto src) {
		src.clamp();
		this.antiAfk = src.antiAfk;
		this.antiAfkIntervalSec = src.antiAfkIntervalSec;
		this.clickMode = src.clickMode != null ? src.clickMode : ClickMode.OFF;
		this.clickIntervalMs = src.clickIntervalMs;
		this.autoEat = src.autoEat;
		this.eatThreshold = src.eatThreshold;
		this.commands = new ArrayList<>();
		for (CommandRule r : src.commands) {
			if (r != null && !r.command.isBlank()) this.commands.add(r.copy());
		}
		this.onJoinCmd = null;
		this.onDeathCmd = null;
		this.periodicCmd = null;
		this.periodicIntervalSec = null;
		clamp();
	}

	public void clamp() {
		if (clickMode == null) clickMode = ClickMode.OFF;
		antiAfkIntervalSec = Math.max(5, Math.min(antiAfkIntervalSec, 600));
		clickIntervalMs = Math.max(50, Math.min(clickIntervalMs, 60_000));
		eatThreshold = Math.max(1, Math.min(eatThreshold, 19));
		if (commands == null) commands = new ArrayList<>();
		migrateLegacy();
		commands.removeIf(r -> {
			if (r == null) return true;
			r.clamp();
			return r.command.isEmpty();
		});
	}

	private void migrateLegacy() {
		if (onJoinCmd != null && !onJoinCmd.isBlank()) {
			for (String part : onJoinCmd.split(";")) {
				String s = part.strip();
				if (!s.isEmpty()) commands.add(new CommandRule(Trigger.ON_JOIN, s, 60));
			}
		}
		if (onDeathCmd != null && !onDeathCmd.isBlank()) {
			for (String part : onDeathCmd.split(";")) {
				String s = part.strip();
				if (!s.isEmpty()) commands.add(new CommandRule(Trigger.ON_DEATH, s, 60));
			}
		}
		if (periodicCmd != null && !periodicCmd.isBlank()) {
			int period = periodicIntervalSec != null ? periodicIntervalSec : 60;
			for (String part : periodicCmd.split(";")) {
				String s = part.strip();
				if (!s.isEmpty()) commands.add(new CommandRule(Trigger.TIMER, s, period));
			}
		}
		onJoinCmd = null;
		onDeathCmd = null;
		periodicCmd = null;
		periodicIntervalSec = null;
	}

	/** Anything set up for this session (the global anti-AFK doesn't count). */
	public boolean hasAny() {
		return antiAfk
			|| (clickMode != null && clickMode != ClickMode.OFF)
			|| autoEat
			|| (commands != null && !commands.isEmpty());
	}

	public boolean effectiveAntiAfk() {
		return antiAfk || TwinlyConfig.get().antiAfk;
	}

	public int effectiveAntiAfkIntervalSec() {
		return antiAfk ? antiAfkIntervalSec : TwinlyConfig.get().antiAfkIntervalSec;
	}

	public static @Nullable SessionAuto copyOrNull(@Nullable SessionAuto a) {
		return a != null && a.hasAny() ? a.copy() : null;
	}
}
