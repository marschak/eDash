package local.e36dash;

import java.util.Locale;

final class Metrics {
    static final int BOOST = 256;
    final int id;
    final String name, format;
    final double sample;
    Metrics(int id,String name,String format,double sample) {
        this.id=id; this.name=name; this.format=format; this.sample=sample;
    }
    String display(double value) {
        return Double.isNaN(value) ? "—" : String.format(Locale.FRANCE,format,value);
    }
    static int length(int pid) {
        return pid==12 || pid==20 || pid==16 || pid==66 ? 2 : 1;
    }
    static double decode(int pid,int[] bytes) {
        int a=bytes[0];
        switch(pid) {
            case 12: return (256*a+bytes[1])/4.0;
            case 16: return (256*a+bytes[1])/100.0;
            case 66: return (256*a+bytes[1])/1000.0;
            case 5: case 15: case 92: return a-40;
            case 14: return a/2.0-64;
            case 20: return a/200.0;
            case 11: case 13: case 51: return a;
            case 4: case 17: case 47: return a*100.0/255;
            default: throw new IllegalArgumentException();
        }
    }
    static final Metrics[] OBD={
        new Metrics(5,"ОЖ","%.0f °C",87),new Metrics(20,"Лямбда","%.2f В",.45),
        new Metrics(17,"Дроссель","%.0f %%",24),new Metrics(47,"Топливо","%.0f %%",62),
        new Metrics(12,"Обороты","%.0f об/мин",2450),new Metrics(13,"Скорость ЭБУ","%.0f км/ч",72),
        new Metrics(11,"Впуск","%.0f кПа",145),new Metrics(51,"Атмосфера","%.0f кПа",100),
        new Metrics(BOOST,"Наддув","%.2f бар",.45),new Metrics(15,"Воздух","%.0f °C",24),
        new Metrics(16,"ДМРВ","%.1f г/с",18),new Metrics(66,"Сеть","%.1f В",13.9),
        new Metrics(92,"Масло","%.0f °C",92),new Metrics(4,"Нагрузка","%.0f %%",42),
        new Metrics(14,"Зажигание","%.1f°",14)
    };
    static final Metrics[] RATIO={
        new Metrics(7,"ОЖ","%.0f °C",87),new Metrics(1,"Воздух","%.0f °C",24),
        new Metrics(0xb0,"Зажигание","%.1f°",14),new Metrics(0xd5,"Нагрузка","%.2f мс",4),
        new Metrics(0xcf,"Обороты","%.0f об/мин",2450),new Metrics(0x916,"Скорость ЭБУ","%.0f км/ч",72)
    };
    static final Metrics[] DME={
        new Metrics(0xd7,"ОЖ","%.0f °C",87),new Metrics(0x129a,"Лямбда","%.2f В",.45),
        new Metrics(0xcc,"Дроссель","%.0f %%",24),new Metrics(0xd8,"Сеть","%.1f В",13.9),
        new Metrics(0x188b,"Обороты","%.0f об/мин",2450),new Metrics(0x187a,"Скорость ЭБУ","%.0f км/ч",72),
        new Metrics(0xd3,"Воздух","%.0f °C",24),new Metrics(0xd5,"Нагрузка","%.2f мс",4),
        new Metrics(0x8a,"ДМРВ","%.1f кг/ч",54),new Metrics(0xb1,"ДМРВ В","%.2f В",1.5),
        new Metrics(-1,"Дроссель В","%.2f В",1.2)
    };
}
