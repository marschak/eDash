package local.e36dash;

import android.bluetooth.BluetoothSocket;
import android.os.SystemClock;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

final class Elm327 {
    private final byte[] buffer = new byte[256];
    private final InputStream input;
    private final OutputStream output;
    private boolean can;
    private final boolean[] supported = new boolean[256];

    Elm327(BluetoothSocket socket) throws IOException {
        input = socket.getInputStream();
        output = socket.getOutputStream();
    }

    void initialize() throws IOException, InterruptedException {
        command("ATZ");
        for (String setup : new String[]{"ATE0", "ATL0", "ATS0", "ATH0", "ATSP0"}) {
            if (!command(setup).contains("OK")) throw new IOException("ELM327 отклонил " + setup);
        }
        int[] bitmap = pid(0, 4);
        if (bitmap == null) throw new IOException("ЭБУ не ответил. Проверь зажигание.");
        rememberSupported(0, bitmap);
        if (supports(0x20)) {
            int[] more = pid(0x20, 4);
            if (more != null) rememberSupported(0x20, more);
        }
        if (supports(0x40)) {
            int[] more = pid(0x40, 4);
            if (more != null) rememberSupported(0x40, more);
        }
        // 0x32 times 4 ms. Adaptive timing can finish sooner.
        command("ATST32");
        String protocol = command("ATDPN").trim();
        can = protocol.matches("A?[6-9A]");
    }

    private void rememberSupported(int base, int[] bitmap) {
        for (int bit = 0; bit < 32; bit++) {
            supported[base + bit + 1] = (bitmap[bit / 8] & (0x80 >> (bit % 8))) != 0;
        }
    }

    boolean supports(int pid) {
        return supported[pid];
    }

    int[] pid(int pid, int length) throws IOException, InterruptedException {
        String request = String.format(Locale.ROOT, "01%02X", pid);
        String prefix = String.format(Locale.ROOT, "41%02X", pid);
        for (String frame : command(request).split("[\\r\\n]+")) {
            frame = frame.replaceAll("\\s", "");
            if (frame.startsWith(prefix) && frame.matches("[0-9A-F]+")
                    && frame.length() >= 4 + length * 2) {
                int[] bytes = new int[length];
                for (int i = 0; i < length; i++) bytes[i] = byteAt(frame, i + 2);
                return bytes;
            }
        }
        return null;
    }

    String faults() throws IOException, InterruptedException {
        Set<String> codes = new LinkedHashSet<>();
        boolean valid = false;
        for (String line : command("03").split("[\\r\\n]+")) {
            String frame = line.replaceAll("\\s", "");
            if (!frame.startsWith("43") || !frame.matches("(?:[0-9A-F]{2})+")) continue;
            int start = can ? 2 : 1;
            int size = frame.length() / 2;
            if (size < start) continue;
            int count = can ? byteAt(frame, 1) : (size - start) / 2;
            if (start + 2 * count > size) continue;
            valid = true;
            for (int i = 0; i < count; i++) {
                int high = byteAt(frame, start + 2 * i);
                int low = byteAt(frame, start + 2 * i + 1);
                if (high == 0 && low == 0) continue;
                String code = String.format(Locale.ROOT, "%c%02X%02X",
                        "PCBU".charAt(high >> 6), high & 63, low);
                codes.add(describe(code));
            }
        }
        if (!valid) return "Не удалось разобрать ответ на запрос ошибок.";
        return codes.isEmpty() ? "Сохранённых кодов двигателя нет." : String.join("\n", codes);
    }

    private static String describe(String code) {
        String label;
        switch (code) {
            case "P0101": label = "Сигнал расходомера вне допустимого диапазона"; break;
            case "P0171": label = "Слишком бедная смесь, банк 1"; break;
            case "P0172": label = "Слишком богатая смесь, банк 1"; break;
            case "P0300": label = "Случайные или множественные пропуски зажигания"; break;
            case "P0301": case "P0302": case "P0303": case "P0304":
            case "P0305": case "P0306": case "P0307": case "P0308":
                label = "Пропуски зажигания, цилиндр " + code.charAt(4); break;
            case "P0420": label = "Эффективность катализатора ниже порога, банк 1"; break;
            case "P0442": label = "Малая утечка системы улавливания паров топлива"; break;
            default: return code;
        }
        return code + " — " + label;
    }

    private static int byteAt(String frame, int index) {
        return Integer.parseInt(frame.substring(index * 2, index * 2 + 2), 16);
    }

    private String command(String request) throws IOException, InterruptedException {
        output.write((request + "\r").getBytes(StandardCharsets.US_ASCII));
        output.flush();
        StringBuilder response = new StringBuilder();
        long deadline = SystemClock.elapsedRealtime() + 12000;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if (input.available() == 0) {
                Thread.sleep(2);
                continue;
            }
            int count = input.read(buffer);
            if (count < 0) throw new IOException("Соединение с ELM327 закрыто");
            for (int i = 0; i < count; i++) {
                if (buffer[i] == '>') return response.toString().toUpperCase(Locale.ROOT);
                if (response.length() >= 8192) throw new IOException("Некорректный ответ ELM327");
                response.append((char)(buffer[i] & 255));
            }
        }
        throw new IOException("Нет ответа ELM327 · " + request);
    }
}
