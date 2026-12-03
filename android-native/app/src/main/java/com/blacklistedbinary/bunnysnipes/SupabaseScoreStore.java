package com.blacklistedbinary.bunnysnipes;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

final class SupabaseScoreStore {
    interface Callback<T> {
        void onSuccess(T value);
        void onFailure(String message);
    }

    static final class LevelAverage {
        final int sampleSize;
        final long averageMs;
        final long bestMs;

        LevelAverage(int sampleSize, long averageMs, long bestMs) {
            this.sampleSize = sampleSize;
            this.averageMs = averageMs;
            this.bestMs = bestMs;
        }
    }

    private static final String TABLE = "bunnysnipes_scores";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .callTimeout(10, TimeUnit.SECONDS)
            .build();

    private final HttpUrl baseUrl;
    private final String anonKey;

    SupabaseScoreStore() {
        String configuredUrl = BuildConfig.SUPABASE_URL.trim();
        String configuredKey = BuildConfig.SUPABASE_ANON_KEY.trim();
        HttpUrl parsed = HttpUrl.parse(configuredUrl);
        if (parsed != null && parsed.isHttps() && parsed.encodedPath().equals("/")
                && parsed.username().isEmpty() && parsed.password().isEmpty()
                && parsed.query() == null && parsed.fragment() == null) {
            baseUrl = parsed;
        } else {
            baseUrl = null;
        }
        anonKey = configuredKey;
    }

    boolean isConfigured() {
        return baseUrl != null && !anonKey.isEmpty() && !anonKey.startsWith("sb_secret_");
    }

    static String databaseMode(String mode) {
        if ("campaign".equals(mode)) return "classic";
        if ("score_attack".equals(mode)) return "time-attack";
        if ("endurance".equals(mode)) return "endurance";
        return null;
    }

    void top(String mode, Callback<List<ScoreStore.Entry>> callback) {
        String databaseMode = databaseMode(mode);
        if (!isConfigured()) {
            callback.onFailure("Add the Supabase project URL and public anon key to local.properties, then rebuild.");
            return;
        }
        if (databaseMode == null) {
            callback.onFailure("Online scores are available for Campaign, Score Attack, and Endurance.");
            return;
        }

        HttpUrl url = tableUrl().newBuilder()
                .addQueryParameter("select", "player_name,score,created_at")
                .addQueryParameter("mode", "eq." + databaseMode)
                .addQueryParameter("order", "score.desc,created_at.asc")
                .addQueryParameter("limit", "10")
                .build();
        Request request = authorized(url).get().build();
        CLIENT.newCall(request).enqueue(new okhttp3.Callback() {
            @Override public void onFailure(okhttp3.Call call, java.io.IOException error) {
                callback.onFailure("Could not reach the online leaderboard. Check the connection and try again.");
            }

            @Override public void onResponse(okhttp3.Call call, Response response) {
                try (Response closeable = response) {
                    if (!closeable.isSuccessful()) {
                        callback.onFailure("Online leaderboard request failed (HTTP "
                                + closeable.code() + "). Check Supabase configuration and table policies.");
                        return;
                    }
                    ResponseBody body = closeable.body();
                    if (body == null) {
                        callback.onFailure("Online leaderboard returned an empty response.");
                        return;
                    }
                    callback.onSuccess(parseRows(body.string()));
                } catch (java.io.IOException error) {
                    callback.onFailure("Could not read the online leaderboard response.");
                } catch (JSONException | DateTimeParseException error) {
                    callback.onFailure("Online leaderboard returned invalid score data.");
                }
            }
        });
    }

    void submit(String mode, String playerName, int score, Callback<Void> callback) {
        String databaseMode = databaseMode(mode);
        String name = playerName == null ? "" : playerName.trim();
        if (!isConfigured()) {
            callback.onFailure("Supabase is not configured.");
            return;
        }
        if (databaseMode == null || name.isEmpty() || name.length() > 8 || score < 0) {
            callback.onFailure("This score does not meet the online leaderboard requirements.");
            return;
        }

        JSONObject row = new JSONObject();
        try {
            row.put("player_name", name);
            row.put("score", score);
            row.put("mode", databaseMode);
        } catch (JSONException error) {
            callback.onFailure("Could not prepare the online score.");
            return;
        }
        RequestBody body = RequestBody.create(JSON, row.toString());
        Request request = authorized(tableUrl())
                .post(body)
                .header("Prefer", "return=minimal")
                .build();
        CLIENT.newCall(request).enqueue(new okhttp3.Callback() {
            @Override public void onFailure(okhttp3.Call call, java.io.IOException error) {
                callback.onFailure("Could not reach the online leaderboard. Check the connection and try again.");
            }

            @Override public void onResponse(okhttp3.Call call, Response response) {
                try (Response closeable = response) {
                    if (!closeable.isSuccessful()) {
                        callback.onFailure("Online score submission failed (HTTP "
                                + closeable.code() + "). Check Supabase configuration and table policies.");
                        return;
                    }
                    callback.onSuccess(null);
                }
            }
        });
    }

    void levelAverage(String mode, int level, Callback<LevelAverage> callback) {
        String databaseMode = databaseMode(mode);
        if (!isConfigured()) {
            callback.onFailure("Supabase is not configured.");
            return;
        }
        if (databaseMode == null || level < 1) {
            callback.onFailure("Worldwide level times are unavailable for this mode.");
            return;
        }
        HttpUrl url = baseUrl.newBuilder()
                .addPathSegments("rest/v1/bunnysnipes_level_averages")
                .addQueryParameter("select", "sample_size,average_ms,best_ms")
                .addQueryParameter("mode", "eq." + databaseMode)
                .addQueryParameter("level_number", "eq." + level)
                .addQueryParameter("limit", "1")
                .build();
        CLIENT.newCall(authorized(url).get().build()).enqueue(new okhttp3.Callback() {
            @Override public void onFailure(okhttp3.Call call, java.io.IOException error) {
                callback.onFailure("Could not reach worldwide level timing stats.");
            }

            @Override public void onResponse(okhttp3.Call call, Response response) {
                try (Response closeable = response) {
                    if (!closeable.isSuccessful()) {
                        callback.onFailure("Worldwide timing lookup failed (HTTP "
                                + closeable.code() + "). Apply supabase/schema.sql to enable it.");
                        return;
                    }
                    ResponseBody body = closeable.body();
                    if (body == null) {
                        callback.onFailure("Worldwide timing returned an empty response.");
                        return;
                    }
                    JSONArray rows = new JSONArray(body.string());
                    if (rows.length() == 0) {
                        callback.onSuccess(null);
                        return;
                    }
                    JSONObject row = rows.getJSONObject(0);
                    int sampleSize = row.getInt("sample_size");
                    long averageMs = row.getLong("average_ms");
                    long bestMs = row.getLong("best_ms");
                    if (sampleSize < 1 || averageMs < 1 || bestMs < 1) {
                        callback.onFailure("Worldwide timing returned invalid values.");
                        return;
                    }
                    callback.onSuccess(new LevelAverage(sampleSize, averageMs, bestMs));
                } catch (java.io.IOException | JSONException error) {
                    callback.onFailure("Could not read worldwide level timing stats.");
                }
            }
        });
    }

    void recordLevelTime(String mode, int level, long durationMs, Callback<Void> callback) {
        String databaseMode = databaseMode(mode);
        if (!isConfigured()) {
            callback.onFailure("Supabase is not configured.");
            return;
        }
        if (databaseMode == null || level < 1 || level > 10_000 ||
                durationMs < 1 || durationMs > 86_400_000) {
            callback.onFailure("This level timing does not meet the online stats requirements.");
            return;
        }
        JSONObject row = new JSONObject();
        try {
            row.put("mode", databaseMode);
            row.put("level_number", level);
            row.put("duration_ms", durationMs);
        } catch (JSONException error) {
            callback.onFailure("Could not prepare the anonymous level timing.");
            return;
        }
        Request request = authorized(baseUrl.newBuilder()
                .addPathSegments("rest/v1/bunnysnipes_level_stats")
                .build())
                .post(RequestBody.create(JSON, row.toString()))
                .header("Prefer", "return=minimal")
                .build();
        CLIENT.newCall(request).enqueue(new okhttp3.Callback() {
            @Override public void onFailure(okhttp3.Call call, java.io.IOException error) {
                callback.onFailure("Could not share the anonymous level time.");
            }

            @Override public void onResponse(okhttp3.Call call, Response response) {
                try (Response closeable = response) {
                    if (!closeable.isSuccessful()) {
                        callback.onFailure("Worldwide timing submission failed (HTTP "
                                + closeable.code() + "). Apply supabase/schema.sql to enable it.");
                        return;
                    }
                    callback.onSuccess(null);
                }
            }
        });
    }

    private HttpUrl tableUrl() {
        return baseUrl.newBuilder().addPathSegments("rest/v1/" + TABLE).build();
    }

    private Request.Builder authorized(HttpUrl url) {
        Request.Builder request = new Request.Builder()
                .url(url)
                .header("apikey", anonKey)
                .header("Accept", "application/json");
        if (!anonKey.startsWith("sb_publishable_")) {
            request.header("Authorization", "Bearer " + anonKey);
        }
        return request;
    }

    private static List<ScoreStore.Entry> parseRows(String raw) throws JSONException {
        JSONArray rows = new JSONArray(raw);
        ArrayList<ScoreStore.Entry> result = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String name = row.getString("player_name").trim();
            int score = row.getInt("score");
            long createdAt;
            try {
                createdAt = OffsetDateTime.parse(row.getString("created_at"))
                        .toInstant().toEpochMilli();
            } catch (DateTimeParseException error) {
                throw new JSONException("Invalid leaderboard timestamp.");
            }
            if (name.isEmpty() || name.length() > 8 || score < 0) {
                throw new JSONException("Invalid leaderboard row.");
            }
            result.add(new ScoreStore.Entry(name, score, createdAt));
        }
        return Collections.unmodifiableList(result);
    }
}
