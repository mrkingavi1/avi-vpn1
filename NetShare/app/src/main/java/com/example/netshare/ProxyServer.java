package com.example.netshare;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** Small HTTP + HTTPS (CONNECT) proxy. Only serves clients whose IP starts with allowedPrefix. */
public class ProxyServer {
    private final int port;
    private final String allowedPrefix;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private ServerSocket server;

    public ProxyServer(int port, String allowedPrefix) {
        this.port = port;
        this.allowedPrefix = allowedPrefix;
    }

    public void start() throws IOException {
        server = new ServerSocket(port);
        pool.execute(() -> {
            while (!server.isClosed()) {
                try {
                    Socket client = server.accept();
                    pool.execute(() -> handle(client));
                } catch (IOException ignored) { }
            }
        });
    }

    public void stop() {
        try { if (server != null) server.close(); } catch (IOException ignored) { }
        pool.shutdownNow();
    }

    private void handle(Socket client) {
        try (Socket c = client) {
            if (!c.getInetAddress().getHostAddress().startsWith(allowedPrefix)) return;
            InputStream in = c.getInputStream();
            OutputStream out = c.getOutputStream();
            String header = readHeader(in);
            if (header == null) return;

            String[] lines = header.split("\r\n");
            String[] first = lines[0].split(" ");
            if (first.length < 3) return;

            if (first[0].equals("UDP")) {
                udpRelay(c, URI.create("udp://" + first[1]));
            } else if (first[0].equalsIgnoreCase("CONNECT")) {
                URI u = URI.create("https://" + first[1]);
                try (Socket remote = connect(u.getHost(), u.getPort() < 0 ? 443 : u.getPort())) {
                    out.write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                    relay(c, remote);
                }
            } else {
                URI u = URI.create(first[1]);
                if (u.getHost() == null) return;
                String path = (u.getRawPath() == null || u.getRawPath().isEmpty()) ? "/" : u.getRawPath();
                if (u.getRawQuery() != null) path += "?" + u.getRawQuery();
                StringBuilder req = new StringBuilder(first[0] + " " + path + " " + first[2] + "\r\n");
                for (int i = 1; i < lines.length; i++) {
                    String l = lines[i].toLowerCase(java.util.Locale.ROOT);
                    if (l.startsWith("proxy-") || l.startsWith("connection:")) continue;
                    req.append(lines[i]).append("\r\n");
                }
                req.append("Connection: close\r\n\r\n");
                try (Socket remote = connect(u.getHost(), u.getPort() < 0 ? 80 : u.getPort())) {
                    remote.getOutputStream().write(req.toString().getBytes(StandardCharsets.ISO_8859_1));
                    relay(c, remote);
                }
            }
        } catch (Exception ignored) { }
    }

    /** Datagrams travel over the TCP connection as 2-byte length + data. */
    private void udpRelay(Socket client, URI target) throws IOException {
        try (DatagramSocket udp = new DatagramSocket()) {
            udp.connect(new InetSocketAddress(target.getHost(), target.getPort()));
            udp.setSoTimeout(60000);
            pool.execute(() -> {
                try {
                    DataInputStream in = new DataInputStream(client.getInputStream());
                    while (true) {
                        byte[] d = new byte[in.readUnsignedShort()];
                        in.readFully(d);
                        udp.send(new DatagramPacket(d, d.length));
                    }
                } catch (IOException e) { udp.close(); }
            });
            DataOutputStream out = new DataOutputStream(client.getOutputStream());
            byte[] buf = new byte[65535];
            while (true) {
                DatagramPacket packet = new DatagramPacket(buf, buf.length);
                udp.receive(packet);
                out.writeShort(packet.getLength());
                out.write(buf, 0, packet.getLength());
                out.flush();
            }
        }
    }

    private static Socket connect(String host, int port) throws IOException {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), 15000);
        return s;
    }

    private static String readHeader(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int state = 0, b;
        while (buf.size() < 65536 && (b = in.read()) != -1) {
            buf.write(b);
            if (b == '\r' && (state == 0 || state == 2)) state++;
            else if (b == '\n' && (state == 1 || state == 3)) state++;
            else state = (b == '\r') ? 1 : 0;
            if (state == 4) return new String(buf.toByteArray(), StandardCharsets.ISO_8859_1);
        }
        return null;
    }

    /** Copies both directions until either side finishes. */
    private void relay(Socket client, Socket remote) throws IOException {
        pool.execute(() -> {
            try { copy(client.getInputStream(), remote.getOutputStream()); remote.shutdownOutput(); }
            catch (IOException ignored) { }
        });
        copy(remote.getInputStream(), client.getOutputStream());
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] data = new byte[16384];
        int n;
        while ((n = in.read(data)) != -1) {
            out.write(data, 0, n);
            out.flush();
        }
    }
}
