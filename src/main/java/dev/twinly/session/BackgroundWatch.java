package dev.twinly.session;

import dev.twinly.TwinlyConfig;
import dev.twinly.ui.SessionAlerts;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import net.minecraft.util.Util;

final class BackgroundWatch {
	private static final long PING_INTERVAL_MS = 2000;
	private static final long RESPAWN_DELAY_MS = 1000;
	private static final long RESPAWN_RETRY_MS = 3000;

	private BackgroundWatch() {}

	static void tickPings() {
		long now = Util.getMillis();
		for (Session s : SessionManager.sessions()) {
			if (s.closed || now - s.lastPingSent < PING_INTERVAL_MS) continue;
			Connection c = s.connection;
			if (c == null || !c.isConnected() || !(c.getPacketListener() instanceof ClientPacketListener)) continue;
			s.lastPingSent = now;
			c.send(new ServerboundPingRequestPacket(now));
		}
	}

	static void watchDeath(Session s, LocalPlayer player) {
		boolean dead = player.isDeadOrDying();
		long now = Util.getMillis();
		if (dead && !s.wasDead) {
			s.diedAt = now;
			s.respawnAskedAt = 0;
			SessionAutomation.onDeath(s);
			SessionAlerts.died(s);
		}
		s.wasDead = dead;
		if (dead && TwinlyConfig.get().autoRespawn
				&& now - s.diedAt >= RESPAWN_DELAY_MS && now - s.respawnAskedAt >= RESPAWN_RETRY_MS) {
			s.respawnAskedAt = now;
			// Not LocalPlayer.respawn(): it resets global toggle keys (sprint/sneak) for the foreground player.
			player.connection.send(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
		}
	}

	static void onDeathScreen(Session s) {
		if (!s.wasDead) {
			s.wasDead = true;
			s.diedAt = Util.getMillis();
			s.respawnAskedAt = 0;
			SessionAutomation.onDeath(s);
			SessionAlerts.died(s);
		}
	}
}
