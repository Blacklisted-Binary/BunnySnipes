package com.blacklistedbinary.bunnysnipes;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

final class ScoreStore {
    private static final String PREFS = "bunnysnipes.scores.v1";
    private static final String TAG = "BunnySnipes";
    private static final int LIMIT = 20;

    static final class Entry {
        final String name;
        final int score;
        final long createdAt;

        Entry(String name, int score, long createdAt) {
            this.name = name;
            this.score = score;
            this.createdAt = createdAt;
        }
    }

    private final SharedPreferences preferences;

    ScoreStore(Context context) {
        preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    List<Entry> top(String mode) {
        ArrayList<Entry> scores = new ArrayList<>();
        String raw;
        try {
            raw = preferences.getString(key(mode), "[]");
        } catch (ClassCastException error) {
            Log.e(TAG, "Local leaderboard has an invalid stored type for " + mode, error);
            return scores;
        }
        JSONArray rows;
        try {
            rows = new JSONArray(raw);
        } catch (JSONException error) {
            Log.e(TAG, "Could not read the local leaderboard for " + mode, error);
            return scores;
        }
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) {
                Log.w(TAG, "Skipping malformed local leaderboard row for " + mode);
                continue;
            }
            try {
                String name = row.getString("name").trim();
                int score = row.getInt("score");
                long createdAt = row.getLong("createdAt");
                if (name.isEmpty() || name.length() > 8 || score < 0 || createdAt < 0) {
                    Log.w(TAG, "Skipping invalid local leaderboard values for " + mode);
                    continue;
                }
                scores.add(new Entry(name, score, createdAt));
            } catch (JSONException error) {
                Log.w(TAG, "Skipping malformed local leaderboard values for " + mode, error);
            }
        }
        scores.sort(Comparator.comparingInt((Entry entry) -> entry.score).reversed()
                .thenComparingLong(entry -> entry.createdAt));
        if (scores.size() > LIMIT) scores.subList(LIMIT, scores.size()).clear();
        return scores;
    }

    boolean qualifies(String mode, int score) {
        List<Entry> scores = top(mode);
        return scores.size() < LIMIT || score > scores.get(scores.size() - 1).score;
    }

    boolean save(String mode, String playerName, int score) {
        String name = playerName == null ? "" : playerName.trim();
        if (name.length() > 8) name = name.substring(0, 8);
        if (name.isEmpty() || score < 0) return false;
        ArrayList<Entry> scores = new ArrayList<>(top(mode));
        scores.add(new Entry(name, score, System.currentTimeMillis()));
        scores.sort(Comparator.comparingInt((Entry entry) -> entry.score).reversed()
                .thenComparingLong(entry -> entry.createdAt));
        if (scores.size() > LIMIT) scores.subList(LIMIT, scores.size()).clear();
        JSONArray rows = new JSONArray();
        try {
            for (Entry entry : scores) {
                JSONObject row = new JSONObject();
                row.put("name", entry.name);
                row.put("score", entry.score);
                row.put("createdAt", entry.createdAt);
                rows.put(row);
            }
        } catch (org.json.JSONException error) {
            return false;
        }
        return preferences.edit().putString(key(mode), rows.toString()).commit();
    }

    private static String key(String mode) {
        return "scores." + mode.toLowerCase(Locale.ROOT);
    }
}
