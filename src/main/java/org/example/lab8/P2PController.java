package org.example.lab8;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import java.net.InetAddress;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class P2PController {
    @FXML private TextField nickInput;
    @FXML private TextField tcpInput;
    @FXML private TextField udpInput;
    @FXML private TextField logArea;
    @FXML private ListView<String> peerList;
    @FXML private Button startBtn;
    @FXML private Button callBtn;
    @FXML private Button endBtn;
    @FXML private Slider inVolume;
    @FXML private Slider outVolume;
    @FXML private Label inLabel;
    @FXML private Label outLabel;
    @FXML private Button muteBtn;

    private ObservableList<String> contacts = FXCollections.observableArrayList();
    private MulticastDiscovery discovery;
    private TCPSignaling signaling;
    private AudioManager audio;
    private PeerInfo selected;
    private volatile boolean activeCall = false;
    private ScheduledExecutorService updater;
    private String lastConnectedIp;

    @FXML
    public void initialize() {
        peerList.setItems(contacts);

        peerList.getSelectionModel().selectedItemProperty().addListener((obs, old, val) -> {
            if (val != null && discovery != null) {
                String name = val.split(" ")[0];
                selected = discovery.getPeers().get(name);
                callBtn.setDisable(selected == null || activeCall);
            }
        });

        setupVolumeSliders();
    }

    private void setupVolumeSliders() {
        inVolume.setMin(0);
        inVolume.setMax(2);
        inVolume.setValue(1);
        inVolume.valueProperty().addListener((obs, old, val) -> {
            double v = val.doubleValue();
            inLabel.setText(String.format("%.0f%%", v * 50));
            if (audio != null && activeCall) {
                audio.setSpeakerVolume((float) v);
            }
        });

        outVolume.setMin(0);
        outVolume.setMax(2);
        outVolume.setValue(1);
        outVolume.valueProperty().addListener((obs, old, val) -> {
            double v = val.doubleValue();
            outLabel.setText(String.format("%.0f%%", v * 50));
            if (audio != null && activeCall) {
                audio.setMicVolume((float) v);
            }
        });

        muteBtn.setOnAction(e -> {
            if (audio != null && activeCall) {
                audio.toggleMute();
                muteBtn.setText(audio.isMuted() ? "🔇 Заглушен" : "🔊 Заглушить");
            }
        });
    }

    @FXML
    private void onStart() {
        try {
            int tcp = Integer.parseInt(tcpInput.getText());
            int udp = Integer.parseInt(udpInput.getText());
            String nick = nickInput.getText().trim();
            if (nick.isEmpty()) { showAlert("нужен никнейм"); return; }

            discovery = new MulticastDiscovery(nick, tcp);
            discovery.start();
            signaling = new TCPSignaling(tcp, this::onSignal);
            signaling.startServer();
            audio = new AudioManager(udp);

            startBtn.setDisable(true);
            updateStatus("узел запущен, ищу собеседников...");
            startPeerUpdater();
        } catch (Exception e) {
            showAlert("ошибка: " + e.getMessage());
        }
    }

    @FXML
    private void onCall() {
        if (selected == null || activeCall) return;

        boolean ok = signaling.connect(selected.ip, selected.tcpPort);
        if (ok) {
            lastConnectedIp = selected.ip;
            signaling.send("CALL_START|" + audio.getUdpPort());
            updateStatus("вызов " + selected.nickname + "...");

            new Thread(() -> {
                try { Thread.sleep(7000); } catch (InterruptedException e) {}
                if (!activeCall) Platform.runLater(() -> {
                    updateStatus("нет ответа");
                    callBtn.setDisable(false);
                });
            }).start();
        } else {
            updateStatus("не удалось подключиться");
        }
    }

    @FXML
    private void onEnd() {
        if (signaling != null && activeCall) {
            signaling.send("CALL_END");
            signaling.closeConnection();
        }
        if (audio != null) {
            audio.stopCall();
        }

        activeCall = false;
        endBtn.setDisable(true);
        muteBtn.setDisable(true);
        callBtn.setDisable(selected == null);
        updateStatus("звонок завершён, готов к новому");
    }

    private void startPeerUpdater() {
        updater = Executors.newScheduledThreadPool(1);
        updater.scheduleAtFixedRate(() -> {
            if (discovery != null) {
                Platform.runLater(this::refreshPeerList);
            }
        }, 0, 6, TimeUnit.SECONDS);
    }

    private void refreshPeerList() {
        contacts.clear();
        for (Map.Entry<String, PeerInfo> e : discovery.getPeers().entrySet()) {
            contacts.add(e.getKey() + " (" + e.getValue().ip + ")");
        }
    }

    private void onSignal(String msg) {
        Platform.runLater(() -> {
            if (msg.startsWith("CALL_START|")) {
                try {
                    int remoteUdp = Integer.parseInt(msg.split("\\|")[1]);
                    signaling.send("CALL_ACCEPTED|" + audio.getUdpPort());
                    updateStatus("входящий вызов, принимаю...");
                    String callerIp = signaling.getRemoteIp();
                    startAudio(callerIp, remoteUdp);
                } catch (Exception e) {
                    updateStatus("ошибка приёма вызова");
                }
            } else if (msg.startsWith("CALL_ACCEPTED|")) {
                try {
                    int remoteUdp = Integer.parseInt(msg.split("\\|")[1]);
                    updateStatus("собеседник ответил, разговор начат");
                    startAudio(lastConnectedIp, remoteUdp);
                } catch (Exception e) {
                    updateStatus("ошибка");
                }
            } else if (msg.equals("CALL_END")) {
                if (activeCall) {
                    onEnd();
                    updateStatus("собеседник завершил звонок");
                }
            }
        });
    }

    private void startAudio(String ip, int udp) {
        try {
            audio.startCall(InetAddress.getByName(ip), udp);
            activeCall = true;
            callBtn.setDisable(true);
            endBtn.setDisable(false);
            muteBtn.setDisable(false);
            muteBtn.setText("🔊 Заглушить");
            audio.setSpeakerVolume((float) inVolume.getValue());
            audio.setMicVolume((float) outVolume.getValue());
            updateStatus("разговор идёт");
        } catch (Exception e) {
            updateStatus("ошибка аудио: " + e.getMessage());
        }
    }

    private void updateStatus(String msg) {
        Platform.runLater(() -> logArea.setText(msg));
    }

    private void showAlert(String msg) {
        Platform.runLater(() -> {
            Alert a = new Alert(Alert.AlertType.ERROR);
            a.setContentText(msg);
            a.show();
        });
    }

    public void cleanup() {
        if (updater != null) updater.shutdown();
        if (discovery != null) discovery.stop();
        if (signaling != null) signaling.stop();
        if (audio != null) audio.cleanup();
    }
}