package dev.theancientsouls.check;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.ReferenceCountUtil;
import java.net.InetSocketAddress;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.Connection;
import static dev.theancientsouls.check.SaveCheck.expect;

/** Only the two ends of the test visitor's loopback play connection, after login. */
final class DuoLatency extends ChannelInboundHandlerAdapter {
    private static final int DELAY = Integer.getInteger("tas.duoDelayMs", 0);
    private static final String KEY = "tas_test_latency";
    private static volatile DuoLatency current;
    private volatile long reads;
    private long totalNs;
    private final String side;

    private DuoLatency(String side) { this.side = side; }

    static void install(Connection connection, String side) {
        if (DELAY == 0) return;
        expect(DELAY > 0 && DELAY <= 500 && connection.getRemoteAddress() instanceof InetSocketAddress a
                && a.getAddress().isLoopbackAddress(), "expected local duo connection");
        var pipe = connection.channel().pipeline();
        if (pipe.get(KEY) != null) return;
        var sample = new DuoLatency(side);
        pipe.addFirst(KEY, sample);
        current = sample;
        System.out.println("TAS_DUO_DELAY side="+side+" oneWayMs="+DELAY);
    }

    // Scheduling inbound buffers and read boundaries on their own event loop preserves TCP order.
    // Never sleep a network or game thread, or delay local file coordination.
    @Override public void channelRead(ChannelHandlerContext ctx, Object msg) {
        long start = System.nanoTime();
        ctx.executor().schedule(() -> {
            if (ctx.isRemoved() || !ctx.channel().isActive()) {
                ReferenceCountUtil.release(msg);
                return;
            }
            totalNs += System.nanoTime() - start;
            reads++;
            ctx.fireChannelRead(msg);
        }, DELAY, TimeUnit.MILLISECONDS);
    }

    @Override public void channelReadComplete(ChannelHandlerContext ctx) {
        ctx.executor().schedule(() -> {
            if (!ctx.isRemoved() && ctx.channel().isActive()) ctx.fireChannelReadComplete();
        }, DELAY, TimeUnit.MILLISECONDS);
    }

    static void verify() {
        if (DELAY == 0) return;
        var s = current;
        expect(s != null && s.reads > 0, "no delayed play data");
        long count = s.reads;
        long mean = s.totalNs / count / 1000;
        expect(mean >= DELAY * 1000L - 1000, "insufficient inbound delay");
        System.out.println("TAS_DUO_DELAY_OK side="+s.side+" reads="+count+" meanUs="+mean);
    }
}
