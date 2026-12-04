package com.vibecouchpad.app.net;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Finds VibeCouchpad servers on the local network with a UDP broadcast. Pure Java; call off the UI thread. */
public final class Discovery {

    public static final class Found {
        public final String name;
        public final String host;
        public final int port;

        Found(String name, String host, int port) {
            this.name = name;
            this.host = host;
            this.port = port;
        }
    }

    private Discovery() {}

    public static List<Found> scan(int timeoutMs) throws IOException {
        Map<String, Found> found = new LinkedHashMap<>();
        byte[] msg = "VIBECOUCHPAD_DISCOVER 1".getBytes(StandardCharsets.UTF_8);
        Set<InetAddress> targets = broadcastAddresses();
        targets.add(InetAddress.getByName("255.255.255.255"));

        try (DatagramSocket ds = new DatagramSocket()) {
            ds.setBroadcast(true);
            ds.setSoTimeout(200);
            byte[] buf = new byte[1024];
            long end = System.currentTimeMillis() + timeoutMs;
            long nextSend = 0;
            while (System.currentTimeMillis() < end) {
                long now = System.currentTimeMillis();
                if (now >= nextSend) {
                    for (InetAddress t : targets) {
                        try {
                            ds.send(new DatagramPacket(msg, msg.length, t, Proto.DISCOVERY_PORT));
                        } catch (IOException ignored) {
                            // some interfaces refuse broadcast; others may still work
                        }
                    }
                    nextSend = now + 700;
                }
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    ds.receive(p);
                    String s = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8).trim();
                    String[] parts = s.split(" ");
                    if (parts.length >= 4 && parts[0].equals("VIBECOUCHPAD_SERVER")) {
                        String ip = p.getAddress().getHostAddress();
                        int port;
                        try {
                            port = Integer.parseInt(parts[2]);
                        } catch (NumberFormatException e) {
                            port = Proto.TCP_PORT;
                        }
                        found.put(ip, new Found(Proto.unb64(parts[3]), ip, port));
                    }
                } catch (SocketTimeoutException ignored) {
                    // keep waiting until the deadline
                }
            }
        }
        return new ArrayList<>(found.values());
    }

    static Set<InetAddress> broadcastAddresses() {
        Set<InetAddress> out = new LinkedHashSet<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress b = ia.getBroadcast();
                    if (b != null) out.add(b);
                }
            }
        } catch (Exception ignored) {
            // fall back to the global broadcast address only
        }
        return out;
    }
}
