package local.e36dash;

import java.util.function.IntPredicate;

final class ObdPoll {
    private static final int[] FAST = {12, 13, 12, 13};
    private static final int[] OTHER = {17, 20, 5, 47, 11, 51, 15, 16, 66, 92, 4, 14};
    private static final int[] INTERVAL = {250, 500, 2000, 5000, 250, 3000, 2000, 500, 2000, 3000, 500, 500};
    private final long[] due = new long[256];
    private int slot, cursor;

    int next(long now, IntPredicate supported) {
        for (int i = 0; i < FAST.length; i++) {
            int index = slot;
            slot = (slot + 1) % FAST.length;
            // Substitute one due sensor for every other speed request.
            if (index == 3) {
                for (int j = 0; j < OTHER.length; j++) {
                    int k = cursor;
                    cursor = (cursor + 1) % OTHER.length;
                    int pid = OTHER[k];
                    if (supported.test(pid) && now >= due[pid]) {
                        due[pid] = now + INTERVAL[k];
                        return pid;
                    }
                }
            }
            int pid = FAST[index];
            if (supported.test(pid) && now >= due[pid]) return pid;
        }
        return -1;
    }

    void noData(int pid, long now) {
        due[pid] = Math.max(due[pid], now + 1000);
    }
}
