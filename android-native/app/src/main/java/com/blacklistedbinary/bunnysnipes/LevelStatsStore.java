package com.blacklistedbinary.bunnysnipes;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

final class LevelStatsStore {
    private static final String TAG = "BunnySnipes";
    private final SharedPreferences preferences;

    static final class Result {
        final int count;
        final long averageMs;
        final long bestMs;
        final long previousBestMs;
        final String error;

        Result(int count, long averageMs, long bestMs, long previousBestMs, String error) {
            this.count = count;
            this.averageMs = averageMs;
            this.bestMs = bestMs;
            this.previousBestMs = previousBestMs;
            this.error = error;
        }
    }

    LevelStatsStore(Context context) {
        preferences = context.getSharedPreferences("bunnysnipes.level-stats.v1",
                Context.MODE_PRIVATE);
    }

    Result record(String mode, int level, long durationMs) {
        if (mode == null || mode.isEmpty() || level < 1 || durationMs < 1) {
            return new Result(0, 0, 0, 0, "Invalid level timing; local average was not saved.");
        }
        String base = "level." + mode + "." + level + ".";
        try {
            int previousCount = preferences.getInt(base + "count", 0);
            long previousTotal = preferences.getLong(base + "total_ms", 0);
            long previousBest = preferences.getLong(base + "best_ms", 0);
            if (previousCount < 0 || previousTotal < 0 || previousBest < 0) {
                return new Result(0, 0, 0, 0, "Saved level timing data is invalid.");
            }
            int count = previousCount + 1;
            long total = previousTotal + durationMs;
            long best = previousBest == 0 ? durationMs : Math.min(previousBest, durationMs);
            boolean saved = preferences.edit()
                    .putInt(base + "count", count)
                    .putLong(base + "total_ms", total)
                    .putLong(base + "best_ms", best)
                    .commit();
            if (!saved) {
                return new Result(0, 0, 0, previousBest,
                        "Local level timing could not be saved.");
            }
            return new Result(count, total / count, best, previousBest, null);
        } catch (ClassCastException error) {
            Log.e(TAG, "Local level timing data has an invalid stored type.", error);
            return new Result(0, 0, 0, 0, "Saved level timing data is invalid.");
        }
    }
}
