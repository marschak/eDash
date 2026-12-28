package local.e36dash;

import com.hoho.android.usbserial.driver.UsbSerialPort;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

final class Kw71 {
    static final class Rejected extends IOException {
        Rejected() { super("ЭБУ отклонил запрос"); }
    }
    private static final int ACK = 9;
    private final UsbSerialPort port;
    private final ArrayDeque<Integer> input = new ArrayDeque<>();
    private int counter;

    private final java.util.function.Consumer<String> trace;
    Kw71(UsbSerialPort port, java.util.function.Consumer<String> trace) {
        this.port = port;
        this.trace = trace;
    }

    void connect() throws IOException, InterruptedException {
        input.clear();
        trace.accept("WAKE 10");
        port.setBreak(false);
        Thread.sleep(300);
        // 0x10, odd parity, stop. Only switch BREAK at edges. USB control
        // transfers take time, so schedule each edge from the same clock.
        long start = android.os.SystemClock.elapsedRealtime();
        try {
            port.setBreak(true);
            until(start + 1000);
            port.setBreak(false);
            until(start + 1200);
            port.setBreak(true);
            until(start + 1800);
        } finally {
            port.setBreak(false);
        }
        until(start + 2000);
        long deadline = start + 3500;
        StringBuilder junk = new StringBuilder();
        while (true) {
            int remaining = (int)(deadline - android.os.SystemClock.elapsedRealtime());
            int b = remaining > 0 ? read(remaining) : -1;
            if (b == 0x55) break;
            if (b < 0) throw new IOException("Нет 55 от ЭБУ" + junk);
            if (junk.length() < 36) junk.append(String.format(" %02X", b));
        }
        int firstKey = read(500);
        int key = read(500);
        if (firstKey < 0 || key < 0) throw new IOException("Нет ключей после 55");
        trace.accept(String.format("SYNC 55 %02X %02X", firstKey, key));
        Thread.sleep(30);
        writeEcho(complement(key));
        for (int i = 0; i < 16; i++) {
            int[] block = receive(i == 0);
            trace.accept(String.format("IDENT %02X", block[0]));
            if (block[0] == ACK) return;
            send(ACK);
        }
        throw new IOException("ЭБУ не завершил идентификацию");
    }

    private static void until(long target) throws InterruptedException {
        long left = target - android.os.SystemClock.elapsedRealtime();
        if (left > 0) Thread.sleep(left);
    }

    List<int[]> exchange(int title, int... payload) throws IOException {
        send(title, payload);
        List<int[]> result = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            int[] block = receive(false);
            if (block[0] == 10) throw new Rejected();
            if (block[0] == ACK) return result;
            result.add(block);
            send(ACK);
        }
        throw new IOException("Ответ KW71 не завершён");
    }

    private void send(int title, int... payload) throws IOException {
        sendAcked(payload.length + 3);
        sendAcked((counter + 1) & 255);
        writeEchoEnd(title, payload);
    }

    private void writeEchoEnd(int title, int[] payload) throws IOException {
        sendAcked(title);
        for (int value : payload) sendAcked(value);
        writeEcho(3);
    }

    private int[] receive(boolean first) throws IOException {
        int length = read(1500);
        if (first && length == 0xEF) length = read(1000);
        if (length < 0) throw new IOException("Тайм-аут начала блока");
        if (length < 3) throw new IOException("Некорректная длина блока");
        writeEcho(complement(length));
        counter = read(500);
        writeEcho(complement(counter));
        int[] result = new int[length - 2];
        for (int i = 0; i < result.length; i++) {
            result[i] = read(500);
            writeEcho(complement(result[i]));
        }
        if (read(500) != 3) throw new IOException("Некорректный конец блока");
        return result;
    }

    private int read(int timeout) throws IOException {
        if (input.isEmpty()) {
            byte[] bytes = new byte[64];
            int count = port.read(bytes, timeout);
            for (int i = 0; i < count; i++) input.addLast(bytes[i] & 255);
        }
        return input.isEmpty() ? -1 : input.removeFirst();
    }

    private void sendAcked(int value) throws IOException {
        write(value);
        int response = read(500);
        if (response == value) response = read(500);
        if (response != complement(value)) throw new IOException("Нет подтверждения байта KW71");
    }

    private void writeEcho(int value) throws IOException {
        write(value);
        int response = read(100);
        if (response >= 0 && response != value) input.addFirst(response);
    }

    private void write(int value) throws IOException {
        if (value < 0) throw new IOException("Тайм-аут KW71");
        port.write(new byte[]{(byte)value}, 500);
    }

    private static int complement(int value) throws IOException {
        if (value < 0) throw new IOException("Тайм-аут KW71");
        return value ^ 255;
    }
}
