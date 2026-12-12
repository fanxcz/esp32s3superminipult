package com.esp.pult;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

final class WebSocket {
    private static final String MAGIC = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int MAX_FRAME = 16_384;
    private final DataInputStream input;
    private final OutputStream output;
    private final SecureRandom random = new SecureRandom();

    WebSocket(Socket socket, String host, int port) throws Exception {
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(6_000);
        socket.connect(new InetSocketAddress(host, port), 4_000);
        input = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        output = socket.getOutputStream();
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        String key = Base64.getEncoder().encodeToString(nonce);
        String request = "GET / HTTP/1.1\r\nHost: " + host + ":" + port
                + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13"
                + "\r\nSec-WebSocket-Key: " + key + "\r\n\r\n";
        output.write(request.getBytes(StandardCharsets.US_ASCII));
        output.flush();
        String status = headerLine();
        if (!status.matches("HTTP/1\\.[01] 101(?: .*)?")) {
            throw new IOException(Lang.t("не удалось открыть WebSocket (","WebSocket failed (") + status + ")");
        }
        String expected = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1").digest((key + MAGIC).getBytes(StandardCharsets.US_ASCII)));
        boolean valid = false;
        boolean complete = false;
        for (int index = 0; index < 32; index++) {
            String line = headerLine();
            if (line.isEmpty()) {
                complete = true;
                break;
            }
            int delimiter = line.indexOf(':');
            if (delimiter > 0 && line.substring(0, delimiter).equalsIgnoreCase("Sec-WebSocket-Accept")) {
                valid = expected.equals(line.substring(delimiter + 1).trim());
            }
        }
        if (!valid || !complete) throw new IOException(Lang.t("некорректный ответ WebSocket","Invalid WebSocket reply"));
    }

    private String headerLine() throws IOException {
        StringBuilder result = new StringBuilder();
        while (result.length() < 2048) {
            int value = input.readUnsignedByte();
            if (value == '\n') return result.toString().trim();
            result.append((char) value);
        }
        throw new IOException(Lang.t("слишком длинный заголовок WebSocket","WebSocket header too long"));
    }

    void sendText(String text) throws IOException {
        frame(1, text.getBytes(StandardCharsets.UTF_8));
    }

    void frame(int opcode, byte[] payload) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(payload.length + 8);
        bytes.write(0x80 | opcode);
        if (payload.length < 126) {
            bytes.write(0x80 | payload.length);
        } else {
            bytes.write(0x80 | 126);
            bytes.write(payload.length >>> 8);
            bytes.write(payload.length);
        }
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        bytes.write(mask);
        for (int i = 0; i < payload.length; i++) bytes.write(payload[i] ^ mask[i % 4]);
        bytes.writeTo(output);
        output.flush();
    }

    String readText() throws IOException {
        ByteArrayOutputStream fragments = null;
        while (true) {
            int first = input.readUnsignedByte();
            int second = input.readUnsignedByte();
            int opcode = first & 15;
            boolean finalFrame = (first & 128) != 0;
            long length = second & 127;
            if (length == 126) length = input.readUnsignedShort();
            else if (length == 127) length = input.readLong();
            if ((first & 112) != 0 || (second & 128) != 0 || length < 0 || length > MAX_FRAME
                    || (opcode >= 8 && (!finalFrame || length > 125))) {
                throw new IOException(Lang.t("повреждённый кадр WebSocket","Invalid WebSocket frame"));
            }
            byte[] data = new byte[(int) length];
            input.readFully(data);
            if (opcode == 8) {
                frame(8, data);
                throw new EOFException(Lang.t("плата закрыла соединение","Board disconnected"));
            }
            if (opcode == 9) {
                frame(10, data);
                continue;
            }
            if (opcode == 10) continue;
            if (opcode == 1 && fragments == null) fragments = new ByteArrayOutputStream();
            else if (opcode != 0 || fragments == null) throw new IOException(Lang.t("неожиданный кадр WebSocket","Unexpected WebSocket frame"));
            if (fragments.size() + data.length > MAX_FRAME) throw new IOException(Lang.t("ответ платы слишком большой","Board reply too large"));
            fragments.write(data);
            if (finalFrame) return new String(fragments.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
