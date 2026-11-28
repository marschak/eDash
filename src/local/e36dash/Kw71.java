package local.e36dash;

import com.hoho.android.usbserial.driver.UsbSerialPort;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

final class Kw71 {
    private static final int ACK = 9;
    private final UsbSerialPort port;
    private final ArrayDeque<Integer> input = new ArrayDeque<>();
    private int counter;

    Kw71(UsbSerialPort port) { this.port = port; }

    void connect() throws IOException, InterruptedException {
        input.clear();
        port.setBreak(false);
        Thread.sleep(300);
        int[] bits = {0, 0, 0, 0, 0, 1, 0, 0, 0, 1};
        for (int bit : bits) {
            port.setBreak(bit == 0);
            Thread.sleep(200);
        }
        // The adapter may echo wake-up bytes. Seek the ECU sync byte instead
        // of requiring a hardware purge, which CH340 does not implement.
        long deadline = android.os.SystemClock.elapsedRealtime() + 1500;
        int remaining;
        do {
            remaining = (int)(deadline - android.os.SystemClock.elapsedRealtime());
            if (remaining <= 0) throw new IOException("Нет синхронизации KW71");
        } while (read(remaining) != 0x55);
        read(500);
        int key = read(500);
        Thread.sleep(30);
        writeEcho(complement(key));
        for (int i = 0; i < 16; i++) {
            int[] block = receive(i == 0);
            if (block[0] == ACK) return;
            send(ACK);
        }
        throw new IOException("ЭБУ не завершил идентификацию");
    }

    List<int[]> exchange(int title, int... payload) throws IOException {
        send(title, payload);
        List<int[]> result = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            int[] block = receive(false);
            if (block[0] == 10) throw new IOException("ЭБУ отклонил запрос");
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
