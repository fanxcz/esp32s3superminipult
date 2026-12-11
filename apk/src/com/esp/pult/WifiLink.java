package com.esp.pult;

import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

final class WifiLink implements Link {
    private final ConnectivityManager networks;
    private final String host;
    private final int port;
    private final Listener listener;
    private final LinkedBlockingDeque<Command> queue = new LinkedBlockingDeque<>(32);
    private final Thread worker = new Thread(this::run, "esp-websocket");
    private volatile Socket socket;
    private volatile boolean closed;
    private volatile boolean ready;

    WifiLink(ConnectivityManager networks, String host, int port, Listener listener) {
        this.networks = networks;
        this.host = host;
        this.port = port;
        this.listener = listener;
    }

    @Override public void start() { worker.start(); }

    @Override public String send(Command command) {
        if (!ready || closed) return "Wi-Fi: соединение ещё не готово";
        if (command.name.equals("panic")) {
            queue.clear();
            queue.offerFirst(command);
            return null;
        }
        if (command.isMotion() && queue.size() >= 3) return "Wi-Fi: очередь движения заполнена";
        return queue.offerLast(command) ? null : "Wi-Fi: очередь заполнена";
    }

    private Socket openSocket() throws IOException {
        for (Network network : networks.getAllNetworks()) {
            NetworkCapabilities caps = networks.getNetworkCapabilities(network);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return network.getSocketFactory().createSocket();
            }
        }
        return new Socket();
    }

    private void run() {
        listener.state("Wi-Fi · подключаюсь к " + host + ":" + port, false, false);
        try (Socket candidate = openSocket()) {
            socket = candidate;
            if (closed) return;
            WebSocket ws = new WebSocket(candidate, host, port);
            int id = 1;
            Command ping = new Command("ping");
            Command.checkStatus(exchange(ws, new Command("status"), id++));
            ready = true;
            listener.state("Wi-Fi · " + host + ":" + port, true, false);
            while (!closed) {
                Command command = queue.pollFirst(4, TimeUnit.SECONDS);
                if (command == null) command = ping;
                long start = System.nanoTime();
                String reply = exchange(ws, command, id++);
                listener.reply(command, reply, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
            }
        } catch (Exception error) {
            if (!closed) listener.state("Wi-Fi · " + error.getMessage(), false, true);
        } finally {
            ready = false;
            queue.clear();
            socket = null;
        }
    }

    private String exchange(WebSocket ws, Command command, int id) throws Exception {
        ws.sendText(command.json(id).toString());
        for (int count = 0; count < 16; count++) {
            JSONObject message = new JSONObject(ws.readText());
            if (message.optInt("id", -1) == id) return message.optString("reply");
        }
        throw new IOException("нет ответа на " + command.name);
    }

    @Override public void close() {
        closed = true;
        ready = false;
        queue.clear();
        worker.interrupt();
        Socket active = socket;
        if (active != null) {
            try { active.close(); } catch (IOException ignored) { }
        }
    }
}
