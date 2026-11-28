package local.e36dash;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.usb.*;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.hoho.android.usbserial.driver.*;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public final class Dashboard extends Activity implements LocationListener {
    private static final String USB_PERMISSION = "local.e36dash.USB_PERMISSION";
    private static final int AMBER = 0xffffb332, WHITE = 0xfff4f5f6, MUTED = 0xff9ba0a6;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean faultRequest = new AtomicBoolean();
    private final int[] channels = {-1, -1, -1, -1, -1, -1, -1, -1};
    private static final int[][] RAM = {{0, 0xd0}, {0, 0xc0}, {0x18, 0x80}};
    private final java.util.ArrayDeque<String> capture = new java.util.ArrayDeque<>();
    private int skin;
    private boolean demo = true, visible;
    private volatile int session;
    private Thread worker;
    private long gpsTime;
    private double speed;
    private String status = "Демонстрационные данные";
    private Panel panel;
    private Button mode, check;
    private LocationManager gps;

    private SensorManager sensors;
    private Sensor motionSensor;
    private long motionTime;
    private final float[] gravity = new float[3];
    private double accelerationG, lateralG, longitudinalG;
    private final SensorEventListener motionListener = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent event) {
            if (demo || !visible) return;
            boolean accelerometer = event.sensor.getType() == Sensor.TYPE_ACCELEROMETER;
            long previous = motionTime;
            double dt = Math.max(0, (event.timestamp - previous) / 1e9);
            double retain = previous == 0 ? 0 : Math.exp(-dt / 0.8);
            double squared = 0;
            float lateral = 0;
            float longitudinal = 0;
            boolean reverse = getWindowManager().getDefaultDisplay().getRotation() == Surface.ROTATION_270;
            for (int i = 0; i < 3; i++) {
                float value = event.values[i];
                if (accelerometer) {
                    gravity[i] = (float)(retain * gravity[i] + (1 - retain) * value);
                    value -= gravity[i];
                }
                squared += value * value;
                if (i == 1) lateral = reverse ? -value : value;
                if (i == 2) longitudinal = -value;
            }
            double g = Math.sqrt(squared) / SensorManager.GRAVITY_EARTH;
            double smooth = previous == 0 ? 0 : Math.exp(-dt / 0.15);
            accelerationG = smooth * accelerationG + (1 - smooth) * g;
            lateralG = smooth * lateralG + (1 - smooth) * lateral / SensorManager.GRAVITY_EARTH;
            longitudinalG = smooth * longitudinalG + (1 - smooth) * longitudinal / SensorManager.GRAVITY_EARTH;
            motionTime = event.timestamp;
        }

        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    };

    private void startMotion() {
        if (motionSensor != null) {
            sensors.registerListener(motionListener, motionSensor, SensorManager.SENSOR_DELAY_GAME);
        }
    }

    private void stopMotion() {
        sensors.unregisterListener(motionListener);
        motionTime = 0;
    }

    private final Runnable redraw = new Runnable() {
        @Override public void run() {
            panel.invalidate();
            ui.postDelayed(this, 150);
        }
    };

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!visible || demo) return;
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) connect();
            else updateStatus("Нет разрешения на USB");
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        obd2 = getPackageName().endsWith(".obd2");
        try {
            buildLabel = "v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException error) {
            buildLabel = "Версия неизвестна";
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        gps = getSystemService(LocationManager.class);
        sensors = getSystemService(SensorManager.class);
        motionSensor = sensors.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION);
        if (motionSensor == null) motionSensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        skin = getPreferences(0).getInt("skin", 0);
        if (!obd2) registerReceiver(usbReceiver, new IntentFilter(USB_PERMISSION));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff101216);
        LinearLayout bar = new LinearLayout(this);
        mode = button(bar, "Демо", v -> changeMode());
        button(bar, "Дизайн", v -> chooseSkin());
        check = button(bar, "CHECK ENGINE", v -> readFaults());
        check.setCompoundDrawablesWithIntrinsicBounds(new EngineIcon(), null, null, null);
        check.setText("CHECK ENGINE");
        button(bar, obd2 ? "Выбрать ELM327" : "Подключить KKL", v -> {
            if (obd2) chooseElm();
            else if (!demo) connect();
            else updateStatus("Переключись в режим «Авто» для подключения KKL");
        });
        button(bar, "Экспорт CSV", v -> exportCapture());
        root.addView(bar);
        panel = new Panel();
        root.addView(panel, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private Button button(LinearLayout bar, String text, View.OnClickListener action) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(11);
        button.setTextColor(WHITE);
        button.setBackground(new android.graphics.drawable.ColorDrawable(0xff17191c));
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(8, 0, 8, 0);
        button.setOnClickListener(action);
        bar.addView(button, new LinearLayout.LayoutParams(0, Math.round(32 * getResources().getDisplayMetrics().density), 1));
        return button;
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        ui.post(redraw);
        if (!demo) {
            startGps(false);
            startMotion();
            connect();
        }
    }

    @Override protected void onPause() {
        visible = false;
        ui.removeCallbacks(redraw);
        stopMotion();
        gps.removeUpdates(this);
        gpsTime = 0;
        stopUsb();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (!obd2) unregisterReceiver(usbReceiver);
        super.onDestroy();
    }

    private void changeMode() {
        demo = !demo;
        mode.setText(demo ? "Демо" : "Авто");
        if (demo) {
            stopMotion();
            gps.removeUpdates(this);
            gpsTime = 0;
            stopUsb();
            updateStatus("Демонстрационные данные");
        } else {
            startGps(true);
            startMotion();
            connect();
        }
    }

    private void chooseSkin() {
        String[] designs = {"Спорт", "Классика", "Ночь", "OEM+", "Ралли", "Телеметрия"};
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Вид приборки")
                .setView(grid).setNegativeButton("Закрыть", null).create();
        for (int row = 0; row < 2; row++) {
            LinearLayout line = new LinearLayout(this);
            grid.addView(line);
            for (int column = 0; column < 3; column++) {
                int index = row * 3 + column;
                Button option = new Button(this);
                option.setText(designs[index]);
                option.setTextColor(index == skin ? AMBER : WHITE);
                option.setOnClickListener(v -> {
                    skin = index;
                    getPreferences(0).edit().putInt("skin", skin).apply();
                    panel.invalidate();
                    dialog.dismiss();
                });
                line.addView(option, new LinearLayout.LayoutParams(0, -2, 1));
            }
        }
        dialog.show();
    }

    private void startGps(boolean ask) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            if (ask) requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 2);
            return;
        }
        gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500, 0, this);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (!demo && visible) startGps(false);
    }

    @Override public void onLocationChanged(Location location) {
        gpsTime = location.hasSpeed() ? location.getElapsedRealtimeNanos() / 1_000_000 : 0;
        speed = location.getSpeed() * 3.6;
    }
    @Override public void onProviderDisabled(String provider) { gpsTime = 0; }
    @Override public void onProviderEnabled(String provider) {}
    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}

    private boolean obd2;
    private String buildLabel;
    private volatile BluetoothSocket elmSocket;
    private final double[] obdValues = new double[256];
    private final long[] obdTimes = new long[256];
    private static final java.util.UUID SPP =
            java.util.UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");

    private BluetoothAdapter bluetooth() {
        android.bluetooth.BluetoothManager manager =
                getSystemService(android.bluetooth.BluetoothManager.class);
        return manager == null ? null : manager.getAdapter();
    }

    private void chooseElm() {
        BluetoothAdapter adapter = bluetooth();
        if (adapter == null || !adapter.isEnabled()) {
            updateStatus("Включи Bluetooth");
            return;
        }
        List<BluetoothDevice> paired = new java.util.ArrayList<>(adapter.getBondedDevices());
        if (paired.isEmpty()) {
            updateStatus("Сначала сопряги ELM327 в настройках Bluetooth");
            return;
        }
        String[] labels = new String[paired.size()];
        for (int i = 0; i < labels.length; i++) {
            BluetoothDevice device = paired.get(i);
            labels[i] = device.getName() + " · " + device.getAddress();
        }
        new AlertDialog.Builder(this).setTitle("Сопряжённые Bluetooth-устройства")
                .setItems(labels, (dialog, index) -> {
                    stopUsb();
                    getPreferences(0).edit().putString("elm", paired.get(index).getAddress()).apply();
                    if (demo) changeMode();
                    else connect();
                }).setNegativeButton("Отмена", null).show();
    }

    private void connectElm() {
        BluetoothAdapter adapter = bluetooth();
        if (adapter == null || !adapter.isEnabled()) {
            updateStatus("Включи Bluetooth");
            return;
        }
        String address = getPreferences(0).getString("elm", "");
        for (BluetoothDevice device : adapter.getBondedDevices()) {
            if (!device.getAddress().equals(address)) continue;
            int token = ++session;
            updateStatus("Подключение · ELM327");
            worker = new Thread(() -> pollElm(device, token), "ELM327");
            worker.start();
            return;
        }
        updateStatus("Выбери сопряжённый адаптер ELM327");
    }

    private void pollElm(BluetoothDevice device, int token) {
        int[] pids = {0x0c, 0x0d, 0x0c, 5, 0x0d, 0x11, 0x0c, 0x14, 0x0d, 0x2f};
        try (BluetoothSocket socket = device.createRfcommSocketToServiceRecord(SPP)) {
            elmSocket = socket;
            if (session != token) return;
            Runnable timeout = () -> {
                try { socket.close(); } catch (IOException ignored) {}
            };
            ui.postDelayed(timeout, 12000);
            try { socket.connect(); } finally { ui.removeCallbacks(timeout); }
            Elm327 elm = new Elm327(socket);
            elm.initialize();
            publish(token, () -> updateStatus("ЭБУ на связи · OBD2"));
            while (session == token && !Thread.currentThread().isInterrupted()) {
                boolean requested = false;
                for (int pid : pids) {
                    if (session != token || Thread.currentThread().isInterrupted()) return;
                    if (faultRequest.getAndSet(false)) {
                        String faults = elm.faults();
                        publish(token, () -> {
                            updateStatus("ЭБУ на связи · OBD2");
                            showFaults(faults);
                        });
                    }
                    if (!elm.supports(pid)) continue;
                    requested = true;
                    int[] bytes = elm.pid(pid, pid == 0x0c || pid == 0x14 ? 2 : 1);
                    long time = SystemClock.elapsedRealtime();
                    publish(token, () -> {
                        if (bytes == null) {
                            obdTimes[pid] = 0;
                            return;
                        }
                        int a = bytes[0];
                        obdValues[pid] = pid == 0x0c ? (256 * a + bytes[1]) / 4.0
                                : pid == 5 ? a - 40 : pid == 0x14 ? a / 200.0
                                : pid == 0x0d ? a : a * 100.0 / 255;
                        obdTimes[pid] = time;
                        int[] frame = new int[bytes.length + 1];
                        System.arraycopy(bytes, 0, frame, 1, bytes.length);
                        recordFrame(time, String.format(Locale.ROOT, "01 %02X", pid), frame);
                    });
                }
                if (!requested) Thread.sleep(250);
            }
        } catch (IOException | RuntimeException error) {
            publish(token, () -> {
                java.util.Arrays.fill(obdTimes, 0);
                faultRequest.set(false);
                updateStatus("ELM327 · " + error.getMessage());
            });
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            elmSocket = null;
            ui.post(() -> {
                worker = null;
                if (session != token && visible && !demo) connect();
            });
        }
    }

    private boolean obdFresh(int pid) {
        return obd2 && obdTimes[pid] != 0
                && SystemClock.elapsedRealtime() - obdTimes[pid] < 10000;
    }

    private String obdMetric(int pid, String format) {
        return obdFresh(pid) ? String.format(Locale.FRANCE, format, obdValues[pid]) : "—";
    }

    private void connect() {
        if (demo || !visible || (worker != null && worker.isAlive())) return;
        if (obd2) {
            connectElm();
            return;
        }
        UsbManager usb = getSystemService(UsbManager.class);
        List<UsbSerialDriver> drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usb);
        if (drivers.isEmpty()) {
            updateStatus("Подключи VAG KKL через USB OTG");
            return;
        }
        if (drivers.size() != 1) {
            updateStatus("Оставь подключённым только адаптер KKL");
            return;
        }
        UsbSerialDriver driver = drivers.get(0);
        if (!usb.hasPermission(driver.getDevice())) {
            Intent intent = new Intent(USB_PERMISSION).setPackage(getPackageName());
            usb.requestPermission(driver.getDevice(), PendingIntent.getBroadcast(this, 0, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT));
            updateStatus("Подтверди доступ к USB");
            return;
        }
        int token = ++session;
        updateStatus("Пробуждение ЭБУ · KW71");
        worker = new Thread(() -> poll(usb, driver, token), "KW71");
        worker.start();
    }

    private void stopUsb() {
        ++session;
        BluetoothSocket socket = elmSocket;
        if (socket != null) {
            try { socket.close(); } catch (IOException ignored) {}
        }
        java.util.Arrays.fill(obdTimes, 0);
        faultRequest.set(false);
        if (worker != null) worker.interrupt();
        java.util.Arrays.fill(channels, -1);
    }

    private void poll(UsbManager usb, UsbSerialDriver driver, int token) {
        UsbSerialPort port = driver.getPorts().get(0);
        UsbDeviceConnection connection = null;
        try {
            connection = usb.openDevice(driver.getDevice());
            if (connection == null) throw new IOException("Не удалось открыть USB");
            try {
                port.open(connection);
                port.setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
                Kw71 link = new Kw71(port);
                link.connect();
                publish(token, () -> updateStatus("ЭБУ на связи · KW71"));
                int channel = 0;
                while (session == token && !Thread.currentThread().isInterrupted()) {
                    if (faultRequest.getAndSet(false)) {
                        List<int[]> blocks = link.exchange(7);
                        publish(token, () -> showFaults(formatFaults(blocks)));
                    }
                    int index = channel;
                    boolean adc = index < channels.length;
                    int[] address = adc ? null : RAM[index - channels.length];
                    List<int[]> blocks = adc ? link.exchange(8, index)
                            : link.exchange(1, 16, address[0], address[1]);
                    String command = adc ? String.format(Locale.ROOT, "08 %02X", index)
                            : String.format(Locale.ROOT, "01 10 %02X %02X", address[0], address[1]);
                    int[] block = blocks.isEmpty() ? new int[0] : blocks.get(0);
                    int reading = block.length == 3 ? (block[1] << 8) | block[2] : -1;
                    long timestamp = SystemClock.elapsedRealtime();
                    publish(token, () -> {
                        if (adc) channels[index] = reading;
                        if (block.length > 1) recordFrame(timestamp, command, block);
                    });
                    channel = (channel + 1) % (channels.length + RAM.length);
                    Thread.sleep(50);
                }
            } finally {
                if (port.isOpen()) port.close();
            }
        } catch (IOException | RuntimeException error) {
            publish(token, () -> {
                java.util.Arrays.fill(channels, -1);
                faultRequest.set(false);
                String detail = error.getMessage();
                if (error instanceof UnsupportedOperationException) {
                    detail = "USB-адаптер не поддерживает операцию KW71";
                }
                updateStatus("Связь прервана · " + detail);
            });
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            if (connection != null) connection.close();
            ui.post(() -> {
                if (worker != null && session == token) worker = null;
                else if (session != token && visible && !demo) connect();
            });
        }
    }

    private void recordFrame(long timestamp, String command, int[] block) {
        StringBuilder hex = new StringBuilder();
        for (int i = 1; i < block.length; i++) {
            if (i > 1) hex.append(' ');
            hex.append(String.format(Locale.ROOT, "%02X", block[i]));
        }
        if (capture.size() >= 10000) capture.removeFirst();
        capture.addLast(timestamp + "," + command + "," + hex);
    }

    private String pendingCsv;

    private void exportCapture() {
        if (capture.isEmpty()) {
            updateStatus("Нет записанных ответов ЭБУ");
            return;
        }
        pendingCsv = "elapsed_ms,command_hex,bytes_hex\n" + String.join("\n", capture) + "\n";
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv")
                .putExtra(Intent.EXTRA_TITLE, obd2 ? "edash-obd2.csv" : "e36-kw71.csv");
        startActivityForResult(save, 3);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 3 || pendingCsv == null) return;
        String csv = pendingCsv;
        pendingCsv = null;
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        try (java.io.OutputStream out = getContentResolver().openOutputStream(data.getData())) {
            if (out == null) throw new IOException("Файл недоступен");
            out.write(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Toast.makeText(this, "CSV сохранён", Toast.LENGTH_SHORT).show();
        } catch (IOException | SecurityException error) {
            Toast.makeText(this, "Ошибка сохранения CSV", Toast.LENGTH_LONG).show();
        }
    }

    private void publish(int token, Runnable change) {
        ui.post(() -> {
            if (session == token && visible && !demo) change.run();
        });
    }

    private void updateStatus(String message) {
        status = message;
        if (panel != null) panel.invalidate();
    }

    private void readFaults() {
        if (demo) showFaults(obd2 ? "Демо · P0300 — Случайные или множественные пропуски зажигания"
                : "Демо · 0x29 — " + FaultDescriptions.name(0x29));
        else if (worker != null && worker.isAlive()) {
            faultRequest.set(true);
            updateStatus(obd2 ? "Запрос ошибок · OBD2" : "Запрос ошибок · KW71");
        } else showFaults(obd2 ? "Подключи ELM327 и дождись связи с ЭБУ." : "Подключи KKL и дождись связи с ЭБУ.");
    }

    private void showFaults(String message) {
        new AlertDialog.Builder(this).setTitle("Ошибки ЭБУ")
                .setMessage(message).setPositiveButton("Закрыть", null).show();
    }

    private String formatFaults(List<int[]> blocks) {
        java.util.ArrayList<Integer> bytes = new java.util.ArrayList<>();
        int commonSize = 0;
        int count = 0;
        for (int[] block : blocks) {
            if (block[0] != 0xfc || block.length <= 1) continue;
            int size = block.length - 1;
            commonSize = count == 0 || commonSize == size ? size : -1;
            count++;
            for (int i = 1; i < block.length; i++) bytes.add(block[i]);
        }
        updateStatus("ЭБУ на связи · KW71");
        if (!blocks.isEmpty() && bytes.isEmpty()) return "Неподдерживаемый ответ ЭБУ на запрос ошибок.";
        boolean sentinelOnly = true;
        for (int value : bytes) {
            if (value != 0 && value != 0xff) sentinelOnly = false;
        }
        if (sentinelOnly) return "ЭБУ не вернул записей об ошибках.";
        int entrySize = 0;
        if (count > 1 && commonSize >= 2 && commonSize <= 6) entrySize = commonSize;
        else {
            for (int candidate : new int[]{4, 5, 3}) {
                if (bytes.size() % candidate == 0) {
                    entrySize = candidate;
                    break;
                }
            }
        }
        StringBuilder output = new StringBuilder();
        if (entrySize == 0) {
            output.append("Формат ответа не распознан. Байты (HEX)\n");
            for (int value : bytes) output.append(String.format(Locale.ROOT, "%02X ", value));
            return output.toString();
        }
        output.append("Расшифровка по справочнику M3.1. Часть описаний для Bosch 402 предварительная.\n");
        for (int i = 0; i < bytes.size(); i += entrySize) {
            int code = bytes.get(i);
            output.append(String.format(Locale.ROOT, "\n0x%02X — %s\n",
                    code, FaultDescriptions.name(code)));
            for (int j = i; j < i + entrySize; j++) {
                output.append(String.format(Locale.ROOT, "%02X ", bytes.get(j)));
            }
            output.append('\n');
        }
        return output.toString();
    }

    private static final class EngineIcon extends android.graphics.drawable.Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override public int getIntrinsicWidth() { return 24; }
        @Override public int getIntrinsicHeight() { return 20; }
        @Override public void draw(Canvas c) {
            c.save();
            c.translate(getBounds().left, getBounds().top);
            c.scale(getBounds().width() / 24f, getBounds().height() / 20f);
            paint.setColor(AMBER);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f);
            Path p = new Path();
            p.moveTo(5, 7); p.lineTo(8, 7); p.lineTo(10, 5); p.lineTo(16, 5);
            p.lineTo(19, 8); p.lineTo(22, 8); p.lineTo(22, 15); p.lineTo(9, 15);
            p.lineTo(5, 11); p.close();
            c.drawPath(p, paint);
            c.drawLine(2, 6, 2, 13, paint);
            c.drawLine(2, 9, 5, 9, paint);
            c.drawLine(10, 2, 16, 2, paint);
            c.drawLine(13, 2, 13, 5, paint);
            c.restore();
        }
        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private final class Panel extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Panel() { super(Dashboard.this); }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float scale = Math.min(getWidth() / 840f, getHeight() / 320f);
            c.save();
            c.translate((getWidth() - 840 * scale) / 2, (getHeight() - 320 * scale) / 2);
            c.scale(scale, scale);
            double wave = Math.sin(SystemClock.elapsedRealtime() / 1700.0);
            int rpm = demo ? (int)(2450 + 1050 * wave) : obdFresh(0x0c) ? (int)obdValues[0x0c] : -1;
            String speedLabel = demo ? Integer.toString((int)(72 + 12 * wave))
                    : obdFresh(0x0d) ? Long.toString(Math.round(obdValues[0x0d]))
                    : gpsTime > 0 && SystemClock.elapsedRealtime() - gpsTime < 4000
                    ? Long.toString(Math.round(speed)) : "—";
            label(c, obd2 ? "eDash OBD2" : "E36 eDash", 82, 19, 18, WHITE);
            label(c, (demo ? "ДЕМО" : "АВТО") + "    /    " + status, 455, 19, 14, AMBER);
            p.setColor(MUTED);
            p.setTypeface(Typeface.MONOSPACE);
            p.setTextAlign(Paint.Align.RIGHT);
            p.setTextSize(9);
            c.drawText(buildLabel, 817, 17, p);
            boolean freshMotion = motionTime != 0
                    && SystemClock.elapsedRealtimeNanos() - motionTime < 1_000_000_000L;
            String g = demo ? String.format(Locale.FRANCE, "%.2f g", Math.abs(wave) * 0.62)
                    : freshMotion ? String.format(Locale.FRANCE, "%.2f g", accelerationG) : "— g";
            if (skin == 3 || skin == 5) label(c, g, 751, 314, 15, AMBER);
            else {
                int gx = skin == 1 ? 701 : skin == 4 ? 415 : 132;
                int gy = skin == 4 ? 240 : 147;
                int radius = skin == 4 ? 42 : 59;
                double phase = SystemClock.elapsedRealtime() / 1500.0;
                double horizontal = demo ? Math.sin(phase) * 0.52 : lateralG;
                double vertical = demo ? Math.cos(phase * 0.7) * 0.47 : longitudinalG;
                drawG(c, gx, gy, radius, demo || freshMotion, horizontal, vertical);
            }
            if (obd2) drawFuel(c);
            if (skin >= 3) {
                alternative(c, rpm, speedLabel, wave);
                c.restore();
                return;
            }
            if (skin == 0) {
                int lit = Math.round(Math.max(0, rpm) / 7000f * 32);
                for (int i = 0; i < 32; i++) {
                    p.setColor(i < lit ? AMBER : i >= 29 ? 0xff7e2726 : 0xff30343a);
                    float x = 24 + 25 * i;
                    Path segment = new Path();
                    segment.moveTo(x + 7, 34);
                    segment.lineTo(x + 25, 34);
                    segment.lineTo(x + 18, 54);
                    segment.lineTo(x, 54);
                    segment.close();
                    c.drawPath(segment, p);
                }
                for (int i = 0; i <= 7; i++) label(c, "" + i, 26 + i * 112, 72, 12, MUTED);
            } else if (skin == 1) {
                RectF dial = new RectF(35, 63, 205, 233);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(9);
                p.setColor(0xff30343a);
                c.drawArc(dial, 145, 250, false, p);
                p.setColor(AMBER);
                c.drawArc(dial, 145, 250 * Math.max(0, rpm) / 7000f, false, p);
                p.setStyle(Paint.Style.FILL);
                label(c, rpm < 0 ? "—" : "" + rpm, 120, 151, 36, AMBER);
                label(c, "об/мин", 120, 171, 14, MUTED);
            }
            int ink = skin == 0 ? WHITE : AMBER;
            label(c, speedLabel, 420, 188, skin == 2 ? 146 : skin == 0 ? 133 : 115, ink);
            label(c, speedUnit(speedLabel), 420, 219, 19, MUTED);
            if (skin != 1) {
                label(c, rpm < 0 ? "—" : "" + rpm, 705, 153, 42, ink);
                label(c, "об/мин", 705, 176, 16, MUTED);
            }
            if (skin == 0) {
                p.setColor(AMBER);
                p.setStrokeWidth(1.5f);
                c.drawLine(24, 231, 816, 231, p);
                p.setColor(0xff4b4e52);
                c.drawLine(280, 245, 280, 295, p);
                c.drawLine(560, 245, 560, 295, p);
            }
            metric(c, 140, "Температура ОЖ", demo ? "87 °C" : obdMetric(5, "%.0f °C"));
            metric(c, 420, "Лямбда", demo ? String.format(Locale.FRANCE, "%.2f В", 0.45 + wave * 0.14) : obdMetric(0x14, "%.2f В"));
            metric(c, 700, "Дроссель", demo ? (int)(24 + wave * 11) + " %" : obdMetric(0x11, "%.0f %%"));
            if (!demo && !obd2) {
                StringBuilder raw = new StringBuilder("АЦП  ");
                for (int i = 0; i < channels.length; i++) {
                    raw.append(i).append('=').append(channels[i] < 0 ? "—" : channels[i]).append("   ");
                }
                label(c, raw.toString(), 348, 315, 13, MUTED);
            }
            c.restore();
        }

        private void alternative(Canvas c, int rpm, String speedLabel, double wave) {
            int cyan = 0xff54e0eb;
            int ice = 0xffb4e3ff;
            int accent = skin == 3 ? AMBER : skin == 4 ? cyan : ice;
            String rpmLabel = rpm < 0 ? "—" : Integer.toString(rpm);
            String[] names = {"Температура ОЖ", "Лямбда", "Дроссель"};
            String[] values = demo ? new String[]{"87 °C",
                    String.format(Locale.FRANCE, "%.2f В", 0.45 + wave * 0.14),
                    (int)(24 + wave * 11) + " %"} : new String[]{obdMetric(5, "%.0f °C"), obdMetric(0x14, "%.2f В"), obdMetric(0x11, "%.0f %%")};
            if (skin == 3) {
                int speedValue = speedLabel.equals("—") ? -1 : Integer.parseInt(speedLabel);
                dial(c, 131, speedValue, 240, 6, speedLabel, speedUnit(speedLabel));
                dial(c, 374, rpm, 7000, 7, rpmLabel, "об/мин");
            } else {
                label(c, speedLabel, 132, 185, 116, skin == 4 ? WHITE : ice);
                label(c, speedUnit(speedLabel), 132, 218, 18, MUTED);
                int x = skin == 4 ? 265 : 270;
                int width = skin == 4 ? 300 : 530;
                label(c, rpmLabel + " об/мин", x + width / 2, skin == 4 ? 118 : 54,
                        skin == 4 ? 42 : 24, accent);
                float segment = width / 28f;
                int lit = Math.min(28, Math.round(Math.max(0, rpm) * 28f / 7000));
                int y = skin == 4 ? 141 : 67;
                for (int i = 0; i < 28; i++) {
                    p.setColor(i < lit ? accent : 0xff273139);
                    c.drawRect(x + i * segment, y, x + (i + 1) * segment - 2, y + 15, p);
                }
                if (skin == 4) {
                    for (int i = 0; i <= 7; i++) {
                        label(c, Integer.toString(i), x + i * width / 7f, y + 33, 14, MUTED);
                    }
                }
            }
            for (int row = 0; row < names.length; row++) {
                int y = 98 + row * 69;
                int left = skin == 5 ? 274 : skin == 4 ? 592 : 515;
                int right = skin == 5 ? 485 : 811;
                p.setColor(0xff313b43);
                c.drawRect(left, y + 29, right, y + 30, p);
                label(c, names[row], left + (skin == 4 ? 57 : 65), y, 15, MUTED);
                label(c, values[row], right - 52, y + 15, 27, accent);
                if (skin == 5) drawTrace(c, row, y, accent);
            }
            if (!demo && !obd2) {
                StringBuilder raw = new StringBuilder("АЦП  ");
                for (int i = 0; i < channels.length; i++) {
                    raw.append(i).append('=').append(channels[i] < 0 ? "—" : channels[i]).append("   ");
                }
                label(c, raw.toString(), 348, 311, 13, MUTED);
            }
        }

        private void dial(Canvas c, int x, int reading, int limit, int divisions,
                          String value, String unit) {
            int y = 163;
            RectF rim = new RectF(x - 105, y - 105, x + 105, y + 105);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3);
            p.setColor(0xff44474b);
            c.drawOval(rim, p);
            p.setStyle(Paint.Style.FILL);
            for (int i = 0; i <= divisions * 4; i++) {
                boolean major = i % 4 == 0;
                double angle = Math.toRadians(135 + 270d * i / (divisions * 4));
                float dx = (float)Math.cos(angle);
                float dy = (float)Math.sin(angle);
                int inner = major ? 85 : 91;
                p.setColor(i >= divisions * 4 - 3 && limit == 7000 ? 0xffff5145 : AMBER);
                p.setStrokeWidth(major ? 3 : 1);
                c.drawLine(x + dx * inner, y + dy * inner, x + dx * 98, y + dy * 98, p);
                if (major) {
                    int number = limit == 7000 ? i / 4 : i * limit / (divisions * 4);
                    label(c, Integer.toString(number), x + dx * 71, y + dy * 71 + 5, 14, AMBER);
                }
            }
            if (reading >= 0) {
                double angle = Math.toRadians(135 + 270d * Math.min(reading, limit) / limit);
                p.setColor(0xffff5347);
                p.setStrokeWidth(4);
                c.drawLine(x, y, x + 79 * (float)Math.cos(angle), y + 79 * (float)Math.sin(angle), p);
                c.drawCircle(x, y, 7, p);
            }
            label(c, value, x, y + 53, 37, AMBER);
            label(c, unit, x, y + 74, 15, MUTED);
        }

        private void drawTrace(Canvas c, int row, int y, int accent) {
            p.setColor(0xff273b4c);
            p.setStrokeWidth(1);
            for (int line = 0; line <= 6; line++) {
                int x = 506 + line * 49;
                c.drawLine(x, y - 5, x, y + 29, p);
            }
            if (!demo) {
                label(c, "Нет данных", 655, y + 15, 14, MUTED);
                return;
            }
            Path trace = new Path();
            for (int i = 0; i <= 60; i++) {
                double t = SystemClock.elapsedRealtime() / 1000.0 - (60 - i) / 7.0;
                double sample = row == 0 ? Math.sin(t * 0.5) * 5
                        : row == 1 ? Math.sin(t * 3) * 11 : Math.sin(t * 0.7) * 9;
                float x = 506 + i * 4.9f;
                float point = y + 12 - (float)sample;
                if (i == 0) trace.moveTo(x, point);
                else trace.lineTo(x, point);
            }
            p.setColor(accent);
            p.setStrokeWidth(2);
            p.setStyle(Paint.Style.STROKE);
            c.drawPath(trace, p);
            p.setStyle(Paint.Style.FILL);
        }

        private String speedUnit(String value) {
            if (obdFresh(0x0d) || (obd2 && demo)) return "км/ч · OBD2";
            return value.equals("—") ? "GPS · нет скорости" : "км/ч · GPS";
        }

        private void drawFuel(Canvas c) {
            double fuel = demo ? 62 : obdFresh(0x2f) ? obdValues[0x2f] : -1;
            p.setColor(0xff33373b);
            c.drawRect(34, 302, 200, 306, p);
            if (fuel >= 0) {
                p.setColor(AMBER);
                c.drawRect(34, 302, 34 + (float)(fuel * 1.66), 306, p);
            }
            label(c, fuel < 0 ? "Топливо · нет данных"
                    : String.format(Locale.ROOT, "Топливо · %.0f %%", fuel), 117, 319, 13, AMBER);
        }

        private void drawG(Canvas c, int x, int y, int radius, boolean active,
                           double horizontal, double vertical) {
            int accent = skin == 4 ? 0xff54e0eb : AMBER;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1);
            p.setColor(0xff55534e);
            for (int ring = 1; ring <= 4; ring++) {
                c.drawCircle(x, y, radius * ring / 4f, p);
            }
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xff78756c);
            c.drawLine(x - radius - 3, y, x + radius + 3, y, p);
            c.drawLine(x, y - radius - 3, x, y + radius + 3, p);
            label(c, "G", x, y - radius - 7, 13, MUTED);
            if (active) {
                double magnitude = Math.hypot(horizontal, vertical);
                double scale = radius / Math.max(1.0, magnitude);
                p.setColor(accent);
                c.drawCircle(x + (float)(horizontal * scale), y - (float)(vertical * scale), 5, p);
                label(c, String.format(Locale.FRANCE, "%.2f g", magnitude),
                        x, y + radius + 18, 15, accent);
            } else {
                label(c, "— g", x, y + radius + 18, 15, MUTED);
            }
        }

        private void metric(Canvas c, int x, String caption, String value) {
            label(c, caption, x, 251, 16, MUTED);
            label(c, value, x, 294, 38, skin == 0 ? WHITE : AMBER);
        }

        private void label(Canvas c, String value, float x, float y, float size, int color) {
            p.setColor(color);
            p.setTypeface(Typeface.create("sans-serif-condensed",
                    skin == 0 && size >= 38 ? Typeface.BOLD_ITALIC : Typeface.BOLD));
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(size);
            c.drawText(value, x, y, p);
        }
    }
}
