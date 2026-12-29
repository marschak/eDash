package local.e36dash;

import java.util.Locale;
import java.util.HashMap;

// Same experimental maps as DiagnosticMap.swift. UI thread owns both snapshots.
final class BmwMap {
    static final int[][] RAM = {{0,0xc0,16},{0,0xd0,16},{0x18,0x80,16},
        {0,0xb0,1},{9,0x16,1},{0x18,0x7a,1},{0x12,0x9a,1},{0,0x8a,2},{0,0xb1,2}};
    private static final int[] NTC = {
        27, 194, 31, 185, 35, 178, 39, 172, 43, 167, 47, 162, 51, 157,
        55, 153, 59, 150, 63, 146, 67, 143, 71, 140, 75, 138, 79, 135,
        83, 133, 87, 130, 91, 128, 95, 126, 99, 124, 103, 122, 107, 120,
        111, 119, 115, 117, 119, 115, 123, 114, 127, 112, 131, 111, 135, 110,
        139, 108, 143, 107, 147, 106, 151, 104, 155, 103, 159, 102, 163, 101,
        167, 100, 171, 99, 175, 98, 179, 97, 183, 96, 187, 95, 191, 94,
        195, 93, 199, 92, 203, 91, 207, 90, 211, 89, 215, 88, 219, 87,
        227, 86, 231, 85, 235, 84, 239, 83, 247, 82, 251, 81, 259, 80,
        263, 79, 267, 78, 275, 77, 279, 76, 287, 75, 291, 74, 299, 73,
        303, 72, 311, 71, 319, 70, 323, 69, 331, 68, 339, 67, 347, 66,
        351, 65, 359, 64, 367, 63, 375, 62, 379, 61, 391, 60, 399, 59,
        407, 58, 415, 57, 423, 56, 431, 55, 439, 54, 447, 53, 455, 52,
        463, 51, 471, 50, 479, 49, 487, 48, 499, 47, 507, 46, 515, 45,
        523, 44, 535, 43, 543, 42, 551, 41, 559, 40, 571, 39, 579, 38,
        587, 37, 595, 36, 607, 35, 615, 34, 623, 33, 631, 32, 643, 31,
        651, 30, 659, 29, 667, 28, 675, 27, 687, 26, 695, 25, 703, 24,
        711, 23, 719, 22, 727, 21, 735, 20, 747, 19, 755, 18, 763, 17,
        771, 16, 775, 15, 783, 14, 791, 13, 799, 12, 807, 11, 815, 10,
        823, 9, 827, 8, 835, 7, 843, 6, 847, 5, 855, 4, 859, 3,
        867, 2, 871, 1, 879, 0, 883, -1, 887, -2, 895, -3, 899, -4,
        903, -5, 911, -6, 915, -7, 919, -8, 923, -9, 927, -10, 931, -11,
        935, -12, 939, -13, 943, -14, 947, -15, 951, -16, 955, -17, 959, -18,
        963, -20, 967, -21, 971, -22, 975, -24, 979, -25, 983, -27, 987, -29,
        991, -31, 995, -33, 999, -35, 1003, -38, 1007, -41, 1011, -45, 1015, -49,
        1019, -56, 1023, -65,
    };
    static int temperature(int raw) {
        if (raw >= 0) for (int i=0; i<NTC.length; i+=2)
            if (raw <= NTC[i]) return NTC[i+1];
        return Integer.MIN_VALUE;
    }
    volatile boolean ratio = true;

    // Indices 0–7 are ADC channels. The remaining indices follow RAM above.
    static final class PollOrder {
        static final int ADC_COUNT = 8;
        private static final int C0 = ADC_COUNT, D0 = 9, RPM_331 = 10, ADVANCE = 11;
        private static final int SPEED_31 = 12, SPEED_331 = 13, LAMBDA = 14, MAF = 15, MAF_V = 16;
        // First request supplies RPM. Alternate it with the other readings on this map.
        private static final int[] RATIO = {C0, ADVANCE, 7, 1, D0, SPEED_31};
        private static final int[] DME331 = {RPM_331, C0, D0, LAMBDA, 1, MAF, MAF_V, SPEED_331};
        private int[] active;
        private int nextMetric;
        private boolean rpmDue;

        int next(boolean ratio, java.util.BitSet rejected) {
            int[] selected = ratio ? RATIO : DME331;
            if (active != selected) {
                active = selected;
                nextMetric = 1;
                rpmDue = true;
            }
            int rpm = active[0];
            if (rpmDue && !rejected.get(rpm)) {
                rpmDue = false;
                return rpm;
            }
            for (int i = 1; i < active.length; i++) {
                int index = active[nextMetric++];
                if (nextMetric == active.length) nextMetric = 1;
                if (!rejected.get(index)) {
                    rpmDue = true;
                    return index;
                }
            }
            return rejected.get(rpm) ? -1 : rpm;
        }
    }
    String title() { return ratio ? "3.1 Ratio" : "3.31"; }
    String fault(int code) {
        if (!ratio) {
            switch(code) {
                case 5: return "Форсунка цилиндра 5";
                case 31: return "Форсунка цилиндра 2";
                case 32: return "Форсунка цилиндра 4";
                case 33: return "Форсунка цилиндра 6";
                default: return FaultDescriptions.name(code);
            }
        }
        switch(code) {
            case 0x0C: return "Датчик положения дроссельной заслонки";
            case 0x10: return "Датчик распредвала";
            case 0x12: return "Выходной каскад, контакт 18";
            case 0x13: return "Выходной каскад";
            case 0x17: return "Зажигание цилиндра 2";
            case 0x2E: return "Выходной каскад";
            case 0x32: return "Зажигание цилиндра 4";
            case 0x33: return "Зажигание цилиндра 6";
            case 0x34: return "Зажигание цилиндра 5";
            case 0x36: return "Питание ЭБУ";
            case 0x37: return "Выходной каскад зажигания";
            case 0x3E: return "Сигнал EML";
            case 0x40: return "Коррекция угла зажигания";
            case 0x43: return "Датчик коленвала";
            case 0x46: return "Лямбда-зонд";
            case 0x49: return "Сигнал скорости";
            case 0x51: return "Сигнализация DWA";
            case 0x55: return "Компрессор кондиционера";
            case 0x64: return "Выходной каскад";
            case 0xC8: return "Блок DME";
            case 0xC9: return "Лямбда-регулирование";
            case 0xCB: return "Контроль цепи зажигания";
            case 1: case 2: case 3: case 4: case 5: case 6: case 8: case 0x18: case 0x19: case 0x1A: case 0x1D: case 0x1F: case 0x20: case 0x21: case 0x24: case 0x25: case 0x29: case 0x30: case 0x4D: case 0x4E: case 0x52: case 0x53: case 0xCA: case 0xCC:
                return FaultDescriptions.name(code);
            default: return "Нет в выбранной карте";
        }
    }

    private final HashMap<Integer,Double> values = new HashMap<>();
    private final HashMap<Integer,Long> times = new HashMap<>();
    boolean updated(int key,long t) { return times.getOrDefault(key,-1L)==t; }
    void clear() { values.clear(); times.clear(); }
    private void put(int key, double value, long time) {
        values.put(key,value);
        times.put(key,time);
    }
    void adc(int channel,int raw,long time) {
        if (raw < 0 || raw > 1023) return;
        if (channel==7) put(7,temperature(raw),time);
        if (channel==1) {
            put(1,temperature(raw),time);
            put(-1,raw*0.00494,time);
        }
    }
    void ram(int[] addr,int[] b,long t) {
        if (b.length!=addr[2]+1 || b[0]!=0xfe) return;
        int key=addr[0]*256+addr[1];
        switch(key) {
            case 0xcf: put(key,b[1]*40,t); break;
            case 0x188b: put(key,b[1]*10,t); break;
            case 0xc0: put(0xcf,b[16]*40,t); put(0xcc,b[13]*0.39216,t); break;
            case 0xd0:
                put(0xd3,b[4]*0.65-33,t); put(0xd5,b[6]*0.05,t);
                put(0xd7,b[8]*0.65-33,t); put(0xd8,b[9]*0.0681,t); break;
            case 0x1880: put(0x188b,b[12]*10,t); break;
            case 0xb0: put(key,78-b[1]*0.75,t); break;
            case 0x916: put(key,b[1]*1.156,t); break;
            case 0x187a: put(key,b[1]*1.102,t); break;
            case 0x129a: put(key,b[1]*0.00494,t); break;
            case 0x8a: put(key,(b[1]+256*b[2])*0.25,t); break;
            case 0xb1: put(key,(256*b[1]+b[2])*0.0196,t); break;
        }
    }
    int rpm(long now) {
        int key=ratio?0xcf:0x188b;
        return now-times.getOrDefault(key,-10000L)<2000 ? values.get(key).intValue() : -1;
    }
    double value(int key, long now) {
        return now-times.getOrDefault(key,-10000L)<8000 ? values.get(key) : Double.NaN;
    }
    String metric(int key,String format,long now) {
        return now-times.getOrDefault(key,-10000L)<8000 ?
            String.format(Locale.FRANCE,format,values.get(key)) : "—";
    }
    String summary(long now) {
        return "Обороты  "+metric(ratio?0xcf:0x188b,"%.0f об/мин",now)
            +"\nОЖ  "+metric(ratio?7:0xd7,"%.1f °C",now)
            +"\nВоздух  "+metric(ratio?1:0xd3,"%.1f °C",now)
            +"\nСкорость ЭБУ  "+metric(ratio?0x916:0x187a,"%.1f км/ч",now)
            +"\nНагрузка  "+metric(0xd5,"%.2f мс",now)
            +(ratio ? "\nУгол зажигания  "+metric(0xb0,"%.1f°",now)
            : "\nАКБ  "+metric(0xd8,"%.1f В",now)
            +"\nДроссель  "+metric(0xcc,"%.1f %%",now)+" · "+metric(-1,"%.2f В",now)
            +"\nЛямбда  "+metric(0x129a,"%.3f В",now)
            +"\nДМРВ  "+metric(0x8a,"%.2f кг/ч",now)+" · "+metric(0xb1,"%.2f В",now));
    }
}
