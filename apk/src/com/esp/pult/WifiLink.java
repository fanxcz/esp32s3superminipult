package com.esp.pult;

import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

final class WifiLink implements Link {
    private final ConnectivityManager networks;
    private final String host;
    private final int port;
    private final Listener listener;
    private final CommandQueue queue = new CommandQueue(32);
    private final Thread worker = new Thread(this::run, "esp-websocket");
    private volatile Socket socket;
    private volatile boolean closed;
    private volatile boolean ready;

    volatile Network network;
    volatile boolean authorized;
    private boolean fast;
    private int sequence;
    String pin="";
    WifiLink(ConnectivityManager networks, String host, int port, Listener listener) {
        this.networks = networks;
        this.host = host;
        this.port = port;
        this.listener = listener;
    }

    @Override public void start() { worker.start(); }

    @Override public String send(Command command) {
        if (!ready || closed) return Lang.t("Wi-Fi: соединение ещё не готово","Wi-Fi not ready");
        return queue.offer(command) ? null : Lang.t("Wi-Fi: очередь заполнена","Wi-Fi queue full");
    }

    private Socket openSocket() throws IOException {
        for (Network network : networks.getAllNetworks()) {
            NetworkCapabilities caps = networks.getNetworkCapabilities(network);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                this.network=network;
                return network.getSocketFactory().createSocket();
            }
        }
        return new Socket();
    }

    private void run() {
        listener.state(Lang.t("Wi-Fi · подключаюсь к ","Wi-Fi · connecting to ") + host + ":" + port, false, false);
        try (Socket candidate = openSocket()) {
            socket = candidate;
            if (closed) return;
            WebSocket ws = new WebSocket(candidate, host, port);
            int id = 1;
            Command ping = new Command("ping");
            String status=exchange(ws,new Command("status"),id++);
            if(status.trim().equals("err: PIN")){
                if(pin.isEmpty()||network==null)throw new IOException(Lang.t("Проверьте Wi-Fi и PIN в разделе Плата","Check Wi-Fi and PIN under Board"));
                if(!exchange(ws,new Command("auth",pin),id++).trim().equals("ok")){
                    Thread.sleep(1650);
                    if(closed||!exchange(ws,new Command("auth",pin),id++).trim().equals("ok"))
                        throw new IOException(Lang.t("Проверьте PIN в разделе Плата","Check PIN under Board"));
                }
                authorized=true;
                status=exchange(ws,new Command("status"),id++);
            }
            Command.checkStatus(status);
            fast=status.contains("proto=3");
            ready = true;
            listener.state("Wi-Fi · " + host + ":" + port, true, false);
            while (!closed) {
                Command command = queue.poll(4000);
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
        byte[] packet=fast ? MotionPacket.make(command.name,command.args,sequence) : null;
        if(packet!=null){
            id=sequence;
            sequence=(sequence+1)&65535;
            ws.frame(2,packet);
        }else ws.sendText(command.json(id).toString());
        for (int count = 0; count < 16; count++) {
            JSONObject message = new JSONObject(ws.readText());
            if (message.optInt("id", -1) == id) return message.optString("reply");
        }
        throw new IOException(Lang.t("нет ответа на ","No reply to ") + command.name);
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
