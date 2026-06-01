package org.example.lab8;

public class PeerInfo {
    public final String nickname;
    public final String ip;
    public final int tcpPort;
    public volatile long lastSeen;

    public PeerInfo(String nickname, String ip, int tcpPort, long lastSeen) {
        this.nickname = nickname;
        this.ip = ip;
        this.tcpPort = tcpPort;
        this.lastSeen = lastSeen;
    }
}