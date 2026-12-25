package com.example.netshare;

import java.io.*;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** Turns IPv4 TCP/UDP packets from the VPN interface into streams to the sharing phone. Pure Java. */
public class Tunnel {
    public interface Link {
        Socket open() throws IOException;      // socket connected to the sharing phone's proxy
        void write(byte[] packet);             // packet back to the VPN interface
    }

    private static final int FIN = 1, SYN = 2, RST = 4, PSH = 8, ACK = 16, MSS = 1360;
    private final Link link;
    private final ConcurrentHashMap<String, Tcp> tcp = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Udp> udp = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();

    public Tunnel(Link link) {
        this.link = link;
        timer.scheduleWithFixedDelay(() -> { for (Tcp t : tcp.values()) t.retransmit(); }, 1, 1, TimeUnit.SECONDS);
    }

    public void stop() {
        timer.shutdownNow();
        for (Tcp t : tcp.values()) t.close();
        for (Udp u : udp.values()) u.close();
        pool.shutdownNow();
    }

    /** Called from one reader thread for every packet. */
    public void packet(byte[] p, int len) {
        if (len < 28 || (p[0] >> 4) != 4) return;
        ByteBuffer b = ByteBuffer.wrap(p, 0, len);
        int ihl = (p[0] & 15) * 4, total = b.getShort(2) & 0xffff, proto = p[9];
        if (total > len || (b.getShort(6) & 0x3fff) != 0) return;   // fragments are not handled
        int src = b.getInt(12), dst = b.getInt(16);
        int sport = b.getShort(ihl) & 0xffff, dport = b.getShort(ihl + 2) & 0xffff;
        String key = sport + ">" + dst + ":" + dport;
        if (proto == 17) {
            byte[] data = new byte[total - ihl - 8];
            System.arraycopy(p, ihl + 8, data, 0, data.length);
            udp.computeIfAbsent(key, k -> new Udp(k, src, dst, sport, dport)).out.offer(data);
        } else if (proto == 6 && len >= ihl + 20) {
            int seq = b.getInt(ihl + 4), ack = b.getInt(ihl + 8);
            int off = ((p[ihl + 12] >> 4) & 15) * 4, flags = p[ihl + 13] & 63;
            int window = b.getShort(ihl + 14) & 0xffff;
            byte[] data = new byte[total - ihl - off];
            System.arraycopy(p, ihl + off, data, 0, data.length);
            Tcp t = tcp.get(key);
            if (t == null) {
                if ((flags & SYN) != 0 && (flags & ACK) == 0) {
                    t = new Tcp(key, src, dst, sport, dport, seq + 1, window);
                    tcp.put(key, t);
                    pool.execute(t::run);
                } else if ((flags & RST) == 0) {
                    sendTcp(dst, src, dport, sport, ack, seq + data.length, RST | ACK, new byte[0], 0, false);
                }
            } else {
                t.receive(seq, ack, flags, window, data);
            }
        }
    }

    private static String ip(int a) {
        return (a >>> 24) + "." + ((a >> 16) & 255) + "." + ((a >> 8) & 255) + "." + (a & 255);
    }

    private static String readReply(InputStream in) throws IOException {
        StringBuilder s = new StringBuilder();
        int c;
        while (s.indexOf("\r\n\r\n") < 0 && s.length() < 1024 && (c = in.read()) != -1) s.append((char) c);
        return s.toString();
    }

    private class Tcp {
        final String key;
        final int src, dst, sport, dport;
        final LinkedBlockingQueue<byte[]> toServer = new LinkedBlockingQueue<>();  // empty array = EOF
        final ByteArrayOutputStream unacked = new ByteArrayOutputStream();
        Socket socket;
        int received, written;          // app -> server sequence numbers
        int sndUna, sndNext, window;    // server -> app sequence numbers
        boolean established, appFin, serverFin, closed;
        long lastProgress = System.currentTimeMillis();

        Tcp(String key, int src, int dst, int sport, int dport, int seq, int window) {
            this.key = key; this.src = src; this.dst = dst; this.sport = sport; this.dport = dport;
            this.received = this.written = seq;
            this.window = window;
            this.sndUna = this.sndNext = (int) System.nanoTime();
        }

        void run() {
            try {
                Socket s = link.open();
                synchronized (this) { if (closed) { s.close(); return; } socket = s; }
                String target = ip(dst) + ":" + dport;
                s.getOutputStream().write(("CONNECT " + target + " HTTP/1.1\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                if (!readReply(s.getInputStream()).startsWith("HTTP/1.1 200")) throw new IOException("refused");
                synchronized (this) {
                    send(sndNext, SYN | ACK, new byte[0], 0);
                    sndNext++; sndUna = sndNext;
                    established = true;
                }
                pool.execute(this::upload);
                byte[] buf = new byte[MSS];
                InputStream in = s.getInputStream();
                int n;
                while ((n = in.read(buf)) != -1) {
                    synchronized (this) {
                        while (!closed && (sndNext - sndUna) + n > window) wait(1000);
                        if (closed) return;
                        unacked.write(buf, 0, n);
                        send(sndNext, ACK | PSH, buf, n);
                        sndNext += n;
                    }
                }
                synchronized (this) {
                    if (closed) return;
                    send(sndNext, FIN | ACK, new byte[0], 0);
                    sndNext++;
                    serverFin = true;
                }
            } catch (Exception e) {
                reset();
            }
        }

        private void upload() {
            try {
                OutputStream out = socket.getOutputStream();
                while (true) {
                    byte[] data = toServer.take();
                    if (data.length > 0) out.write(data); else socket.shutdownOutput();
                    synchronized (this) {
                        if (closed) return;
                        written += data.length > 0 ? data.length : 1;   // ACK only after writing: natural flow control
                        send(sndNext, ACK, new byte[0], 0);
                    }
                    if (data.length == 0) return;
                }
            } catch (Exception e) {
                if (!closed) reset();
            }
        }

        synchronized void receive(int seq, int ack, int flags, int win, byte[] data) {
            if ((flags & RST) != 0) { close(); return; }
            if (!established) return;
            window = win;
            if ((flags & ACK) != 0 && ack - sndUna > 0 && sndNext - ack >= 0) {
                byte[] all = unacked.toByteArray();
                int done = Math.min(ack - sndUna, all.length);
                unacked.reset();
                unacked.write(all, done, all.length - done);
                sndUna = ack;
                lastProgress = System.currentTimeMillis();
            }
            if (data.length > 0 || (flags & FIN) != 0) {
                if (seq == received && !appFin) {
                    if (data.length > 0) { toServer.offer(data); received += data.length; }
                    if ((flags & FIN) != 0) { toServer.offer(new byte[0]); received++; appFin = true; }
                } else {
                    send(sndNext, ACK, new byte[0], 0);
                }
            }
            notifyAll();
            if (appFin && serverFin && sndUna == sndNext && written == received) close();
        }

        synchronized void retransmit() {
            if (closed || unacked.size() == 0 || System.currentTimeMillis() - lastProgress < 1000) return;
            byte[] all = unacked.toByteArray();
            for (int i = 0; i < all.length; i += MSS) {
                byte[] part = java.util.Arrays.copyOfRange(all, i, Math.min(all.length, i + MSS));
                send(sndUna + i, ACK | PSH, part, part.length);
            }
            if (serverFin) send(sndNext - 1, FIN | ACK, new byte[0], 0);
            lastProgress = System.currentTimeMillis();
        }

        private void send(int seq, int flags, byte[] data, int n) {
            sendTcp(dst, src, dport, sport, seq, written, flags, data, n, (flags & SYN) != 0);
        }

        synchronized void reset() {
            if (!closed) send(sndNext, RST | ACK, new byte[0], 0);
            close();
        }

        synchronized void close() {
            if (closed) return;
            closed = true;
            tcp.remove(key, this);
            try { if (socket != null) socket.close(); } catch (IOException ignored) { }
            toServer.offer(new byte[0]);
            notifyAll();
        }
    }

    private class Udp {
        final String key;
        final int src, dst, sport, dport;
        final LinkedBlockingQueue<byte[]> out = new LinkedBlockingQueue<>(128);
        volatile Socket socket;

        Udp(String key, int src, int dst, int sport, int dport) {
            this.key = key; this.src = src; this.dst = dst; this.sport = sport; this.dport = dport;
            pool.execute(this::run);
        }

        void run() {
            try (Socket s = link.open()) {
                socket = s;
                s.setSoTimeout(60000);
                DataOutputStream os = new DataOutputStream(s.getOutputStream());
                os.write(("UDP " + ip(dst) + ":" + dport + " HTTP/1.1\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                pool.execute(() -> {
                    try {
                        while (!s.isClosed()) {
                            byte[] d = out.poll(1, TimeUnit.SECONDS);
                            if (d == null) continue;
                            os.writeShort(d.length);
                            os.write(d);
                            os.flush();
                        }
                    } catch (Exception ignored) { }
                });
                DataInputStream in = new DataInputStream(s.getInputStream());
                while (true) {
                    byte[] d = new byte[in.readUnsignedShort()];
                    in.readFully(d);
                    sendUdp(dst, src, dport, sport, d);
                }
            } catch (Exception ignored) {
            } finally {
                udp.remove(key, this);
            }
        }

        void close() {
            try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        }
    }

    private void sendTcp(int src, int dst, int sport, int dport, int seq, int ack, int flags,
                         byte[] data, int n, boolean mss) {
        int head = mss ? 24 : 20;
        ByteBuffer b = header(src, dst, 6, head + n);
        b.putShort(20, (short) sport).putShort(22, (short) dport).putInt(24, seq).putInt(28, ack);
        b.put(32, (byte) ((head / 4) << 4)).put(33, (byte) flags).putShort(34, (short) 65535);
        if (mss) b.putShort(40, (short) 0x0204).putShort(42, (short) MSS);
        System.arraycopy(data, 0, b.array(), 20 + head, n);
        long sum = (src >>> 16) + (src & 0xffff) + (dst >>> 16) + (dst & 0xffff) + 6 + head + n;
        b.putShort(36, checksum(b.array(), 20, head + n, sum));
        link.write(b.array());
    }

    private void sendUdp(int src, int dst, int sport, int dport, byte[] data) {
        if (data.length > 65507) return;
        ByteBuffer b = header(src, dst, 17, 8 + data.length);
        b.putShort(20, (short) sport).putShort(22, (short) dport).putShort(24, (short) (8 + data.length));
        System.arraycopy(data, 0, b.array(), 28, data.length);
        link.write(b.array());
    }

    private static ByteBuffer header(int src, int dst, int proto, int payload) {
        ByteBuffer b = ByteBuffer.allocate(20 + payload);
        b.put(0, (byte) 0x45).putShort(2, (short) (20 + payload)).put(8, (byte) 64).put(9, (byte) proto);
        b.putInt(12, src).putInt(16, dst);
        b.putShort(10, checksum(b.array(), 0, 20, 0));
        return b;
    }

    static short checksum(byte[] d, int from, int len, long sum) {
        for (int i = 0; i < len; i += 2) {
            int hi = d[from + i] & 255, lo = i + 1 < len ? d[from + i + 1] & 255 : 0;
            sum += (hi << 8) | lo;
        }
        while ((sum >> 16) != 0) sum = (sum & 0xffff) + (sum >> 16);
        return (short) ~sum;
    }
}
