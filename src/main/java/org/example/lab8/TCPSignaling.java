package org.example.lab8;

import java.io.*;
import java.net.*;
import java.util.function.Consumer;

public class TCPSignaling {
    private ServerSocket serverListener;
    private Socket activeConnection;
    private PrintWriter outputWriter;
    private BufferedReader inputReader;
    private volatile boolean listening = true;
    private final Consumer<String> messageHandler;
    private final int localPort;
    private String remoteIp;

    public TCPSignaling(int port, Consumer<String> onMessage) {
        this.localPort = port;
        this.messageHandler = onMessage;
    }

    // запускаем сервер для входящих соединений
    public void startServer() {
        new Thread(() -> {
            try {
                serverListener = new ServerSocket(localPort);
                while (listening) {
                    Socket client = serverListener.accept();
                    handleNewConnection(client);
                }
            } catch (IOException ignored) {}
        }, "tcp_server").start();
    }

    // обрабатываем новое подключение
    private void handleNewConnection(Socket socket) {
        try {
            activeConnection = socket;
            this.remoteIp = socket.getInetAddress().getHostAddress();
            outputWriter = new PrintWriter(socket.getOutputStream(), true);
            inputReader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
            readMessages();
        } catch (IOException ignored) {}
    }

    // исходящее подключение к собеседнику
    public boolean connect(String ip, int port) {
        try {
            activeConnection = new Socket(ip, port);
            this.remoteIp = ip;
            outputWriter = new PrintWriter(activeConnection.getOutputStream(), true);
            inputReader = new BufferedReader(new InputStreamReader(activeConnection.getInputStream()));
            new Thread(this::readMessages, "tcp_reader").start();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    // чтение входящих сообщений
    private void readMessages() {
        try {
            String line;
            while (listening && (line = inputReader.readLine()) != null) {
                messageHandler.accept(line);
            }
        } catch (IOException ignored) {}
    }

    // отправка команды
    public void send(String msg) {
        if (outputWriter != null) {
            outputWriter.println(msg);
        }
    }

    // получить IP удалённого собеседника
    public String getRemoteIp() {
        return remoteIp;
    }

    // закрыть активное соединение
    public void closeConnection() {
        try {
            if (activeConnection != null && !activeConnection.isClosed()) {
                activeConnection.close();
            }
        } catch (IOException ignored) {}
    }

    // остановить всё
    public void stop() {
        listening = false;
        try {
            if (serverListener != null) {
                serverListener.close();
            }
            if (activeConnection != null && !activeConnection.isClosed()) {
                activeConnection.close();
            }
        } catch (IOException ignored) {}
    }
}