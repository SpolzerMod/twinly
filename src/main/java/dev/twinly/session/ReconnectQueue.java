package dev.twinly.session;

import dev.twinly.TwinlyConfig;
import dev.twinly.L10n;
import dev.twinly.ui.Notifications;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Util;

final class ReconnectQueue {
	private static final int MAX_ATTEMPTS = 5;

	private record Entry(Session old, long at) {}

	private static final List<Entry> QUEUE = new ArrayList<>();

	private ReconnectQueue() {}

	static void schedule(Session s) {
		TwinlyConfig c = TwinlyConfig.get();
		if (!c.autoReconnect || !s.managed || s.serverData == null) return;
		int attempt = s.reconnectAttempt + 1;
		if (attempt > MAX_ATTEMPTS) {
			Notifications.event(Notifications.Event.RECONNECT,
				L10n.t("twinly.notify.reconnect_stopped", s.name()),
				L10n.t("twinly.notify.reconnect_stopped_sub", MAX_ATTEMPTS), null);
			return;
		}
		QUEUE.add(new Entry(s, Util.getMillis() + c.reconnectDelaySec * 1000L));
		Notifications.event(Notifications.Event.RECONNECT,
			L10n.t("twinly.notify.reconnect_in", s.name(), c.reconnectDelaySec),
			L10n.t("twinly.notify.reconnect_attempt", attempt, MAX_ATTEMPTS), null);
	}

	static int secondsUntil(Session s) {
		for (Entry e : QUEUE) {
			if (e.old == s) return (int) Math.max(0, (e.at - Util.getMillis() + 999) / 1000);
		}
		return -1;
	}

	static void cancel(Session s) {
		QUEUE.removeIf(e -> e.old == s);
	}

	static void tick() {
		if (QUEUE.isEmpty()) return;
		long now = Util.getMillis();
		for (Entry e : List.copyOf(QUEUE)) {
			if (e.at > now) continue;
			QUEUE.remove(e);
			Session old = e.old;
			if (!SessionManager.sessions().contains(old) || SessionManager.sessionOf(old.account) != null || old.serverData == null) {
				continue;
			}
			SessionManager.drop(old);
			String err = SessionConnector.connect(old.account, old.serverData, old.auto);
			Session fresh = SessionManager.sessionOf(old.account);
			if (fresh != null) fresh.reconnectAttempt = old.reconnectAttempt + 1;
			if (err != null) {
				Notifications.push(Notifications.Kind.DANGER, L10n.t("twinly.notify.reconnect_failed", old.name()), err);
			}
		}
	}
}
