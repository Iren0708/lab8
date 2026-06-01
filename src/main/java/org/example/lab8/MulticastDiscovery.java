package org.example.lab8;

import java.io.IOException;
import java.net.*;
import java.util.concurrent.*;

public class MulticastDiscovery {
    // другая группа и порт чтобы не совпадало с оригиналом
    private static final String MULTICAST_ADDRESS = "224.0.0.1";
    private static final int MULTICAST_PORT = 9877;
    private static final int HELLO_INTERVAL = 4;     // секунды
    private static final int TIMEOUT_MS = 15000;     // 15 секунд

    private final String myName;
    private final String myIp;
    private final int myTcpPort;
    private final ConcurrentMap<String, PeerInfo> knownPeers = new ConcurrentHashMap<>();
    private MulticastSocket mSocket;
    private volatile boolean active = false;
    private ScheduledExecutorService scheduler;

    public MulticastDiscovery(String nickname, int tcpPort) throws IOException {
        this.myName = nickname;
        this.myTcpPort = tcpPort;
        this.myIp = InetAddress.getLocalHost().getHostAddress();
        this.mSocket = new MulticastSocket(MULTICAST_PORT);
        this.mSocket.joinGroup(InetAddress.getByName(MULTICAST_ADDRESS));
        this.mSocket.setSoTimeout(1000);
    }

    public void start() {
        active = true;
        new Thread(this::listen, "mcast_listen").start();

        scheduler = Executors.newScheduledThreadPool(1);
        scheduler.scheduleAtFixedRate(this::sendAnnounce, 0, HELLO_INTERVAL, TimeUnit.SECONDS);
        scheduler.scheduleAtFixedRate(this::cleanupOldPeers, 5, 5, TimeUnit.SECONDS);
    }

    // прослушивание multicast-сообщений
    private void listen() {
        byte[] buffer = new byte[512];
        while (active) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                mSocket.receive(packet);
                String msg = new String(packet.getData(), 0, packet.getLength()).trim();

                if (msg.startsWith("HELLO|")) {
                    String[] parts = msg.split("\\|");
                    if (parts.length == 4 && !parts[1].equals(myName)) {
                        knownPeers.put(parts[1], new PeerInfo(parts[1], parts[2], Integer.parseInt(parts[3]), System.currentTimeMillis()));
                    }
                }
            } catch (IOException ignored) {}
        }
    }

    // отправка HELLO в multicast-группу
    private void sendAnnounce() {
        try {
            String msg = String.format("HELLO|%s|%s|%d", myName, myIp, myTcpPort);
            InetAddress group = InetAddress.getByName(MULTICAST_ADDRESS);
            DatagramPacket packet = new DatagramPacket(msg.getBytes(), msg.length(), group, MULTICAST_PORT);
            mSocket.send(packet);
        } catch (IOException ignored) {}
    }

    // удаляем тех от кого давно не было вестей
    private void cleanupOldPeers() {
        long now = System.currentTimeMillis();
        knownPeers.entrySet().removeIf(e -> now - e.getValue().lastSeen > TIMEOUT_MS);
    }

    public ConcurrentMap<String, PeerInfo> getPeers() {
        return knownPeers;
    }

    public void stop() {
        active = false;
        if (scheduler != null) {
            scheduler.shutdown();
        }
        if (mSocket != null && !mSocket.isClosed()) {
            mSocket.close();
        }
    }
}