package com.esp.pult;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Минимальный WebSocket-клиент на java.net.Socket, без внешних библиотек.
 * Умеет: маскированные текстовые кадры, ping/pong, фрагментацию,
 * автопереподключение с экспоненциальной задержкой, очередь отправки.
 */
final class WsClient {
    interface Listener {
        void onMessage(String text);
        void onState(String state, String detail);
        void onLatency(double ms);
    }

    private final String host;
    private final int port;
    private final String token;
    private final Listener listener;
    private final LinkedBlockingQueue<String> outQueue = new LinkedBlockingQueue<>();
    private final Object writeLock = new Object();
    private final SecureRandom random = new SecureRandom();
    private final byte[] maskBuf = new byte[4];   // переиспользуемый буфер маски

    private volatile boolean running;
    private volatile boolean connected;
    private volatile Socket socket;
    private volatile OutputStream output;
    private volatile long nextId = 1;
    private volatile long lastPong = 0;
    private int backoff = 1000;

    WsClient(String host, int port, String token, Listener listener) {
        this.host = host;
        this.port = port;
        this.token = token;
        this.listener = listener;
    }

    boolean isConnected() { return connected; }
    long nextId() { return nextId++; }

    void start() {
        if (running) return;
        running = true;
        new Thread(this::connectionLoop, "ws-connect").start();
        new Thread(this::senderLoop, "ws-send").start();
        new Thread(this::heartbeatLoop, "ws-ping").start();
    }

    void stop() {
        running = false;
        connected = false;
        closeSocket();
    }

    void send(String json) {
        if (json != null) outQueue.add(json);
    }

    void sendCmd(String cmd, String... args) {
        StringBuilder b = new StringBuilder();
        b.append("{\"id\":").append(nextId())
         .append(",\"cmd\":").append(Json.quote(cmd))
         .append(",\"args\":[");
        for (int i = 0; i < args.length; i++) {
            if (i > 0) b.append(',');
            b.append(Json.quote(args[i]));
        }
        b.append("],\"token\":").append(Json.quote(token)).append('}');
        send(b.toString());
    }

    void sendRaw(String commandLine) {
        String[] parts = commandLine.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) return;
        String[] args = Arrays.copyOfRange(parts, 1, parts.length);
        sendCmd(parts[0], args);
    }

    // ---------------------------------------------------------------- cycle

    private void connectionLoop() {
        while (running) {
            try {
                if (open()) {
                    connected = true;
                    backoff = 1000;
                    lastPong = System.currentTimeMillis();
                    listener.onState("connected", host + ":" + port);
                    readLoop();               // блокируемся здесь
                }
            } catch (Exception e) {
                if (running) listener.onState("error", String.valueOf(e.getMessage()));
            } finally {
                connected = false;
                closeSocket();
                listener.onState("disconnected", "переподключение через " + (backoff / 1000) + "с");
            }
            if (!running) break;
            try { Thread.sleep(backoff); } catch (InterruptedException ignored) { }
            backoff = Math.min(backoff * 2, 30000);   // 1,2,4,8..30 сек
        }
    }

    private boolean open() throws Exception {
        Socket s = new Socket();
        s.setTcpNoDelay(true);
        s.setSoTimeout(15000);
        s.connect(new InetSocketAddress(host, port), 5000);
        byte[] key = new byte[16];
        random.nextBytes(key);
        String b64 = Base64.getEncoder().encodeToString(key);
        String req = "GET /?token=" + URLEncoder.encode(token, "UTF-8") + " HTTP/1.1\r\n"
                + "Host: " + host + ":" + port + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + b64 + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n\r\n";
        OutputStream os = s.getOutputStream();
        os.write(req.getBytes(StandardCharsets.US_ASCII));
        os.flush();

        InputStream is = s.getInputStream();
        StringBuilder head = new StringBuilder();
        while (!head.toString().endsWith("\r\n\r\n")) {
            int c = is.read();
            if (c < 0) throw new EOFException("handshake closed");
            head.append((char) c);
            if (head.length() > 8192) throw new IOException("handshake too long");
        }
        if (!head.toString().startsWith("HTTP/1.1 101") && !head.toString().startsWith("HTTP/1.0 101"))
            throw new IOException("handshake failed: " + head.toString().split("\r\n")[0]);

        socket = s;
        output = os;
        return true;
    }

    private void readLoop() throws Exception {
        InputStream in = socket.getInputStream();
        StringBuilder fragment = new StringBuilder();
        while (running && socket != null) {
            int b1 = in.read();
            if (b1 < 0) throw new EOFException("closed");
            int b2 = in.read();
            if (b2 < 0) throw new EOFException("closed");
            boolean fin = (b1 & 0x80) != 0;
            int opcode = b1 & 0x0F;
            boolean masked = (b2 & 0x80) != 0;
            long len = b2 & 0x7F;
            if (len == 126) len = readUInt16(in);
            else if (len == 127) len = readUInt64(in);
            if (len > 8 * 1024 * 1024) throw new IOException("frame too large: " + len);
            byte[] mask = masked ? readFully(in, 4) : null;
            byte[] payload = readFully(in, (int) len);
            if (masked) for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i % 4];

            if (opcode == 0x8) throw new EOFException("close frame");
            if (opcode == 0x9) { sendFrame(0xA, payload); continue; }  // pong
            if (opcode == 0xA) { lastPong = System.currentTimeMillis(); continue; }
            if (opcode == 0x0) {
                fragment.append(new String(payload, StandardCharsets.UTF_8));
            } else if (opcode == 0x1 || opcode == 0x2) {
                fragment.setLength(0);
                fragment.append(new String(payload, StandardCharsets.UTF_8));
            } else continue;

            if (fin && fragment.length() > 0) {
                String text = fragment.toString();
                fragment.setLength(0);
                handleMessage(text);
            }
        }
    }

    private void handleMessage(String text) {
        try {
            Map<String, Object> m = Json.parseObject(text);
            String event = Json.str(m.get("event"));
            if (event.equals("ping")) {
                Map<String, Object> pong = new LinkedHashMap<>();
                pong.put("event", "pong");
                pong.put("ts", m.get("ts"));
                StringBuilder b = new StringBuilder("{\"event\":\"pong\",\"ts\":");
                b.append(m.get("ts")).append("}");
                send(b.toString());
                return;
            }
            if (event.equals("pong")) {
                Object ts = m.get("ts");
                if (ts instanceof Number)
                    listener.onLatency(System.currentTimeMillis() - ((Number) ts).longValue());
                return;
            }
        } catch (Exception ignored) { }
        listener.onMessage(text);
    }

    private void senderLoop() {
        while (running) {
            String msg;
            try {
                msg = outQueue.poll(250, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                continue;
            }
            if (msg == null) continue;
            try {
                sendFrame(0x1, msg.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                closeSocket();
                connected = false;
            }
        }
    }

    private void heartbeatLoop() {
        while (running) {
            try { Thread.sleep(2000); } catch (InterruptedException ignored) { }
            if (!connected) continue;
            send("{\"event\":\"ping\",\"ts\":" + System.currentTimeMillis() + "}");
            if (lastPong > 0 && System.currentTimeMillis() - lastPong > 12000) {
                closeSocket();   // считаем соединение мёртвым и переподключаемся
            }
        }
    }

    // ---------------------------------------------------------------- frames

    private void sendFrame(int opcode, byte[] payload) throws IOException {
        OutputStream os = output;
        if (os == null) throw new IOException("not connected");
        synchronized (writeLock) {
            int n = payload.length;
            os.write(0x80 | opcode);          // FIN + opcode
            if (n < 126) {
                os.write(0x80 | n);           // MASK + длина
            } else if (n <= 65535) {
                os.write(0x80 | 126);
                os.write((n >>> 8) & 0xFF);
                os.write(n & 0xFF);
            } else {
                os.write(0x80 | 127);
                for (int shift = 56; shift >= 0; shift -= 8)
                    os.write((int) (((long) n >>> shift) & 0xFF));
            }
            // маскируем payload на месте — он уже свежая копия от getBytes,
            // отдельный masked[] не нужен. maskBuf общий, но sendFrame
            // всегда вызывается под writeLock.
            random.nextBytes(maskBuf);
            os.write(maskBuf);
            for (int i = 0; i < n; i++) payload[i] ^= maskBuf[i & 3];
            os.write(payload);
            os.flush();
        }
    }

    private static int readUInt16(InputStream in) throws IOException {
        byte[] b = readFully(in, 2);
        return ((b[0] & 0xFF) << 8) | (b[1] & 0xFF);
    }

    private static long readUInt64(InputStream in) throws IOException {
        byte[] b = readFully(in, 8);
        long v = 0;
        for (byte x : b) v = (v << 8) | (x & 0xFF);
        return v;
    }

    private static byte[] readFully(InputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) throw new EOFException("closed");
            off += r;
        }
        return b;
    }

    private void closeSocket() {
        Socket s = socket;
        socket = null;
        output = null;
        if (s != null) try { s.close(); } catch (Exception ignored) { }
    }
}
