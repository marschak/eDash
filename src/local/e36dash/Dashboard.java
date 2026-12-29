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
    private static final int[][] RAM = BmwMap.RAM;
    private final BmwMap bmw = new BmwMap();
    private Button adapterButton;
    private List<int[]> lastFaults;
    private final java.util.ArrayDeque<String> bmwLog = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<String> elmLog = new java.util.ArrayDeque<>();
    private java.util.ArrayDeque<String> capture;
    private int skin;
    private final boolean[] shortRead={true,true};
    private final Runnable checkpoint = () -> saveCapture();

    private void saveCapture() {
        ui.removeCallbacks(checkpoint);
        if(capture!=null && !capture.isEmpty())
            getSharedPreferences("history",0).edit().putString(obd2?"elm":"bmw",String.join("\n",capture)).apply();
    }

    private void restoreCapture(String key,java.util.ArrayDeque<String> log) {
        String data=getSharedPreferences("history",0).getString(key,"");
        if(!data.isEmpty()) java.util.Collections.addAll(log,data.split("\n"));
    }

    private void appendRecord(String row) {
        if(capture.size()>=10000) capture.removeFirst();
        capture.addLast(row);
        if(!ui.hasCallbacks(checkpoint)) ui.postDelayed(checkpoint,15000);
    }
    private boolean demo = true, visible;
    private volatile int session;
    private Thread worker;
    private long gpsTime;
    private double speed;
    private String status = "Демонстрационные данные";
    private Panel panel;
    private LinearLayout root, bar;
    private Button check;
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
            if (!visible || demo || obd2) return;
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) connect();
            else updateStatus("Нет разрешения на USB");
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        restoreCapture("elm",elmLog);
        restoreCapture("bmw",bmwLog);
        obd2 = getPreferences(0).getBoolean("obd2", false);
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
        registerReceiver(usbReceiver, new IntentFilter(USB_PERMISSION));
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff101216);
        bar = new LinearLayout(this);
        button(bar, "Все параметры", v -> allMetrics());
        check = button(bar, "CHECK ENGINE", v -> readFaults());
        check.setCompoundDrawablesWithIntrinsicBounds(new EngineIcon(), null, null, null);
        check.setText("CHECK ENGINE");
        adapterButton = button(bar, "", v -> {
            if (obd2) chooseElm();
            else if (!demo) connect();
            else changeMode();
        });
        ImageButton gear=new ImageButton(this);
        gear.setImageResource(getResources().getIdentifier("ic_settings", "drawable", getPackageName()));
        gear.setColorFilter(WHITE);
        gear.setContentDescription("Настройки");
        gear.setBackgroundColor(0xff17191c);
        int size=Math.round(44*getResources().getDisplayMetrics().density);
        bar.addView(gear,new LinearLayout.LayoutParams(size,size));
        gear.setOnClickListener(v->settings());
        bmw.ratio = getPreferences(0).getBoolean("ratio", true);
        updateProtocol();
        root.addView(bar);
        panel = new Panel();
        root.addView(panel, new LinearLayout.LayoutParams(-1, 0, 1));
        panel.invalidate();
        setContentView(root);
    }

    private void settings() {
        LinearLayout rows=new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Настройки")
            .setView(rows).setPositiveButton("Закрыть",null).create();
        String[] labels={"Дизайн · "+Clusters.NAMES[skin],"Поля",
            "Протокол · "+(obd2?"OBD2":"BMW"),obd2?"Карта · только BMW":"Карта · "+bmw.title(),
            demo?"Демо → Авто":"Авто → Демо","Экспорт CSV"};
        Runnable[] actions={this::chooseSkin,this::configure,this::chooseProtocol,
            this::showMap,this::changeMode,this::exportCapture};
        for(int i=0;i<labels.length;i+=2) {
            LinearLayout row=new LinearLayout(this);
            rows.addView(row);
            for(int j=i;j<i+2;j++) {
                Runnable action=actions[j];
                Button item=button(row,labels[j],v->{dialog.dismiss();action.run();});
                item.setBackgroundResource(android.R.drawable.list_selector_background);
                if(j==3 && obd2) {
                    item.setEnabled(false);
                    item.setTextColor(MUTED);
                }
            }
        }
        dialog.show();
    }

    private void updateProtocol() {
        adapterButton.setText(obd2 ? "ELM327" : "USB KKL");
        capture = obd2 ? elmLog : bmwLog;
    }

    private void chooseProtocol() {
        new AlertDialog.Builder(this).setTitle("Протокол подключения")
                .setSingleChoiceItems(new String[]{"BMW · KW71 · USB KKL", "OBD2 · Bluetooth ELM327"},
                        obd2 ? 1 : 0, (dialog, index) -> {
                    dialog.dismiss();
                    if (obd2 == (index == 1)) return;
                    if (!demo) changeMode();
                    else stopUsb();
                    obd2 = index == 1;
                    getPreferences(0).edit().putBoolean("obd2", obd2).apply();
                    updateProtocol();
                    updateStatus("Демонстрационные данные");
                }).show();
    }

    private void showMap() {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Карта ЭБУ · экспериментально")
                .setSingleChoiceItems(new String[]{"3.1 Ratio · Bosch 402", "3.31 · DM331K20"},
                    bmw.ratio ? 0 : 1, (d, i) -> {
                        resetSamples();
                        bmw.ratio = i == 0;
                        getPreferences(0).edit().putBoolean("ratio", bmw.ratio).apply();
                        if (!demo) traceUsb(session, "MAP " + bmw.title());
                        panel.invalidate();
                    })
                .setPositiveButton("Закрыть", null).create();
        android.widget.TextView info = new android.widget.TextView(this);
        info.setPadding(48, 8, 24, 8);
        info.setTextSize(14);
        info.setTextColor(WHITE);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(info);
        dialog.setView(scroll);
        dialog.show();
        info.post(new Runnable() {
            public void run() {
                if (!visible || !dialog.isShowing()) return;
                info.setText(demo ? "Показания ЭБУ доступны в режиме Авто" :
                    bmw.summary(SystemClock.elapsedRealtime()));
                info.postDelayed(this, 300);
            }
        });
    }

    private Button button(LinearLayout bar, String text, View.OnClickListener action) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setAutoSizeTextTypeUniformWithConfiguration(8,12,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        button.setMaxLines(2);
        button.setIncludeFontPadding(false);
        button.setTextColor(WHITE);
        button.setBackground(new android.graphics.drawable.ColorDrawable(0xff17191c));
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(8, 0, 8, 0);
        button.setOnClickListener(action);
        bar.addView(button, new LinearLayout.LayoutParams(0, Math.round(44 * getResources().getDisplayMetrics().density), 1));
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
        unregisterReceiver(usbReceiver);
        super.onDestroy();
    }

    private void changeMode() {
        demo = !demo;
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

    private final String[] fields = new String[4], readings = new String[4];
    private final long[] last = new long[257];
    private final double[] periods = new double[257];
    private Elm327 detected;
    private Metrics[] catalog() {
        return obd2 ? Metrics.OBD : bmw.ratio ? Metrics.RATIO : Metrics.DME;
    }
    private String fieldKey(int slot) {
        return "field."+skin+"."+(obd2?"obd":bmw.title())+"."+slot;
    }
    private boolean available(Metrics m) {
        if (demo || !obd2 || detected == null) return true;
        return m.id==Metrics.BOOST ? detected.supports(11)&&detected.supports(51) : detected.supports(m.id);
    }
    private Metrics selected(int slot) {
        Metrics[] list=catalog();
        return list[getPreferences(0).getInt(fieldKey(slot),slot)];
    }
    private double value(Metrics m,long now) {
        if (demo) {
            double wave=Math.sin(now/1700.0);
            if (m==catalog()[4]) return (int)(2450+1050*wave);
            if (m==catalog()[5]) return (int)(72+12*wave);
            return m.sample;
        }
        if (!obd2) {
            if(m==catalog()[4] && bmw.rpm(now)<0) return Double.NaN;
            return bmw.value(m.id,now);
        }
        if (m.id==Metrics.BOOST) return obdFresh(11)&&obdFresh(51) ?
                (obdValues[11]-obdValues[51])/100 : Double.NaN;
        return obdFresh(m.id)?obdValues[m.id]:Double.NaN;
    }
    private void configure() {
        int count=skin<Clusters.FIRST?3:4;
        String[] labels=new String[count+1];
        for(int i=0;i<count;i++) labels[i]=(i+1)+"  ·  "+selected(i).name;
        labels[count]="Сбросить настройки приборки";
        new AlertDialog.Builder(this).setTitle(Clusters.NAMES[skin]+" · поля")
            .setItems(labels,(d,slot)->{
                if(slot==count) {
                    SharedPreferences.Editor edit=getPreferences(0).edit();
                    for(int i=0;i<count;i++) edit.remove(fieldKey(i));
                    edit.apply();
                    panel.invalidate();
                    return;
                }
                List<String> options=new java.util.ArrayList<>();
                List<Integer> indices=new java.util.ArrayList<>();
                Metrics[] list=catalog();
                for(int i=0;i<list.length;i++) if(available(list[i])) {
                    options.add(list[i].name+"   "+list[i].display(value(list[i],SystemClock.elapsedRealtime())));
                    indices.add(i);
                }
                new AlertDialog.Builder(this).setTitle("Поле "+(slot+1))
                    .setItems(options.toArray(new String[0]),(dialog,index)->{
                        getPreferences(0).edit().putInt(fieldKey(slot),indices.get(index)).apply();
                        panel.invalidate();
                        configure();
                    }).show();
            }).setPositiveButton("Готово",null).show();
    }
    private void sample(int index,long now) {
        long dt=now-last[index];
        if(last[index]>0 && dt>0) periods[index]=periods[index]==0?dt:periods[index]*.7+dt*.3;
        last[index]=now;
    }
    private void allMetrics() {
        TextView list=new TextView(this);
        list.setPadding(40,12,40,18);
        list.setTextSize(17);
        list.setTextColor(WHITE);
        ScrollView scroll=new ScrollView(this);
        scroll.addView(list);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Все параметры · "+(demo?"Демо":obd2?"OBD2":bmw.title()))
            .setView(scroll).setNeutralButton("Настроить поля",(d,i)->configure())
            .setPositiveButton("Закрыть",null).show();
        list.post(new Runnable(){
            public void run(){
                if(!dialog.isShowing()) return;
                long now=SystemClock.elapsedRealtime();
                StringBuilder out=new StringBuilder();
                Metrics[] metrics=catalog();
                for(int i=0;i<metrics.length;i++){
                    int k=i==0?4:i==4?0:i;
                    Metrics m=metrics[k];
                    if(!available(m)) continue;
                    double v=value(m,now);
                    out.append(m.name).append("    ").append(m.display(v));
                    int index=obd2?(m.id==Metrics.BOOST?11:m.id):k;
                    if(!demo && !Double.isNaN(v) && periods[index]>0)
                        out.append(String.format(Locale.FRANCE,"    %.2f Гц",1000/periods[index]));
                    out.append("\n");
                }
                if(!demo && obd2 && detected==null) out.append("Ожидание данных ЭБУ\n");
                if(!demo && gpsTime>0 && now-gpsTime<4000) out.append("GPS    ").append(Math.round(speed)).append(" км/ч\n");
                list.setText(out);
                list.postDelayed(this,200);
            }
        });
    }

    private void chooseSkin() {
        new AlertDialog.Builder(this).setTitle("Вид приборки")
                .setSingleChoiceItems(Clusters.NAMES, skin, (dialog, index) -> {
                    skin = index;
                    panel.invalidate();
                    getPreferences(0).edit().putInt("skin", skin).apply();
                    panel.invalidate();
                    dialog.dismiss();
                }).setNegativeButton("Закрыть", null).show();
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
        ObdPoll poll = new ObdPoll();
        int successes=0;
        boolean retry=false;
        Thread owner = Thread.currentThread();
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
            publish(token, () -> { detected=elm; updateStatus("ЭБУ на связи · OBD2"); });
            while (session == token && !Thread.currentThread().isInterrupted()) {
                if (faultRequest.getAndSet(false)) {
                    String faults = elm.faults();
                    publish(token, () -> {
                        updateStatus("ЭБУ на связи · OBD2");
                        showFaults(faults);
                    });
                }
                int pid = poll.next(SystemClock.elapsedRealtime(), elm::supports);
                if (pid < 0) {
                    Thread.sleep(50);
                    continue;
                }
                int[] bytes = elm.pid(pid, Metrics.length(pid));
                long time = SystemClock.elapsedRealtime();
                if (bytes == null) poll.noData(pid, time);
                else if(++successes==10) publish(token,()->retries=0);
                publish(token, () -> {
                    panel.postInvalidateOnAnimation();
                    if (bytes == null) {
                        obdTimes[pid] = 0;
                        return;
                    }
                    obdValues[pid] = Metrics.decode(pid,bytes);
                    sample(pid,time);
                    obdTimes[pid] = time;
                    int[] frame = new int[bytes.length + 1];
                    System.arraycopy(bytes, 0, frame, 1, bytes.length);
                    recordFrame(time, String.format(Locale.ROOT, "01 %02X", pid), frame);
                });
            }
        } catch (IOException | RuntimeException error) {
            retry=error instanceof IOException;
            publish(token, () -> {
                resetSamples();
                java.util.Arrays.fill(obdTimes, 0);
                faultRequest.set(false);
                updateStatus("ELM327 · " + error.getMessage());
            });
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            final boolean canRetry=retry;
            elmSocket = null;
            ui.post(() -> {
                if (worker != owner) return;
                worker = null;
                if(!visible || demo) return;
                if(session!=token) { connect(); return; }
                if(canRetry && retries<2) {
                    retries++;
                    ui.postDelayed(()->{ if(session==token && visible && !demo) connect(); },2500);
                } else retries=0;
            });
        }
    }

    private boolean obdFresh(int pid) {
        return obd2 && obdTimes[pid] != 0
                && SystemClock.elapsedRealtime() - obdTimes[pid] < (pid==12?2000:10000);
    }

    private void resetSamples() {
        java.util.Arrays.fill(last,0);
        java.util.Arrays.fill(periods,0);
    }

    private int retries;

    private void traceUsb(int token, String event) {
        long time = SystemClock.elapsedRealtime();
        android.util.Log.i("E36KW71", event);
        publish(token, () -> {
            appendRecord(time + ",#KW71," + event.replace(',', ' ').replace('\n', ' '));
        });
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
            traceUsb(session, "NO DRIVER devices=" + usb.getDeviceList().size());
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
        traceUsb(token, "OPEN " + driver.getClass().getSimpleName() + " attempt=" + (1 + retries));
        updateStatus("Пробуждение ЭБУ · " + (1 + retries) + "/3");
        worker = new Thread(() -> poll(usb, driver, token), "KW71");
        worker.start();
    }

    private void stopUsb() {
        saveCapture();
        retries = 0;
        ++session;
        detected=null;
        resetSamples();
        BluetoothSocket socket = elmSocket;
        if (socket != null) {
            try { socket.close(); } catch (IOException ignored) {}
        }
        java.util.Arrays.fill(obdTimes, 0);
        faultRequest.set(false);
        if (worker != null) worker.interrupt();
        bmw.clear();
    }

    private void poll(UsbManager usb, UsbSerialDriver driver, int token) {
        UsbSerialPort port = driver.getPorts().get(0);
        Thread owner = Thread.currentThread();
        boolean retry = false;
        UsbDeviceConnection connection = null;
        try {
            connection = usb.openDevice(driver.getDevice());
            if (connection == null) throw new IOException("Не удалось открыть USB");
            try {
                port.open(connection);
                port.setParameters(9600, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE);
                if (port instanceof FtdiSerialDriver.FtdiSerialPort) {
                    try {
                        ((FtdiSerialDriver.FtdiSerialPort) port).setLatencyTimer(2);
                        traceUsb(token, "FTDI latency 2 ms");
                    } catch (IOException unsupported) {
                        traceUsb(token, "FTDI default latency");
                    }
                }
                Kw71 link = new Kw71(port, event -> traceUsb(token, event));
                link.connect();
                publish(token, () -> updateStatus("ЭБУ на связи · KW71"));
                BmwMap.PollOrder order = new BmwMap.PollOrder();
                int successful = 0;

                int total = BmwMap.PollOrder.ADC_COUNT + RAM.length;
                java.util.BitSet rejected = new java.util.BitSet(total);
                while (session == token && !Thread.currentThread().isInterrupted()) {
                    if (faultRequest.getAndSet(false)) {
                        traceUsb(token, "REQUEST 07");
                        List<int[]> blocks = link.exchange(7);
                        publish(token, () -> {
                            lastFaults = blocks;
                            showBmwFaults();
                        });
                    }
                    boolean ratio=bmw.ratio;
                    int index = order.next(ratio, rejected);
                    if (index < 0) throw new IOException("Нет доступных каналов");
                    boolean adc = index < BmwMap.PollOrder.ADC_COUNT;
                    int map=ratio?0:1;
                    boolean compact=shortRead[map] && index==(ratio?8:10);
                    int[] address = adc ? null : compact ? (ratio ? new int[]{0,0xcf,1}:new int[]{0x18,0x8b,1})
                            : RAM[index - BmwMap.PollOrder.ADC_COUNT];
                    String command = adc ? String.format(Locale.ROOT, "08 %02X", index)
                            : String.format(Locale.ROOT, "01 %02X %02X %02X", address[2], address[0], address[1]);
                    List<int[]> blocks;
                    try {
                        blocks = adc ? link.exchange(8, index)
                                : link.exchange(1, address[2], address[0], address[1]);
                    } catch (Kw71.Rejected error) {
                        if(compact) {
                            shortRead[map]=false;
                            traceUsb(token,"RPM fallback "+command);
                            continue;
                        }
                        rejected.set(index);
                        traceUsb(token, "UNSUPPORTED " + command);
                        continue;
                    } catch (IOException error) {
                        if(compact) shortRead[map]=false;
                        traceUsb(token, "REQUEST " + command + " FAILED");
                        throw error;
                    }
                    int[] block = blocks.isEmpty() ? new int[0] : blocks.get(0);
                    if(compact && (block.length!=2 || block[0]!=0xfe)) {
                        shortRead[map]=false;
                        traceUsb(token,"RPM invalid "+command);
                        continue;
                    }
                    int reading = block.length == 3 && block[0] == 0xfb ? (block[1] << 8) | block[2] : -1;
                    long timestamp = SystemClock.elapsedRealtime();
                    boolean stable = ++successful == total;
                    publish(token, () -> {
                        if (stable) retries = 0;
                        if (adc) {
                            bmw.adc(index, reading, timestamp);
                        } else bmw.ram(address, block, timestamp);
                        if (ratio==bmw.ratio) {
                            Metrics[] metrics=catalog();
                            for(int k=0;k<metrics.length;k++)
                                if(bmw.updated(metrics[k].id,timestamp)) sample(k,timestamp);
                            panel.postInvalidateOnAnimation();
                        }
                        if (block.length > 1) recordFrame(timestamp, command, block);
                    });
                    Thread.sleep(10);
                }
            } finally {
                if (port.isOpen()) port.close();
            }
        } catch (IOException | RuntimeException error) {
            retry = error instanceof IOException;
            traceUsb(token, "FAIL " + error);
            publish(token, () -> {
                resetSamples();
                bmw.clear();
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
            final boolean canRetry = retry;
            if (connection != null) connection.close();
            ui.post(() -> {
                if (worker != owner) return;
                worker = null;
                if (!visible || demo) return;
                if (session != token) { connect(); return; }
                if (canRetry && retries < 2) {
                    retries++;
                    ui.postDelayed(() -> {
                        if (session == token && visible && !demo) connect();
                    }, 2500);
                } else retries = 0;
            });
        }
    }

    private void recordFrame(long timestamp, String command, int[] block) {
        StringBuilder hex = new StringBuilder();
        for (int i = 1; i < block.length; i++) {
            if (i > 1) hex.append(' ');
            hex.append(String.format(Locale.ROOT, "%02X", block[i]));
        }
        appendRecord(timestamp + "," + command + "," + hex);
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
                : "Демо · 0x29 — " + bmw.fault(0x29));
        else if (worker != null && worker.isAlive()) {
            faultRequest.set(true);
            updateStatus(obd2 ? "Запрос ошибок · OBD2" : "Запрос ошибок · KW71");
        } else showFaults(obd2 ? "Подключи ELM327 и дождись связи с ЭБУ." : "Подключи KKL и дождись связи с ЭБУ.");
    }

    private void showBmwFaults() {
        if (lastFaults == null) return;
        new AlertDialog.Builder(this).setTitle("Ошибки · " + bmw.title())
            .setMessage(formatFaults(lastFaults))
            .setNeutralButton(bmw.ratio ? "Карта 3.31" : "Карта 3.1 Ratio", (d, i) -> {
                resetSamples();
                bmw.ratio = !bmw.ratio;
                getPreferences(0).edit().putBoolean("ratio", bmw.ratio).apply();
                showBmwFaults();
            }).setPositiveButton("Закрыть", null).show();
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
        output.append("Карта " + bmw.title() + ". Часть описаний для Bosch 402 предварительная.\n");
        for (int i = 0; i < bytes.size(); i += entrySize) {
            int code = bytes.get(i);
            output.append(String.format(Locale.ROOT, "\n0x%02X — %s\n",
                    code, bmw.fault(code)));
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
        private final Clusters themes = new Clusters(Dashboard.this);
        Panel() { super(Dashboard.this); }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float scale = Math.min(getWidth() / 840f, getHeight() / 320f);
            c.save();
            c.translate((getWidth() - 840 * scale) / 2, (getHeight() - 320 * scale) / 2);
            c.scale(scale, scale);
            double wave = Math.sin(SystemClock.elapsedRealtime() / 1700.0);
            int rpm = demo ? (int)(2450 + 1050 * wave) : !obd2 ? bmw.rpm(SystemClock.elapsedRealtime()) : obdFresh(0x0c) ? (int)obdValues[0x0c] : -1;
            String speedLabel = demo ? Integer.toString((int)(72 + 12 * wave))
                    : obdFresh(0x0d) ? Long.toString(Math.round(obdValues[0x0d]))
                    : gpsTime > 0 && SystemClock.elapsedRealtime() - gpsTime < 4000
                    ? Long.toString(Math.round(speed)) : "—";
            long now=SystemClock.elapsedRealtime();
            for(int i=0;i<4;i++){
                Metrics m=selected(i);
                fields[i]=m.name;
                readings[i]=m.display(value(m,now));
            }
            if (skin >= Clusters.FIRST && skin < Clusters.NAMES.length) {
                boolean ratio = !obd2 && bmw.ratio;
                double coolant=value(catalog()[0],now);
                double extra=value(catalog()[1],now);
                double aux=value(catalog()[3],now);
                c.drawColor(Color.BLACK);
                boolean active = motionTime != 0 && SystemClock.elapsedRealtimeNanos() - motionTime < 1_000_000_000L;
                if (themes.draw(c, skin, now, session, demo, obd2, ratio, status, rpm,
                        speedLabel, speedUnit(speedLabel), coolant, extra, fields, readings, aux,
                        demo ? Math.abs(wave)*.62 : active ? accelerationG : Double.NaN)) {
                    postInvalidateOnAnimation();
                }
                if (skin == Clusters.RACING) {
                    drawG(c, 690, 169, 47, demo || active, demo ? wave * .52 : lateralG,
                            demo ? Math.cos(now / 1500.0) * .47 : longitudinalG);
                }
                c.restore();
                return;
            }
            label(c, obd2 ? "eDash · OBD2" : "eDash · BMW", 82, 19, 18, WHITE);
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
            for(int i=0;i<3;i++) metric(c,140+280*i,fields[i],readings[i]);
            c.restore();
        }

        private void alternative(Canvas c, int rpm, String speedLabel, double wave) {
            int cyan = 0xff54e0eb;
            int ice = 0xffb4e3ff;
            int accent = skin == 3 ? AMBER : skin == 4 ? cyan : ice;
            String rpmLabel = rpm < 0 ? "—" : Integer.toString(rpm);
            String[] names=fields, values=readings;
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
                label(c, names[row], left + (skin == 4 ? 57 : 65), y-10, 14, MUTED);
                label(c, values[row], right - 65, y + 16, 22, accent);
                if (skin == 5) drawTrace(c, row, y, accent);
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
