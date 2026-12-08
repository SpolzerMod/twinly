package dev.twinly.mixin;

import dev.twinly.net.Proxies;
import dev.twinly.session.SessionManager;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelPipeline;
import java.net.InetSocketAddress;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.network.EventLoopGroupHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Proxies: {@code connect} dials the account's proxy instead of the server, and the pipeline
 * gets a handler that opens the tunnel before the first packet.
 * <p>
 * A background session asks the server for the smallest view distance from its very first
 * settings packet, so the server sends it a handful of chunks instead of a whole world.
 * Server-side simulation (farms, mobs) does not depend on this setting.
 */
@Mixin(Connection.class)
public abstract class ConnectionMixin {
	@ModifyVariable(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("HEAD"), argsOnly = true)
	private Packet<?> twinly$backgroundViewDistance(Packet<?> packet) {
		if (packet instanceof ServerboundClientInformationPacket(ClientInformation info)
			&& info.viewDistance() > SessionManager.BACKGROUND_VIEW_DISTANCE
			&& SessionManager.isBackground(SessionManager.byConnection((Connection) (Object) this))) {
			return new ServerboundClientInformationPacket(SessionManager.backgroundInfo(info));
		}
		return packet;
	}

	@Inject(method = "connect(Ljava/net/InetSocketAddress;Lnet/minecraft/server/network/EventLoopGroupHolder;Lnet/minecraft/network/Connection;)Lio/netty/channel/ChannelFuture;", at = @At("HEAD"), cancellable = true)
	private static void twinly$proxy(InetSocketAddress target, EventLoopGroupHolder group, Connection connection, CallbackInfoReturnable<ChannelFuture> cir) {
		InetSocketAddress via = Proxies.route(connection, target);
		if (via == null) return;
		Proxies.enter();
		try {
			cir.setReturnValue(Connection.connect(via, group, connection));
		} finally {
			Proxies.exit();
		}
	}

	@Inject(method = "configurePacketHandler", at = @At("HEAD"))
	private void twinly$proxyHandler(ChannelPipeline pipeline, CallbackInfo ci) {
		Proxies.install((Connection) (Object) this, pipeline);
	}
}
