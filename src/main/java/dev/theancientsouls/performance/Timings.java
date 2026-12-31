package dev.theancientsouls.performance;

import java.util.Arrays;
import java.util.Locale;

/** Snapshot of a partially populated nanosecond ring. Never sort the live game buffer. */
public record Timings(int count, double medianMs, double p95Ms, double maxMs) {
    public static Timings from(long[] ring) {
        long[] samples = ring.clone();
        int count = 0;
        for (long value : samples) {
            if (value > 0) samples[count++] = value;
        }
        if (count == 0) return new Timings(0, 0, 0, 0);
        Arrays.sort(samples, 0, count);
        double median = (samples[(count - 1) / 2] / 2.0 + samples[count / 2] / 2.0);
        int rank95 = count - count / 20;
        return new Timings(count, median / 1e6, samples[rank95 - 1] / 1e6, samples[count - 1] / 1e6);
    }

    net.minecraft.network.chat.Component describe(String key) {
        var label = Performance.message(key);
        if (count == 0) return Performance.message("waiting", label);
        return Performance.message("stats", label, count, fixed(medianMs), fixed(p95Ms), fixed(maxMs));
    }

    private static String fixed(double ms) {
        return String.format(Locale.ROOT, "%.2f", ms);
    }
}
