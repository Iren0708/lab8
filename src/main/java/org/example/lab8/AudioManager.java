package org.example.lab8;

import javax.sound.sampled.*;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.util.concurrent.atomic.AtomicBoolean;

public class AudioManager {
    // параметры звука (8кГц, 16бит, моно)
    private static final int SAMPLE_RATE = 8000;
    private static final int BITS = 16;
    private static final int MONO = 1;
    private static final int BUFFER = 960;

    private final AudioFormat format;
    private final int localUdpPort;
    private DatagramSocket udpSocket;
    private TargetDataLine mic;
    private SourceDataLine speakers;

    private volatile boolean inCall = false;
    private final AtomicBoolean pushToTalk = new AtomicBoolean(false);

    private InetAddress remoteAddr;
    private int remoteUdpPort;

    // регулировка громкости (0..2)
    private float speakerLevel = 1.0f;
    private float micLevel = 1.0f;
    private float savedMicLevel = 1.0f;

    public AudioManager(int udpPort) throws LineUnavailableException, SocketException {
        this.localUdpPort = udpPort;
        this.format = new AudioFormat(SAMPLE_RATE, BITS, MONO, true, false);
        this.udpSocket = new DatagramSocket(udpPort);
        this.mic = AudioSystem.getTargetDataLine(format);
        this.speakers = AudioSystem.getSourceDataLine(format);
    }

    // ===== управление громкостью (вар.14) =====

    public void setSpeakerVolume(float val) {
        this.speakerLevel = clamp(val, 0f, 2f);
    }

    public void setMicVolume(float val) {
        this.micLevel = clamp(val, 0f, 2f);
    }

    public void toggleMute() {
        if (micLevel > 0.05f) {
            savedMicLevel = micLevel;
            setMicVolume(0f);
        } else {
            setMicVolume(savedMicLevel);
        }
    }

    public boolean isMuted() {
        return micLevel < 0.05f;
    }

    private float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    // изменение уровня звука для 16-битных сэмплов
    private byte[] applyGain(byte[] data, float gain) {
        if (gain == 1.0f) return data;
        byte[] out = new byte[data.length];
        for (int i = 0; i < data.length; i += 2) {
            int sample = (data[i+1] << 8) | (data[i] & 0xFF);
            sample = (int)(sample * gain);
            sample = Math.max(-32768, Math.min(32767, sample));
            out[i] = (byte)(sample & 0xFF);
            out[i+1] = (byte)((sample >> 8) & 0xFF);
        }
        return out;
    }

    // ===== управление звонком =====

    public void startCall(InetAddress ip, int port) throws LineUnavailableException {
        this.remoteAddr = ip;
        this.remoteUdpPort = port;
        this.inCall = true;

        mic.open(format);
        mic.start();
        speakers.open(format);
        speakers.start();

        new Thread(this::sendLoop, "audio_send").start();
        new Thread(this::recvLoop, "audio_recv").start();
    }

    public void stopCall() {
        this.inCall = false;
        if (mic.isOpen()) { mic.stop(); mic.close(); }
        if (speakers.isOpen()) { speakers.stop(); speakers.close(); }
    }

    public void setSpeaking(boolean active) {
        pushToTalk.set(active);
    }

    public int getUdpPort() {
        return localUdpPort;
    }

    // отправка с учётом громкости микрофона
    private void sendLoop() {
        byte[] buf = new byte[BUFFER];
        while (inCall) {
            if (pushToTalk.get()) {
                int read = mic.read(buf, 0, buf.length);
                if (read > 0) {
                    byte[] processed = applyGain(buf, micLevel);
                    try {
                        udpSocket.send(new DatagramPacket(processed, read, remoteAddr, remoteUdpPort));
                    } catch (IOException e) { break; }
                }
            } else {
                try { Thread.sleep(5); } catch (InterruptedException e) { break; }
            }
        }
    }

    // приём с учётом громкости динамиков
    private void recvLoop() {
        byte[] buf = new byte[BUFFER];
        while (inCall) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                udpSocket.receive(p);
                byte[] processed = applyGain(p.getData(), speakerLevel);
                speakers.write(processed, 0, p.getLength());
            } catch (IOException e) { break; }
        }
    }

    public void cleanup() {
        inCall = false;
        if (udpSocket != null && !udpSocket.isClosed()) {
            udpSocket.close();
        }
    }
}