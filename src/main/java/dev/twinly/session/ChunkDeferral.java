package dev.twinly.session;

import dev.twinly.TwinlyClient;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.world.level.ChunkPos;
import org.jspecify.annotations.Nullable;

/**
 * "Network only" mode for background sessions: chunk data is not parsed, lit or stored in
 * the background world. The packets are kept per chunk (a newer full chunk replaces
 * everything before it) and replayed in order when the player switches to the session.
 */
public final class ChunkDeferral {
	/** More updates than this for one chunk: apply them right away instead of keeping them. */
	private static final int MAX_PER_CHUNK = 1024;

	/** Kept packets are being applied: let them through to vanilla. */
	private static boolean applying;

	private final Long2ObjectLinkedOpenHashMap<List<Packet<ClientGamePacketListener>>> chunks = new Long2ObjectLinkedOpenHashMap<>();

	public int size() {
		return chunks.size();
	}

	void clear() {
		chunks.clear();
	}

	/** Applies everything kept for this session. Must run with the session in the foreground. */
	void replay(ClientPacketListener listener) {
		if (chunks.isEmpty()) return;
		List<List<Packet<ClientGamePacketListener>>> all = new ArrayList<>(chunks.values());
		chunks.clear();
		for (List<Packet<ClientGamePacketListener>> list : all) apply(list, listener);
	}

	private static void apply(List<? extends Packet<ClientGamePacketListener>> list, ClientPacketListener listener) {
		boolean was = applying;
		applying = true;
		try {
			for (Packet<ClientGamePacketListener> p : list) {
				try {
					p.handle(listener);
				} catch (Throwable t) {
					TwinlyClient.LOGGER.warn("Failed to replay deferred {}", p.type(), t);
				}
			}
		} finally {
			applying = was;
		}
	}

	/** The background session whose packet is being handled on the client thread, or null. */
	private static @Nullable Session target() {
		if (applying) return null;
		Minecraft mc = Minecraft.getInstance();
		if (!mc.isSameThread()) return null;
		return SessionManager.current();
	}

	private static boolean loaded(int x, int z) {
		ClientLevel level = Minecraft.getInstance().level;
		return level != null && level.getChunkSource().hasChunk(x, z);
	}

	// called from ClientPacketListenerMixin

	public static boolean onChunk(ClientboundLevelChunkWithLightPacket p) {
		Session s = target();
		if (s == null) return false;
		List<Packet<ClientGamePacketListener>> list = new ArrayList<>(2);
		list.add(p);
		s.deferred.chunks.putAndMoveToLast(ChunkPos.asLong(p.getX(), p.getZ()), list);
		return true;
	}

	public static boolean onForget(ClientboundForgetLevelChunkPacket p) {
		Session s = target();
		if (s == null) return false;
		ChunkPos pos = p.pos();
		if (loaded(pos.x, pos.z)) {
			// The world still holds an old copy of this chunk: unload it when replaying.
			List<Packet<ClientGamePacketListener>> list = new ArrayList<>(1);
			list.add(p);
			s.deferred.chunks.putAndMoveToLast(pos.toLong(), list);
		} else {
			s.deferred.chunks.remove(pos.toLong());
		}
		return true;
	}

	/** Block, block entity and light updates. */
	public static boolean onUpdate(Packet<ClientGamePacketListener> p, int chunkX, int chunkZ) {
		Session s = target();
		if (s == null) return false;
		long key = ChunkPos.asLong(chunkX, chunkZ);
		List<Packet<ClientGamePacketListener>> list = s.deferred.chunks.get(key);
		if (list == null) {
			if (!loaded(chunkX, chunkZ)) return true; // no such chunk on our side: nothing to update
			list = new ArrayList<>();
			s.deferred.chunks.put(key, list);
		}
		if (list.size() >= MAX_PER_CHUNK) {
			ClientPacketListener listener = Minecraft.getInstance().getConnection();
			s.deferred.chunks.remove(key);
			if (listener != null) apply(list, listener);
			return false;
		}
		list.add(p);
		return true;
	}

	public static boolean onBiomes(ClientboundChunksBiomesPacket p) {
		Session s = target();
		if (s == null) return false;
		ClientPacketListener listener = Minecraft.getInstance().getConnection();
		for (ClientboundChunksBiomesPacket.ChunkBiomeData data : p.chunkBiomeData()) {
			ClientboundChunksBiomesPacket one = new ClientboundChunksBiomesPacket(List.of(data));
			if (!onUpdate(one, data.pos().x, data.pos().z) && listener != null) apply(List.of(one), listener);
		}
		return true;
	}

	/** New world (login, respawn, reconfiguration): what was kept belongs to the old one. */
	public static void onNewWorld() {
		Session s = target();
		if (s != null) s.deferred.clear();
	}
}
