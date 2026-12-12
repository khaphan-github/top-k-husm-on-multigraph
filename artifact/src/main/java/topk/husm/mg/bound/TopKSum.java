package topk.husm.mg.bound;

import java.util.Arrays;

/** Shared helper: sum of the largest entries of a buffer. */
final class TopKSum {

    private TopKSum() {
    }

    /**
     * Sum of the {@code topCount} largest of {@code values[0..len)}; sorts the buffer in place
     * unless {@code topCount >= len} (then it is the plain sum and no sort runs).
     */
    static double of(double[] values, int len, int topCount) {
        if (topCount <= 0 || len <= 0) return 0;
        double total = 0;
        if (topCount >= len) {
            for (int index = 0; index < len; index++) total += values[index];
            return total;
        }
        Arrays.sort(values, 0, len);
        for (int index = len - 1; index >= len - topCount; index--) total += values[index];
        return total;
    }
}
