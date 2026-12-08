package dev.twinly.net;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.netty.util.ReferenceCountUtil;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Base64;

/**
 * Sits first in the pipeline and talks to the proxy before Minecraft does. Everything the game
 * writes meanwhile waits here, so the handshake packet goes out only once the tunnel is up.
 */
final class ProxyHandler extends ChannelDuplexHandler {
	private record Pending(Object msg, ChannelPromise promise) {}

	private final ProxySpec proxy;
	private final InetSocketAddress target;
	private final ArrayDeque<Pending> pending = new ArrayDeque<>();
	private ByteBuf in = Unpooled.EMPTY_BUFFER;
	private boolean flushLater;
	private boolean done;
	private boolean failed;
	private int stage;

	ProxyHandler(ProxySpec proxy, InetSocketAddress target) {
		this.proxy = proxy;
		this.target = target;
	}

	@Override
	public void channelActive(ChannelHandlerContext ctx) throws Exception {
		super.channelActive(ctx);
		switch (proxy.type()) {
			case SOCKS5 -> {
				boolean auth = proxy.user() != null;
				send(ctx, auth ? new byte[] {5, 2, 0, 2} : new byte[] {5, 1, 0});
			}
			case SOCKS4 -> socks4Connect(ctx);
			case HTTP, HTTPS -> httpConnect(ctx);
		}
	}

	@Override
	public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
		if (done) {
			ctx.fireChannelRead(msg);
			return;
		}
		if (!(msg instanceof ByteBuf buf)) {
			ReferenceCountUtil.release(msg);
			return;
		}
		ByteBuf joined = Unpooled.buffer(in.readableBytes() + buf.readableBytes());
		joined.writeBytes(in).writeBytes(buf);
		in.release();
		buf.release();
		in = joined;
		try {
			parseReply(ctx);
		} catch (IOException e) {
			fail(ctx, e);
		}
	}

	@Override
	public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
		if (done) ctx.write(msg, promise);
		else pending.add(new Pending(msg, promise));
	}

	@Override
	public void flush(ChannelHandlerContext ctx) {
		if (done) ctx.flush();
		else flushLater = true;
	}

	@Override
	public void handlerRemoved(ChannelHandlerContext ctx) {
		if (!done) {
			IOException closed = new IOException("Proxy connection closed");
			for (Pending p : pending) {
				ReferenceCountUtil.release(p.msg);
				p.promise.tryFailure(closed);
			}
			pending.clear();
		}
		in.release();
		in = Unpooled.EMPTY_BUFFER;
	}

	@Override
	public void channelInactive(ChannelHandlerContext ctx) throws Exception {
		if (!done && !failed) ctx.fireExceptionCaught(new IOException("Proxy closed the connection"));
		super.channelInactive(ctx);
	}

	private void parseReply(ChannelHandlerContext ctx) throws IOException {
		switch (proxy.type()) {
			case SOCKS5 -> readSocks5(ctx);
			case SOCKS4 -> {
				if (in.readableBytes() < 8) return;
				int status = in.getUnsignedByte(1);
				if (status != 0x5A) throw new IOException("SOCKS4 proxy refused (" + status + ")");
				in.skipBytes(8);
				finish(ctx);
			}
			case HTTP, HTTPS -> readHttp(ctx);
		}
	}

	private void readSocks5(ChannelHandlerContext ctx) throws IOException {
		if (stage == 0) {
			if (in.readableBytes() < 2) return;
			int method = in.getUnsignedByte(1);
			in.skipBytes(2);
			if (method == 0) {
				socks5Connect(ctx);
			} else if (method == 2 && proxy.user() != null) {
				byte[] u = proxy.user().getBytes(StandardCharsets.UTF_8);
				byte[] p = proxy.pass().getBytes(StandardCharsets.UTF_8);
				ByteBuf b = Unpooled.buffer(3 + u.length + p.length);
				b.writeByte(1).writeByte(u.length).writeBytes(u).writeByte(p.length).writeBytes(p);
				ctx.writeAndFlush(b);
				stage = 1;
			} else {
				throw new IOException("SOCKS5 proxy wants a login it wasn't given");
			}
		}
		if (stage == 1) {
			if (in.readableBytes() < 2) return;
			int status = in.getUnsignedByte(1);
			in.skipBytes(2);
			if (status != 0) throw new IOException("SOCKS5 login rejected");
			socks5Connect(ctx);
		}
		if (stage == 2) {
			if (in.readableBytes() < 5) return;
			int rep = in.getUnsignedByte(1);
			if (rep != 0) throw new IOException("SOCKS5 proxy refused: " + socks5Error(rep));
			int len = switch (in.getUnsignedByte(3)) {
				case 1 -> 4;
				case 4 -> 16;
				case 3 -> 1 + in.getUnsignedByte(4);
				default -> throw new IOException("SOCKS5 proxy sent a bad reply");
			};
			if (in.readableBytes() < 4 + len + 2) return;
			in.skipBytes(4 + len + 2);
			finish(ctx);
		}
	}

	private void readHttp(ChannelHandlerContext ctx) throws IOException {
		int end = -1;
		for (int i = in.readerIndex(); i + 3 < in.writerIndex(); i++) {
			if (in.getByte(i) == '\r' && in.getByte(i + 1) == '\n' && in.getByte(i + 2) == '\r' && in.getByte(i + 3) == '\n') {
				end = i + 4;
				break;
			}
		}
		if (end < 0) {
			if (in.readableBytes() > 16384) throw new IOException("HTTP proxy sent a bad reply");
			return;
		}
		String head = in.toString(in.readerIndex(), end - in.readerIndex(), StandardCharsets.ISO_8859_1);
		in.readerIndex(end);
		String status = head.substring(0, head.indexOf('\r'));
		String[] parts = status.split(" ", 3);
		if (parts.length < 2 || !parts[1].equals("200")) throw new IOException("HTTP proxy: " + status);
		finish(ctx);
	}

	private void socks5Connect(ChannelHandlerContext ctx) {
		InetAddress addr = target.getAddress();
		ByteBuf b = Unpooled.buffer();
		b.writeByte(5).writeByte(1).writeByte(0);
		if (addr != null) {
			b.writeByte(addr instanceof Inet4Address ? 1 : 4).writeBytes(addr.getAddress());
		} else {
			byte[] host = target.getHostString().getBytes(StandardCharsets.US_ASCII);
			b.writeByte(3).writeByte(host.length).writeBytes(host);
		}
		b.writeShort(target.getPort());
		ctx.writeAndFlush(b);
		stage = 2;
	}

	private void socks4Connect(ChannelHandlerContext ctx) {
		InetAddress addr = target.getAddress();
		ByteBuf b = Unpooled.buffer();
		b.writeByte(4).writeByte(1).writeShort(target.getPort());
		boolean v4 = addr instanceof Inet4Address;
		b.writeBytes(v4 ? addr.getAddress() : new byte[] {0, 0, 0, 1});
		if (proxy.user() != null) b.writeBytes(proxy.user().getBytes(StandardCharsets.UTF_8));
		b.writeByte(0);
		if (!v4) b.writeBytes(target.getHostString().getBytes(StandardCharsets.US_ASCII)).writeByte(0);
		ctx.writeAndFlush(b);
	}

	private void httpConnect(ChannelHandlerContext ctx) {
		InetAddress addr = target.getAddress();
		String host = addr != null ? addr.getHostAddress() : target.getHostString();
		if (host.indexOf(':') >= 0) host = "[" + host + "]";
		String hp = host + ":" + target.getPort();
		StringBuilder req = new StringBuilder("CONNECT ").append(hp).append(" HTTP/1.1\r\nHost: ").append(hp).append("\r\n");
		if (proxy.user() != null) {
			String token = Base64.getEncoder().encodeToString((proxy.user() + ":" + proxy.pass()).getBytes(StandardCharsets.UTF_8));
			req.append("Proxy-Authorization: Basic ").append(token).append("\r\n");
		}
		req.append("\r\n");
		send(ctx, req.toString().getBytes(StandardCharsets.ISO_8859_1));
	}

	private static void send(ChannelHandlerContext ctx, byte[] bytes) {
		ctx.writeAndFlush(Unpooled.wrappedBuffer(bytes));
	}

	private void finish(ChannelHandlerContext ctx) {
		done = true;
		while (!pending.isEmpty()) {
			Pending p = pending.poll();
			ctx.write(p.msg, p.promise);
		}
		if (flushLater) ctx.flush();
		ByteBuf rest = in;
		in = Unpooled.EMPTY_BUFFER;
		ctx.pipeline().remove(this);
		if (rest.isReadable()) ctx.fireChannelRead(rest);
		else rest.release();
	}

	private void fail(ChannelHandlerContext ctx, IOException e) {
		failed = true;
		ctx.fireExceptionCaught(e);
		ctx.close();
	}

	private static String socks5Error(int code) {
		return switch (code) {
			case 1 -> "general failure";
			case 2 -> "not allowed by ruleset";
			case 3 -> "network unreachable";
			case 4 -> "host unreachable";
			case 5 -> "connection refused";
			case 6 -> "TTL expired";
			case 7 -> "command not supported";
			case 8 -> "address type not supported";
			default -> "code " + code;
		};
	}
}
