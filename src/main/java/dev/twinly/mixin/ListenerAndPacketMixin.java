package dev.twinly.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.twinly.session.Session;
import dev.twinly.session.SessionManager;
import net.fabricmc.fabric.impl.networking.NetworkHandlerExtensions;
import net.fabricmc.fabric.impl.networking.client.ClientConfigurationNetworkAddon;
import net.fabricmc.fabric.impl.networking.client.ClientNetworkingImpl;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.network.PacketListener;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Runs each packet in its session context and isolates background throwables. */
@Mixin(targets = "net.minecraft.network.PacketProcessor$ListenerAndPacket")
public abstract class ListenerAndPacketMixin {
	@Shadow @Final private PacketListener listener;

	@WrapMethod(method = "handle")
	private void twinly$handleInSession(Operation<Void> original) {
		Session session = SessionManager.byListener(this.listener);
		ClientConfigurationNetworkAddon own = null;
		ClientConfigurationNetworkAddon prev = null;
		if (this.listener instanceof ClientConfigurationPacketListenerImpl && this.listener instanceof NetworkHandlerExtensions ext
				&& ext.getAddon() instanceof ClientConfigurationNetworkAddon addon) {
			own = addon;
			prev = ClientNetworkingImpl.getClientConfigurationAddon();
			ClientNetworkingImpl.setClientConfigurationAddon(own);
		}
		try {
			if (SessionManager.isBackground(session)) {
				long start = System.nanoTime();
				try {
					SessionManager.runIn(session, () -> original.call());
				} catch (Throwable t) {
					SessionManager.crashed(session, t);
				}
				SessionManager.addBackgroundNanos(System.nanoTime() - start);
			} else {
				original.call();
			}
			SessionManager.onPacketHandled(session);
		} finally {
			// Give the field back to whoever had it; if it was this connection, keep what the packet left
			// (null after configuration finished or the connection dropped).
			if (own != null && prev != own) ClientNetworkingImpl.setClientConfigurationAddon(prev);
		}
	}
}
