package local.e36dash;

/** Mirrors the Mac E36Diag code table. Descriptions are provisional for Bosch 402. */
final class FaultDescriptions {
    private FaultDescriptions() {}

    static String name(int code) {
        switch (code) {
            case 0x01: return "Реле бензонасоса";
            case 0x02: return "Регулятор холостого хода, обмотка закрытия";
            case 0x03: return "Форсунка цилиндра 1";
            case 0x04: return "Форсунка цилиндра 3";
            case 0x05: return "Форсунка цилиндра 2";
            case 0x06: return "Выходной каскад форсунок (цилиндр не определён)";
            case 0x07: return "Клапан VANOS";
            case 0x08: return "Лампа Check Engine";
            case 0x0D: return "Сигнал лямбда-зонда";
            case 0x0F: return "Контроль цепи зажигания";
            case 0x10: return "Датчик коленвала";
            case 0x11: return "Датчик распредвала";
            case 0x13: return "Насос вторичного воздуха";
            case 0x17: return "Зажигание цилиндра 5";
            case 0x18: return "Зажигание цилиндра 3";
            case 0x19: return "Зажигание цилиндра 1";
            case 0x1A: return "Постоянное питание ЭБУ";
            case 0x1D: return "Регулятор холостого хода, обмотка открытия";
            case 0x1F: return "Форсунка цилиндра 5";
            case 0x20: return "Форсунка цилиндра 6";
            case 0x21: return "Форсунка цилиндра 4";
            case 0x24: return "Клапан продувки адсорбера";
            case 0x25: return "Реле подогрева лямбда-зонда";
            case 0x29: return "Расходомер воздуха";
            case 0x2A: return "Сигнал скорости";
            case 0x30: return "Управление компрессором кондиционера";
            case 0x32: return "Зажигание цилиндра 6";
            case 0x33: return "Зажигание цилиндра 4";
            case 0x34: return "Зажигание цилиндра 2";
            case 0x36: return "Напряжение аккумулятора";
            case 0x39: return "Сигнал от АКПП";
            case 0x41: return "Вход компрессора кондиционера";
            case 0x42: return "Линия сигнализации / EWS (замыкание или обрыв)";
            case 0x45: return "Датчик детонации, канал 2";
            case 0x46: return "Датчик детонации, канал 1";
            case 0x49: return "Датчик положения дроссельной заслонки";
            case 0x4D: return "Датчик температуры впускного воздуха";
            case 0x4E: return "Датчик температуры охлаждающей жидкости";
            case 0x52: return "Сигнал от MSR";
            case 0x53: return "Сигнал от ASC";
            case 0x64: return "Неизвестная ошибка выходного каскада";
            case 0xC8: return "Самотест ЭБУ";
            case 0xC9: return "Лямбда-регулирование вышло за пределы";
            case 0xCA: return "Содержимое памяти ошибок";
            case 0xCC: return "Повышение оборотов холостого хода";
            case 0xCE: return "Регулирование детонации: тестовый импульс";
            case 0xCF: return "Регулирование детонации: опорное напряжение";
            case 0xDC: return "EWS: ошибка передачи кода";
            default: return "Неизвестный код";
        }
    }
}
