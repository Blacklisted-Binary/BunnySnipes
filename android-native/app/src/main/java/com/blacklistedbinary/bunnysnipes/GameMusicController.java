package com.blacklistedbinary.bunnysnipes;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

final class GameMusicController {
    static final int[] QUIET_TIME_CHOICES = {5, 20, 35, 50, 65, 80, 90};
    static final int TRACK_ALBUM = 0;
    static final int TRACK_MIDI = 1;
    static final int TRACK_ALTERNATE = 2;

    private static final String PREFERENCES = "bunnysnipes.music.v1";
    private static final String VOLUME = "volume";
    private static final String REPLAY_DELAY = "replay_delay";
    private static final String TRACK_MODE = "track_mode";
    private static final int DEFAULT_VOLUME = 35;
    private static final int DEFAULT_REPLAY_DELAY = 20;
    private static final int DEFAULT_TRACK_MODE = TRACK_ALTERNATE;

    private final Context context;
    private final SharedPreferences preferences;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable replay = this::playFromBeginning;
    private MediaPlayer player;
    private boolean active;
    private boolean awaitingReplay;
    private int volumePercent;
    private int replayDelaySeconds;
    private int trackMode;
    private int currentTrack;
    private int nextTrack;

    GameMusicController(Context context) {
        this.context = context.getApplicationContext();
        preferences = this.context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        volumePercent = clamp(preferences.getInt(VOLUME, DEFAULT_VOLUME), 0, 100);
        replayDelaySeconds = nearestQuietTime(preferences.getInt(REPLAY_DELAY, DEFAULT_REPLAY_DELAY));
        trackMode = clamp(preferences.getInt(TRACK_MODE, DEFAULT_TRACK_MODE), TRACK_ALBUM, TRACK_ALTERNATE);
        nextTrack = initialTrack();
    }

    int volumePercent() {
        return volumePercent;
    }

    int replayDelaySeconds() {
        return replayDelaySeconds;
    }

    int quietTimeIndex() {
        for (int i = 0; i < QUIET_TIME_CHOICES.length; i++) {
            if (QUIET_TIME_CHOICES[i] == replayDelaySeconds) return i;
        }
        return 0;
    }

    int trackMode() {
        return trackMode;
    }

    void setVolumePercent(int value) {
        volumePercent = clamp(value, 0, 100);
        preferences.edit().putInt(VOLUME, volumePercent).apply();
        if (player != null) applyVolume();
    }

    void setReplayDelaySeconds(int value) {
        replayDelaySeconds = nearestQuietTime(value);
        preferences.edit().putInt(REPLAY_DELAY, replayDelaySeconds).apply();
        if (active && awaitingReplay) scheduleReplay();
    }

    void setQuietTimeIndex(int index) {
        setReplayDelaySeconds(QUIET_TIME_CHOICES[clamp(index, 0, QUIET_TIME_CHOICES.length - 1)]);
    }

    void setTrackMode(int value) {
        int nextMode = clamp(value, TRACK_ALBUM, TRACK_ALTERNATE);
        if (trackMode == nextMode) return;
        trackMode = nextMode;
        preferences.edit().putInt(TRACK_MODE, trackMode).apply();
        if (!active) return;

        if (awaitingReplay) {
            nextTrack = trackMode == TRACK_ALTERNATE
                    ? (currentTrack == TRACK_ALBUM ? TRACK_MIDI : TRACK_ALBUM)
                    : initialTrack();
            scheduleReplay();
            return;
        }
        if (trackMode == TRACK_ALTERNATE) return;

        handler.removeCallbacks(replay);
        awaitingReplay = false;
        nextTrack = initialTrack();
        releasePlayer();
        if (!createPlayer(nextTrack)) {
            active = false;
            Toast.makeText(context, "Soundtrack playback failed.", Toast.LENGTH_LONG).show();
        } else {
            startPlayer();
        }
    }

    boolean start() {
        active = true;
        if (player == null && !createPlayer(nextTrack)) {
            active = false;
            return false;
        }
        if (awaitingReplay) {
            scheduleReplay();
            return true;
        }
        if (player.isPlaying()) return true;
        return startPlayer();
    }

    void pause() {
        active = false;
        handler.removeCallbacks(replay);
        if (player != null && player.isPlaying()) player.pause();
    }

    void stop() {
        active = false;
        awaitingReplay = false;
        handler.removeCallbacks(replay);
        releasePlayer();
    }

    private int initialTrack() {
        return trackMode == TRACK_MIDI ? TRACK_MIDI : TRACK_ALBUM;
    }

    private boolean createPlayer(int track) {
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        int resource = track == TRACK_MIDI
                ? R.raw.bunnysnipes_theme_classic
                : R.raw.bunny_bills_chorus_game;
        player = MediaPlayer.create(context, resource, attributes, 0);
        if (player == null) return false;
        currentTrack = track;
        applyVolume();
        player.setOnCompletionListener(ignored -> {
            if (!active) return;
            awaitingReplay = true;
            nextTrack = trackMode == TRACK_ALTERNATE
                    ? (currentTrack == TRACK_ALBUM ? TRACK_MIDI : TRACK_ALBUM)
                    : initialTrack();
            scheduleReplay();
        });
        player.setOnErrorListener((mediaPlayer, what, extra) -> {
            stop();
            Toast.makeText(context, "Soundtrack playback failed.", Toast.LENGTH_LONG).show();
            return true;
        });
        return true;
    }

    private boolean startPlayer() {
        if (player == null) return false;
        try {
            player.start();
            applyVolume();
            return true;
        } catch (IllegalStateException error) {
            releasePlayer();
            active = false;
            Toast.makeText(context, "Soundtrack playback failed.", Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private void scheduleReplay() {
        handler.removeCallbacks(replay);
        handler.postDelayed(replay, replayDelaySeconds * 1000L);
    }

    private void playFromBeginning() {
        if (!active) return;
        if (player == null || currentTrack != nextTrack) {
            releasePlayer();
            if (!createPlayer(nextTrack)) {
                active = false;
                Toast.makeText(context, "Soundtrack playback failed.", Toast.LENGTH_LONG).show();
                return;
            }
        }
        awaitingReplay = false;
        try {
            player.seekTo(0);
            player.start();
            applyVolume();
        } catch (IllegalStateException error) {
            stop();
            Toast.makeText(context, "Soundtrack playback failed.", Toast.LENGTH_LONG).show();
        }
    }

    private void applyVolume() {
        float volume = volumePercent / 100f;
        player.setVolume(volume, volume);
    }

    private void releasePlayer() {
        if (player == null) return;
        player.release();
        player = null;
    }

    private static int nearestQuietTime(int value) {
        int nearest = QUIET_TIME_CHOICES[0];
        for (int choice : QUIET_TIME_CHOICES) {
            if (Math.abs(choice - value) < Math.abs(nearest - value)) nearest = choice;
        }
        return nearest;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
