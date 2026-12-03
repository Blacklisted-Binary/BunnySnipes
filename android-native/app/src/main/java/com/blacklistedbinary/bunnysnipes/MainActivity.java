package com.blacklistedbinary.bunnysnipes;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.FileProvider;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import okhttp3.Call;

public final class MainActivity extends ComponentActivity {
    private static final int INK = Color.rgb(15, 18, 15);
    private static final int PANEL = Color.rgb(25, 28, 23);
    private static final int GOLD = Color.rgb(224, 179, 91);
    private static final int TEXT = Color.rgb(244, 241, 232);
    private static final int MUTED = Color.rgb(177, 178, 166);
    private static final int NEARBY_PERMISSION_REQUEST = 41;
    private static final String ROOM_SERVER_URL = BuildConfig.ONLINE_ROOM_URL;

    private ScoreStore scoreStore;
    private SupabaseScoreStore supabaseScoreStore;
    private LevelStatsStore levelStatsStore;
    private GameMusicController gameMusicController;
    private ActivityResultLauncher<String> midiExportLauncher;
    private ActivityResultLauncher<Intent> installPermissionLauncher;
    private Call updateCall;
    private AlertDialog updateProgressDialog;
    private TextView updateProgressText;
    private ProgressBar updateProgressBar;
    private File pendingUpdateFile;
    private boolean updateCheckInProgress;
    private LinearLayout root;
    private TextView hud;
    private TextView state;
    private TextView pauseButton;
    private GameView gameView;
    private boolean splitScreen;
    private boolean hotseat;
    private int hotseatPlayer;
    private int[] hotseatScores = new int[2];
    private String[] hotseatNames = {"PLAYER 1", "PLAYER 2"};
    private GameEngine.Mode selectedMode = GameEngine.Mode.CAMPAIGN;
    private NearbyRoom nearbyRoom;
    private OnlineRoom onlineRoom;
    private AlertDialog connectionDialog;
    private boolean networkGame;
    private boolean networkHost;
    private boolean pendingNearbyHost;
    private boolean inGame;
    private boolean musicActiveForRun;
    private String networkKind = "";
    private long networkAttempt;
    private long lastNetworkSend;
    private long lastHudUpdate;
    private int runLevels;
    private int runBags;
    private int runBills;
    private int runLivesGained;
    private int runLivesLost;
    private int runMoves;
    private int runMinimumMoves;
    private int runItems;
    private int runTargets;
    private int runNerdBonus;
    private long runActiveMs;
    private long runPausedMs;
    private long runInvincibleMs;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (inGame) showHome();
                else finish();
            }
        });
        Window window = getWindow();
        window.setStatusBarColor(Color.rgb(13, 15, 12));
        window.setNavigationBarColor(Color.rgb(13, 15, 12));
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        scoreStore = new ScoreStore(this);
        supabaseScoreStore = new SupabaseScoreStore();
        levelStatsStore = new LevelStatsStore(this);
        gameMusicController = new GameMusicController(this);
        midiExportLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("audio/midi"), this::writeMidiTheme);
        installPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(), result -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                            getPackageManager().canRequestPackageInstalls()) {
                        installPendingUpdate();
                    } else {
                        showNetworkInfo("INSTALL PERMISSION NOT GRANTED",
                                "Allow BunnySnipes to install this update from this source, then try again.");
                    }
                });
        showHome();
    }

    private void applySystemInsets(View view, int left, int top, int right, int bottom) {
        view.setOnApplyWindowInsetsListener((target, insets) -> {
            int insetLeft;
            int insetTop;
            int insetRight;
            int insetBottom;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars());
                insetLeft = bars.left;
                insetTop = bars.top;
                insetRight = bars.right;
                insetBottom = bars.bottom;
            } else {
                insetLeft = insets.getSystemWindowInsetLeft();
                insetTop = insets.getSystemWindowInsetTop();
                insetRight = insets.getSystemWindowInsetRight();
                insetBottom = insets.getSystemWindowInsetBottom();
            }
            target.setPadding(left + insetLeft, top + insetTop,
                    right + insetRight, bottom + insetBottom);
            return insets;
        });
        view.requestApplyInsets();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable surface(int color, int stroke, float radius) {
        GradientDrawable drawable = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(31, 34, 28), color});
        drawable.setCornerRadius(dp(radius));
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }

    private TextView button(String title, Runnable action, boolean primary) {
        TextView view = text(title, 13, primary ? INK : TEXT, true);
        view.setGravity(Gravity.CENTER);
        view.setLetterSpacing(.06f);
        view.setMinHeight(dp(50));
        view.setPadding(dp(14), dp(10), dp(14), dp(10));
        view.setBackground(surface(primary ? GOLD : Color.rgb(33, 36, 30),
                primary ? Color.rgb(245, 208, 133) : Color.rgb(77, 80, 68), 12));
        view.setOnClickListener(v -> action.run());
        view.setFocusable(true);
        view.setClickable(true);
        return view;
    }

    private void showHome() {
        closeNetworkResources();
        stopRunMusic();
        splitScreen = false;
        hotseat = false;
        networkGame = false;
        inGame = false;
        gameView = null;
        root = column();
        root.setPadding(dp(22), dp(18), dp(22), dp(18));
        root.setBackgroundColor(INK);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout content = column();
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(0, dp(18), 0, dp(28));

        TextView brand = text("BS   BUNNYSNIPES", 14, GOLD, true);
        brand.setGravity(Gravity.CENTER);
        brand.setLetterSpacing(.16f);
        content.addView(brand, matchWrap());

        TextView title = text("Roll one more.", 34, TEXT, true);
        title.setGravity(Gravity.CENTER);
        title.setTypeface(Typeface.create("serif", Typeface.BOLD));
        title.setPadding(0, dp(20), 0, dp(4));
        content.addView(title, matchWrap());

        TextView intro = text("A quick cigarette-filter run through a warm, smoky arcade.", 14, MUTED, false);
        intro.setGravity(Gravity.CENTER);
        intro.setPadding(dp(8), 0, dp(8), dp(26));
        content.addView(intro, matchWrap());

        TextView timerGuide = text(
                "LEVEL TIMER: 5:00 per level; after level 10 it drops by 1:00 every 10 levels to a 2:30 minimum. The cigarette burns to its filter as time runs out. Every fifth level is a 0:45–2:50 bonus round: collect as many white-tobacco pouches as possible until time expires. Longer rounds are likelier early; shorter rounds later. Score Attack has no collection goal: collect pouches and Bunny Bills until its 90-second clock expires or all lives are lost.",
                12, MUTED, false);
        timerGuide.setGravity(Gravity.CENTER);
        timerGuide.setPadding(dp(10), 0, dp(10), dp(22));
        content.addView(timerGuide, matchWrap());

        TextView section = text("SOLO RUNS", 10, GOLD, true);
        section.setLetterSpacing(.14f);
        section.setPadding(dp(4), 0, 0, dp(8));
        content.addView(section, matchWrap());
        addMenuButton(content, "CAMPAIGN", "Random 5–15 bag targets • 5 starting tube lives • 5:00 level timer",
                () -> startSingle(GameEngine.Mode.CAMPAIGN));
        addMenuButton(content, "90-SECOND SCORE ATTACK",
                "No collection goal • gather tobacco pouches and Bunny Bills until time or lives run out",
                () -> startSingle(GameEngine.Mode.SCORE_ATTACK));
        addMenuButton(content, "ENDURANCE", "5 starting lives • rising target and speed • timed levels",
                () -> startSingle(GameEngine.Mode.ENDURANCE));

        TextView multiplayer = text("PLAY TOGETHER", 10, GOLD, true);
        multiplayer.setLetterSpacing(.14f);
        multiplayer.setPadding(dp(4), dp(18), 0, dp(8));
        content.addView(multiplayer, matchWrap());
        addMenuButton(content, "HOTSEAT", "Take turns on one phone; highest run wins",
                this::startHotseat);
        addMenuButton(content, "SPLIT SCREEN", "Race side by side on one tablet or phone",
                this::startSplitScreen);

        LinearLayout networkRow = new LinearLayout(this);
        networkRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView nearby = button("NEARBY PLAY", this::showNearbyOptions, false);
        TextView online = button("ONLINE PLAY", this::showOnlineOptions, false);
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, dp(52), 1f);
        half.setMargins(dp(4), dp(4), dp(4), dp(4));
        networkRow.addView(nearby, half);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, dp(52), 1f);
        half2.setMargins(dp(4), dp(4), dp(4), dp(4));
        networkRow.addView(online, half2);
        content.addView(networkRow, matchWrap());

        TextView scores = button("VIEW LOCAL HIGH SCORES", this::showScoreboard, false);
        LinearLayout.LayoutParams scoresParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        scoresParams.setMargins(0, dp(14), 0, 0);
        content.addView(scores, scoresParams);
        TextView onlineScores = button("VIEW ONLINE LEADERBOARD", this::showOnlineScoreboards, false);
        LinearLayout.LayoutParams onlineScoresParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        onlineScoresParams.setMargins(0, dp(8), 0, 0);
        content.addView(onlineScores, onlineScoresParams);
        addMenuButton(content, "GAME SOUNDTRACK", "Choose album or MIDI playback, set quiet time, or export the MIDI theme",
                this::showMusicSettings);
        addMenuButton(content, "CHECK FOR UPDATES",
                "Check GitHub for a newer signed Android release",
                this::checkForUpdates);
        TextView caveat = text("Scores stay on this device.", 11, MUTED, false);
        caveat.setGravity(Gravity.CENTER);
        caveat.setPadding(dp(10), dp(14), dp(10), 0);
        content.addView(caveat, matchWrap());

        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        applySystemInsets(root, dp(22), dp(18), dp(22), dp(18));
    }

    private void showMusicSettings() {
        LinearLayout settings = column();
        settings.setPadding(dp(20), dp(8), dp(20), 0);

        TextView trackModeLabel = text("TRACK VERSION", 12, TEXT, true);
        settings.addView(trackModeLabel, matchWrap());
        RadioGroup trackModes = new RadioGroup(this);
        int selectedTrackModeId = View.NO_ID;
        String[] trackModeLabels = {
                "Album release",
                "Classic video game (MIDI)",
                "Alternate both tracks"
        };
        for (int mode = 0; mode < trackModeLabels.length; mode++) {
            RadioButton option = new RadioButton(this);
            option.setId(View.generateViewId());
            option.setTag(mode);
            option.setText(trackModeLabels[mode]);
            option.setTextColor(TEXT);
            option.setTextSize(13);
            option.setButtonTintList(android.content.res.ColorStateList.valueOf(GOLD));
            trackModes.addView(option, matchWrap());
            if (mode == gameMusicController.trackMode()) selectedTrackModeId = option.getId();
        }
        trackModes.check(selectedTrackModeId);
        trackModes.setOnCheckedChangeListener((group, checkedId) -> {
            View selected = group.findViewById(checkedId);
            if (selected != null && selected.getTag() instanceof Integer) {
                gameMusicController.setTrackMode((Integer) selected.getTag());
            }
        });
        settings.addView(trackModes, matchWrap());

        TextView trackNote = text(
                "The album game clip is trimmed by 4 seconds and fades out over its final 4 seconds.",
                10, MUTED, false);
        trackNote.setPadding(0, dp(2), 0, dp(8));
        settings.addView(trackNote, matchWrap());

        TextView volumeLabel = text("", 12, TEXT, true);
        SeekBar volume = new SeekBar(this);
        volume.setMax(100);
        volume.setProgress(gameMusicController.volumePercent());
        volume.setContentDescription("Soundtrack volume");
        volumeLabel.setText("VOLUME • " + volume.getProgress() + "%");
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                gameMusicController.setVolumePercent(progress);
                volumeLabel.setText("VOLUME • " + progress + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        settings.addView(volumeLabel, matchWrap());
        settings.addView(volume, matchWrap());

        TextView delayLabel = text("", 12, TEXT, true);
        SeekBar delay = new SeekBar(this);
        delay.setMax(GameMusicController.QUIET_TIME_CHOICES.length - 1);
        delay.setProgress(gameMusicController.quietTimeIndex());
        delay.setContentDescription("Quiet time between soundtrack tracks, 5 to 90 seconds");
        delayLabel.setText("QUIET TIME • " + gameMusicController.replayDelaySeconds() + " SEC");
        delay.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                gameMusicController.setQuietTimeIndex(progress);
                delayLabel.setText("QUIET TIME • " + gameMusicController.replayDelaySeconds() + " SEC");
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        settings.addView(delayLabel, matchWrap());
        settings.addView(delay, matchWrap());

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("GAME SOUNDTRACK")
                .setView(settings)
                .setNeutralButton("EXPORT MIDI", (d, which) ->
                        midiExportLauncher.launch("BunnySnipes_Theme.mid"))
                .setPositiveButton("DONE", null)
                .create();
        boolean resumeAfterSettings = inGame && !networkGame && gameView != null &&
                gameView.hasActiveRound();
        if (resumeAfterSettings) {
            gameView.pause();
            if (pauseButton != null) pauseButton.setText("RESUME");
            if (state != null) state.setText("PAUSED • YOUR RUN IS SAFE");
        }
        dialog.setOnDismissListener(d -> {
            if (resumeAfterSettings && gameView != null) {
                gameView.resume();
                if (pauseButton != null) pauseButton.setText("PAUSE");
                updateHud();
            }
        });
        dialog.show();
    }

    private void writeMidiTheme(Uri uri) {
        if (uri == null) return;
        try (InputStream input = getResources().openRawResource(R.raw.bunnysnipes_theme);
             OutputStream output = getContentResolver().openOutputStream(uri)) {
            if (output == null) throw new IOException("The selected destination could not be opened.");
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            Toast.makeText(this, "MIDI theme exported.", Toast.LENGTH_SHORT).show();
        } catch (IOException error) {
            new AlertDialog.Builder(this)
                    .setTitle("MIDI EXPORT FAILED")
                    .setMessage(error.getMessage())
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    private void stopRunMusic() {
        musicActiveForRun = false;
        if (gameMusicController != null) gameMusicController.stop();
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private void addMenuButton(LinearLayout parent, String title, String detail, Runnable action) {
        LinearLayout card = column();
        card.setPadding(dp(14), dp(10), dp(14), dp(10));
        card.setBackground(surface(PANEL, Color.rgb(60, 63, 53), 12));
        TextView heading = text(title, 13, TEXT, true);
        TextView caption = text(detail, 11, MUTED, false);
        caption.setPadding(0, dp(3), 0, 0);
        card.addView(heading, matchWrap());
        card.addView(caption, matchWrap());
        card.setOnClickListener(v -> action.run());
        card.setFocusable(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, dp(4), 0, dp(4));
        parent.addView(card, params);
    }

    private void showNetworkInfo(String title, String message) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    private void showNearbyOptions() {
        new AlertDialog.Builder(this)
                .setTitle("NEARBY MATCH")
                .setItems(new String[]{"Host a room", "Find a nearby room"}, (dialog, choice) ->
                        startNearbyFlow(choice == 0))
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private void showOnlineOptions() {
        new AlertDialog.Builder(this)
                .setTitle("ONLINE ROOM")
                .setItems(new String[]{"Create a room", "Join with a room code"}, (dialog, choice) -> {
                    if (choice == 0) {
                        String code = UUID.randomUUID().toString().replace("-", "").substring(0, 24);
                        connectOnline(code, true);
                    } else {
                        EditText input = new EditText(this);
                        input.setSingleLine(true);
                        input.setHint("24–48 character room code");
                        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(48)});
                        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                        new AlertDialog.Builder(this)
                                .setTitle("JOIN ROOM")
                                .setView(input)
                                .setPositiveButton("CONNECT", (joinDialog, which) ->
                                        connectOnline(input.getText().toString().trim(), false))
                                .setNegativeButton("CANCEL", null)
                                .show();
                    }
                })
                .setNegativeButton("CANCEL", null)
                .show();
    }

    private void startNearbyFlow(boolean host) {
        pendingNearbyHost = host;
        String[] permissions = nearbyPermissions();
        List<String> missing = new java.util.ArrayList<>();
        for (String permission : permissions) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) missing.add(permission);
        }
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[0]), NEARBY_PERMISSION_REQUEST);
            return;
        }
        beginNearbyRoom(host);
    }

    private String[] nearbyPermissions() {
        List<String> permissions = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            permissions.add(Manifest.permission.BLUETOOTH_SCAN);
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT);
            permissions.add(Manifest.permission.BLUETOOTH_ADVERTISE);
            if (Build.VERSION.SDK_INT <= 32) {
                permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
                permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
            }
        } else if (Build.VERSION.SDK_INT >= 29) {
            permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
            permissions.add(Manifest.permission.ACCESS_FINE_LOCATION);
        } else {
            permissions.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.NEARBY_WIFI_DEVICES);
        if (Build.VERSION.SDK_INT >= 37) permissions.add("android.permission.ACCESS_LOCAL_NETWORK");
        return permissions.toArray(new String[0]);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != NEARBY_PERMISSION_REQUEST) return;
        boolean granted = grantResults.length > 0;
        for (int result : grantResults) granted &= result == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            showNetworkInfo("PERMISSION NEEDED",
                    "Nearby play needs Bluetooth and nearby-device permissions to find and connect to another phone.");
            return;
        }
        beginNearbyRoom(pendingNearbyHost);
    }

    private void beginNearbyRoom(boolean host) {
        closeNetworkResources();
        final long attempt = networkAttempt;
        networkKind = "nearby";
        networkHost = host;
        networkGame = false;
        connectionDialog = new AlertDialog.Builder(this)
                .setTitle(host ? "HOSTING NEARBY" : "FINDING PLAYER")
                .setMessage("Starting nearby connection…")
                .setNegativeButton("CANCEL", (dialog, which) -> leaveNetwork())
                .setCancelable(false)
                .create();
        connectionDialog.show();
        nearbyRoom = new NearbyRoom(this, new NearbyRoom.Listener() {
            @Override public void onStatus(String message) {
                runOnUiThread(() -> {
                    if (attempt == networkAttempt) setConnectionStatus(message);
                });
            }

            @Override public void onEndpointFound(String endpointId, String name) {
                runOnUiThread(() -> {
                    if (attempt != networkAttempt) return;
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("NEARBY PLAYER FOUND")
                            .setMessage("Connect to " + name + "?\n\nYou will verify the connection code before joining.")
                            .setPositiveButton("CONNECT", (dialog, which) ->
                                    nearbyRoom.connectToEndpoint(endpointId))
                            .setNegativeButton("NOT NOW", (dialog, which) ->
                                    nearbyRoom.dismissEndpoint(endpointId))
                            .setOnCancelListener(dialog -> nearbyRoom.dismissEndpoint(endpointId))
                            .show();
                });
            }

            @Override public void onIncomingRequest(
                    String endpointId, String name, String verificationCode, boolean hosting) {
                runOnUiThread(() -> {
                    if (attempt != networkAttempt) return;
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle(hosting ? "NEARBY CHALLENGE" : "VERIFY NEARBY HOST")
                            .setMessage((hosting ? name + " wants to race." : "Connecting to " + name + ".") +
                                    "\n\nCompare this code on both phones:\n" + verificationCode +
                                    "\n\nAccept only if the codes match.")
                            .setPositiveButton("CODES MATCH", (dialog, which) ->
                                    nearbyRoom.accept(endpointId, true))
                            .setNegativeButton("DECLINE", (dialog, which) ->
                                    nearbyRoom.accept(endpointId, false))
                            .setCancelable(false)
                            .show();
                });
            }

            @Override public void onConnected(String endpointId) {
                runOnUiThread(() -> {
                    if (attempt != networkAttempt) return;
                    dismissConnectionDialog();
                    startNetworkGame("nearby", networkHost);
                });
            }

            @Override public void onDisconnected() {
                runOnUiThread(() -> {
                    if (attempt != networkAttempt) return;
                    if (networkGame) networkDisconnected("Nearby player disconnected.");
                    else setConnectionStatus("Nearby connection ended.");
                });
            }

            @Override public void onPayload(byte[] bytes) {
                runOnUiThread(() -> {
                    if (attempt == networkAttempt) handleNetworkMessage(bytes);
                });
            }
        });
        if (host) nearbyRoom.startHost();
        else nearbyRoom.findPlayer();
    }

    private void connectOnline(String roomCode, boolean host) {
        closeNetworkResources();
        if (ROOM_SERVER_URL.trim().isEmpty()) {
            showNetworkInfo("ONLINE ROOM NOT CONFIGURED",
                    "A secure WebSocket room service has not been deployed for this build. The native client is ready for a configured endpoint; no online match can connect yet.");
            return;
        }
        final long attempt = networkAttempt;
        networkKind = "online";
        networkHost = host;
        networkGame = false;
        onlineRoom = new OnlineRoom(new OnlineRoom.Listener() {
            @Override public void onStatus(String message) {
                runOnUiThread(() -> {
                    if (attempt != networkAttempt) return;
                    if (connectionDialog != null && connectionDialog.isShowing()) setConnectionStatus(message);
                    else if (!networkGame) showNetworkInfo("ONLINE ROOM", message);
                });
            }

            @Override public void onOpen() {
                if (attempt != networkAttempt || onlineRoom == null) return;
                try {
                    JSONObject hello = new JSONObject();
                    hello.put("type", "hello");
                    hello.put("name", "Player");
                    onlineRoom.send(hello);
                } catch (JSONException error) {
                    runOnUiThread(() -> showNetworkInfo("ONLINE ROOM", "Could not start the room handshake."));
                }
            }

            @Override public void onMessage(JSONObject message) {
                runOnUiThread(() -> {
                    if (attempt != networkAttempt) return;
                    String type = message.optString("type");
                    if ("ready".equals(type)) {
                        networkHost = message.optInt("player", 2) == 1;
                        dismissConnectionDialog();
                        startNetworkGame("online", networkHost);
                    } else if ("waiting".equals(type)) {
                        setConnectionStatus("Room is open. Share the code with one player:\n" + roomCode);
                    } else if ("room_error".equals(type) && !networkGame) {
                        dismissConnectionDialog();
                        closeNetworkResources();
                        showNetworkInfo("ONLINE ROOM", message.optString(
                                "message", "The room ended before the match started."));
                    } else {
                        handleNetworkMessage(message);
                    }
                });
            }

            @Override public void onClosed() {
                runOnUiThread(() -> {
                    if (attempt != networkAttempt) return;
                    if (networkGame) networkDisconnected("Online room connection closed.");
                });
            }
        });
        connectionDialog = new AlertDialog.Builder(this)
                .setTitle(host ? "CREATING ROOM" : "JOINING ROOM")
                .setMessage("Connecting securely…\nRoom code: " + roomCode)
                .setNeutralButton("COPY CODE", null)
                .setNegativeButton("CANCEL", (dialog, which) -> leaveNetwork())
                .setCancelable(false)
                .create();
        connectionDialog.show();
        connectionDialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(view -> {
            android.content.ClipboardManager clipboard = (android.content.ClipboardManager)
                    getSystemService(CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText(
                        "BunnySnipes room code", roomCode));
                setConnectionStatus("Room code copied: " + roomCode + "\nWaiting for a player…");
            }
        });
        if (!onlineRoom.connect(ROOM_SERVER_URL, roomCode)) dismissConnectionDialog();
    }

    private void setConnectionStatus(String message) {
        if (connectionDialog != null && connectionDialog.isShowing()) connectionDialog.setMessage(message);
    }

    private void dismissConnectionDialog() {
        if (connectionDialog != null) {
            connectionDialog.dismiss();
            connectionDialog = null;
        }
    }

    private void startNetworkGame(String kind, boolean host) {
        networkKind = kind;
        networkHost = host;
        networkGame = true;
        selectedMode = GameEngine.Mode.SPLIT_SCREEN;
        splitScreen = true;
        hotseat = false;
        startGame(GameEngine.Mode.SPLIT_SCREEN, true);
        state.setText((kind.equals("nearby") ? "NEARBY" : "ONLINE") +
                (host ? " • YOU ARE PLAYER 1" : " • YOU ARE PLAYER 2"));
    }

    private void handleNetworkMessage(byte[] bytes) {
        if (bytes == null || bytes.length > 16_384) return;
        try {
            handleNetworkMessage(new JSONObject(new String(bytes, java.nio.charset.StandardCharsets.UTF_8)));
        } catch (JSONException error) {
            setConnectionStatus("Received invalid match data.");
        }
    }

    private void handleNetworkMessage(JSONObject message) {
        if (!networkGame || message == null) return;
        String type = message.optString("type");
        if ("input".equals(type) && networkHost && gameView != null) {
            int player = message.optInt("player", 0);
            int x = message.optInt("x", 0), y = message.optInt("y", 0);
            if (player == 2 && Math.abs(x) + Math.abs(y) == 1) gameView.setDirection(2, x, y);
        } else if ("snapshot".equals(type) && !networkHost && gameView != null) {
            try {
                gameView.applyNetworkSnapshot(message);
                updateHudThrottled();
            } catch (JSONException error) {
                networkDisconnected("The room sent invalid game state.");
            }
        } else if ("room_error".equals(type)) {
            networkDisconnected(message.optString("message", "The room ended the match."));
        }
    }

    private void setLocalDirection(int player, int x, int y) {
        if (!networkGame) {
            if (gameView != null) gameView.setDirection(player, x, y);
            return;
        }
        int localPlayer = networkHost ? 1 : 2;
        if (player != localPlayer) return;
        if (networkHost) {
            if (gameView != null) gameView.setDirection(1, x, y);
        } else {
            try {
                JSONObject input = new JSONObject();
                input.put("type", "input");
                input.put("player", 2);
                input.put("x", x);
                input.put("y", y);
                sendNetworkMessage(input);
            } catch (JSONException error) {
                networkDisconnected("Could not send player input.");
            }
        }
    }

    private void broadcastNetworkSnapshot() {
        if (!networkGame || !networkHost || gameView == null) return;
        long now = System.currentTimeMillis();
        if (now - lastNetworkSend < 100) return;
        lastNetworkSend = now;
        try {
            JSONObject snapshot = new JSONObject();
            snapshot.put("type", "snapshot");
            snapshot.put("player1", gameView.first().snapshot());
            snapshot.put("player2", gameView.second().snapshot());
            sendNetworkMessage(snapshot);
        } catch (JSONException error) {
            networkDisconnected("Could not update the remote game.");
        }
    }

    private void sendNetworkMessage(JSONObject message) {
        if ("nearby".equals(networkKind) && nearbyRoom != null) {
            nearbyRoom.send(message.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } else if ("online".equals(networkKind) && onlineRoom != null) {
            onlineRoom.send(message);
        }
    }

    private void networkDisconnected(String message) {
        closeNetworkResources();
        networkGame = false;
        new AlertDialog.Builder(this)
                .setTitle("MATCH ENDED")
                .setMessage(message)
                .setPositiveButton("HOME", (dialog, which) -> showHome())
                .setCancelable(false)
                .show();
    }

    private void leaveNetwork() {
        dismissConnectionDialog();
        closeNetworkResources();
        networkGame = false;
        if (!isFinishing()) showHome();
    }

    private void closeNetworkResources() {
        networkAttempt++;
        if (nearbyRoom != null) {
            nearbyRoom.stop();
            nearbyRoom = null;
        }
        if (onlineRoom != null) {
            onlineRoom.close();
            onlineRoom = null;
        }
        networkKind = "";
        dismissConnectionDialog();
    }

    private void startSingle(GameEngine.Mode mode) {
        closeNetworkResources();
        networkGame = false;
        selectedMode = mode;
        splitScreen = false;
        hotseat = false;
        hotseatPlayer = 0;
        startGame(mode, false);
    }

    private void startHotseat() {
        closeNetworkResources();
        networkGame = false;
        selectedMode = GameEngine.Mode.CAMPAIGN;
        splitScreen = false;
        hotseat = true;
        hotseatPlayer = 1;
        hotseatScores = new int[2];
        hotseatNames = new String[]{"PLAYER 1", "PLAYER 2"};
        startGame(GameEngine.Mode.CAMPAIGN, false);
    }

    private void startSplitScreen() {
        closeNetworkResources();
        networkGame = false;
        selectedMode = GameEngine.Mode.SPLIT_SCREEN;
        splitScreen = true;
        hotseat = false;
        hotseatPlayer = 0;
        startGame(GameEngine.Mode.SPLIT_SCREEN, true);
    }

    private void startGame(GameEngine.Mode mode, boolean split) {
        resetRunStats();
        inGame = true;
        GameEngine first = new GameEngine(mode, split ? 10 : 14, split ? 18 : 24);
        GameEngine second = split ? new GameEngine(mode, 10, 18) : null;
        first.setLevelIntermissions(!split && !networkGame);
        if (second != null) second.setLevelIntermissions(false);
        root = column();
        root.setPadding(dp(10), dp(8), dp(10), dp(8));
        root.setBackgroundColor(INK);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(10), dp(6), dp(10), dp(8));
        header.setBackground(surface(PANEL, Color.rgb(59, 62, 52), 14));
        LinearLayout info = column();
        TextView brand = text("BUNNYSNIPES", 12, GOLD, true);
        brand.setLetterSpacing(.13f);
        hud = text("", 12, TEXT, true);
        state = text("TAP A DIRECTION TO START", 10, MUTED, true);
        info.addView(brand, matchWrap());
        info.addView(hud, matchWrap());
        info.addView(state, matchWrap());
        header.addView(info, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        pauseButton = button(networkGame ? "LEAVE" : "START",
                networkGame ? this::leaveNetwork : this::togglePause, false);
        TextView updateButton = button("UPDATE", this::checkForUpdates, false);
        updateButton.setContentDescription("Check for BunnySnipes updates");
        updateButton.setVisibility(networkGame ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams updateParams = new LinearLayout.LayoutParams(dp(64), dp(48));
        updateParams.setMargins(0, 0, dp(6), 0);
        header.addView(updateButton, updateParams);
        TextView musicButton = button("♫", this::showMusicSettings, false);
        musicButton.setContentDescription("Soundtrack settings");
        musicButton.setVisibility(networkGame ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams musicParams = new LinearLayout.LayoutParams(dp(48), dp(48));
        musicParams.setMargins(0, 0, dp(6), 0);
        header.addView(musicButton, musicParams);
        LinearLayout.LayoutParams pauseParams = new LinearLayout.LayoutParams(dp(80), dp(48));
        header.addView(pauseButton, pauseParams);
        root.addView(header, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(70)));

        FrameLayout playfield = new FrameLayout(this);
        gameView = new GameView(this, first, second, split, new GameView.Listener() {
            @Override public void onStateChanged() {
                updateHudThrottled();
                broadcastNetworkSnapshot();
            }
            @Override public void onLevelComplete(GameEngine.LevelStats stats) {
                showLevelComplete(stats);
            }
            @Override public void onGameOver() { handleGameOver(); }
        });
        if (networkGame) {
            gameView.setFixedGrid(true);
            gameView.setNetworkReplica(!networkHost);
        }
        final float[] swipeStart = new float[2];
        gameView.setOnTouchListener((v, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                swipeStart[0] = event.getX(); swipeStart[1] = event.getY();
                return true;
            }
            if (event.getAction() == android.view.MotionEvent.ACTION_MOVE) {
                float dx = event.getX() - swipeStart[0];
                float dy = event.getY() - swipeStart[1];
                if (Math.max(Math.abs(dx), Math.abs(dy)) > dp(18)) {
                    if (Math.abs(dx) > Math.abs(dy)) setLocalDirection(1, dx > 0 ? 1 : -1, 0);
                    else setLocalDirection(1, 0, dy > 0 ? 1 : -1);
                    swipeStart[0] = event.getX(); swipeStart[1] = event.getY();
                }
                return true;
            }
            return true;
        });
        playfield.addView(gameView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(playfield, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        addControls(root, split);
        setContentView(root);
        applySystemInsets(root, dp(10), dp(8), dp(10), dp(8));
        updateHud();
        musicActiveForRun = true;
        if (!gameMusicController.start()) {
            Toast.makeText(this, "The soundtrack could not be played.", Toast.LENGTH_LONG).show();
        }
    }

    private void addControls(LinearLayout parent, boolean split) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        if (split) {
            if (networkGame) addDpad(row, networkHost ? 1 : 2, true);
            else {
                addDpad(row, 1, true);
                addDpad(row, 2, true);
            }
        } else {
            addDpad(row, 1, false);
        }
        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(split ? 140 : 132)));
    }

    private void pressDirection(TextView control, int player, int x, int y) {
        control.setOnTouchListener((v, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                v.setPressed(true);
                setLocalDirection(player, x, y);
                return true;
            }
            if (event.getAction() == android.view.MotionEvent.ACTION_UP ||
                    event.getAction() == android.view.MotionEvent.ACTION_CANCEL) {
                v.setPressed(false);
                return true;
            }
            return true;
        });
    }

    private void addDpad(LinearLayout parent, int player, boolean split) {
        LinearLayout pad = column();
        pad.setGravity(Gravity.CENTER);
        if (split) {
            TextView label = text(player == 1 ? "PLAYER 1" : "PLAYER 2", 9,
                    player == 1 ? GOLD : Color.rgb(111, 211, 197), true);
            label.setGravity(Gravity.CENTER);
            pad.addView(label, new LinearLayout.LayoutParams(dp(126), dp(22)));
        }
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER);
        TextView up = button("↑", () -> setLocalDirection(player, 0, -1), true);
        pressDirection(up, player, 0, -1);
        up.setContentDescription("Move up");
        top.addView(up, new LinearLayout.LayoutParams(dp(60), dp(60)));
        pad.addView(top);
        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER);
        addDirectionButton(bottom, player, "←", -1, 0);
        addDirectionButton(bottom, player, "↓", 0, 1);
        addDirectionButton(bottom, player, "→", 1, 0);
        pad.addView(bottom);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                split ? 0 : LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT, split ? 1f : 0f);
        params.setMargins(dp(3), 0, dp(3), 0);
        parent.addView(pad, params);
    }

    private void addDirectionButton(LinearLayout parent, int player, String label, int x, int y) {
        TextView control = button(label, () -> setLocalDirection(player, x, y), true);
        pressDirection(control, player, x, y);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(60), dp(60));
        int spacing = splitScreen ? 2 : 4;
        params.setMargins(dp(spacing), 0, dp(spacing), 0);
        control.setContentDescription("Move " + directionName(x, y));
        parent.addView(control, params);
    }

    private String directionName(int x, int y) {
        if (x < 0) return "left";
        if (x > 0) return "right";
        return y < 0 ? "up" : "down";
    }

    private void updateHudThrottled() {
        long now = System.currentTimeMillis();
        if (now - lastHudUpdate < 150 || hud == null || gameView == null) return;
        lastHudUpdate = now;
        updateHud();
    }

    private void updateHud() {
        if (gameView == null || hud == null) return;
        GameEngine one = gameView.first();
        if (!networkGame && pauseButton != null) {
            pauseButton.setText(gameView.hasActiveRound() ? "PAUSE" : "START");
        }
        if (splitScreen && gameView.second() != null) {
            GameEngine two = gameView.second();
            boolean awaitingDirection = networkGame
                    ? (networkHost ? one.awaitingInput() : two.awaitingInput())
                    : one.awaitingInput() || two.awaitingInput();
            hud.setText("P1 " + one.score() + "  •  P2 " + two.score() +
                    "     " + Math.max(one.lives(), two.lives()) + " lives");
            state.setText("LEVEL " + Math.max(one.level(), two.level()) +
                    "   •   " + Math.max(one.target(), two.target()) + " BAG TARGET" +
                    "   •   TIME " + formatCountdown(Math.min(one.remainingMs(), two.remainingMs())) +
                    (awaitingDirection ?
                            "   •   TAP A DIRECTION TO START" : "") +
                    (networkGame ? (networkHost ? "   •   HOST" : "   •   GUEST") : ""));
        } else {
            if (one.mode() == GameEngine.Mode.SCORE_ATTACK) {
                GameEngine.LevelStats stats = one.levelStats();
                hud.setText(stats.bags + " POUCHES   •   " + stats.bills + " BILLS" +
                        "   •   SCORE " + one.score() + "   •   " + one.lives() + " LIVES");
                state.setText(one.awaitingInput() ? "TAP A DIRECTION TO START" :
                        "SCORE ATTACK • " + formatCountdown(one.remainingMs()));
            } else {
                String progress = one.speedRound() || one.speedRoundOver()
                        ? one.speedRoundPouches() + " POUCHES"
                        : one.levelScore() + "/" + one.target();
                hud.setText("LEVEL " + one.level() + "   •   " + progress +
                        "   •   SCORE " + one.score() + "   •   " + one.lives() + " LIVES");
                if (hotseat) {
                    state.setText("PLAYER " + hotseatPlayer + " • HOTSEAT • " +
                            formatCountdown(one.remainingMs()) +
                            (one.awaitingInput() ? " • TAP A DIRECTION TO START" : ""));
                } else {
                    String gameState = one.speedRound() ? "SPEED ROUND • " +
                                    one.speedRoundPouches() + " WHITE POUCHES" :
                            one.speedRoundOver() ? "SPEED ROUND COMPLETE • " +
                                    one.speedRoundPouches() + " POUCHES COLLECTED" :
                            one.invincible() ? "BUNNY BILL BONUS • NEXT POUCH COUNTS DOUBLE" :
                            one.awaitingInput() ? "TAP A DIRECTION TO START" :
                                    one.mode() == GameEngine.Mode.ENDURANCE ? "ENDURANCE" : "CAMPAIGN";
                    state.setText(gameState + " • " +
                            (one.speedRound() || one.speedRoundOver() ? "SPEED TIME " : "LEVEL TIME ") +
                            formatCountdown(one.remainingMs()));
                }
            }
        }
    }

    private void resetRunStats() {
        runLevels = 0;
        runBags = 0;
        runBills = 0;
        runLivesGained = 0;
        runLivesLost = 0;
        runMoves = 0;
        runMinimumMoves = 0;
        runItems = 0;
        runTargets = 0;
        runNerdBonus = 0;
        runActiveMs = 0;
        runPausedMs = 0;
        runInvincibleMs = 0;
    }

    private void showLevelComplete(GameEngine.LevelStats stats) {
        if (gameView == null || isFinishing()) return;
        runLevels++;
        runBags += stats.bags;
        runBills += stats.bills;
        runLivesGained += stats.livesGained;
        runLivesLost += stats.livesLost;
        runMoves += stats.moves;
        runMinimumMoves += stats.minimumMoves;
        if (!stats.speedRound) {
            runItems += stats.items;
            runTargets += stats.target;
        }
        runActiveMs += stats.durationMs;
        runPausedMs += stats.pausedMs;
        runInvincibleMs += stats.invincibleMs;
        String mode = gameView.first().mode().name().toLowerCase(Locale.ROOT);
        LevelStatsStore.Result local = levelStatsStore.record(mode, stats.level, stats.durationMs);
        showLevelCompleteWithOnlineStats(stats, local, null, null);
    }

    private void showLevelCompleteWithOnlineStats(GameEngine.LevelStats stats,
                                                   LevelStatsStore.Result local,
                                                   SupabaseScoreStore.LevelAverage world,
                                                   String onlineMessage) {
        if (gameView == null || isFinishing()) return;
        String mode = gameView.first().mode().name().toLowerCase(Locale.ROOT);
        if (world == null && onlineMessage == null && supabaseScoreStore.isConfigured() &&
                SupabaseScoreStore.databaseMode(mode) != null) {
            supabaseScoreStore.levelAverage(mode, stats.level,
                    new SupabaseScoreStore.Callback<SupabaseScoreStore.LevelAverage>() {
                        @Override public void onSuccess(SupabaseScoreStore.LevelAverage average) {
                            if (average == null) {
                                recordOnlineLevelTime(mode, stats, local, null,
                                        "No worldwide times recorded yet.");
                            } else {
                                recordOnlineLevelTime(mode, stats, local, average, null);
                            }
                        }
                        @Override public void onFailure(String message) {
                            recordOnlineLevelTime(mode, stats, local, null, message);
                        }
                    });
            return;
        }
        displayLevelComplete(stats, local, world,
                onlineMessage == null ? "Worldwide timing unavailable." : onlineMessage);
    }

    private void recordOnlineLevelTime(String mode, GameEngine.LevelStats stats,
                                       LevelStatsStore.Result local,
                                       SupabaseScoreStore.LevelAverage world,
                                       String lookupMessage) {
        if (!supabaseScoreStore.isConfigured() ||
                SupabaseScoreStore.databaseMode(mode) == null) {
            displayLevelComplete(stats, local, world, "Worldwide timing unavailable for this mode.");
            return;
        }
        supabaseScoreStore.recordLevelTime(mode, stats.level, stats.durationMs,
                new SupabaseScoreStore.Callback<Void>() {
                    @Override public void onSuccess(Void ignored) {
                        displayLevelComplete(stats, local, world, lookupMessage);
                    }
                    @Override public void onFailure(String message) {
                        displayLevelComplete(stats, local, world,
                                lookupMessage == null ? message : lookupMessage + " " + message);
                    }
                });
    }

    private void displayLevelComplete(GameEngine.LevelStats stats, LevelStatsStore.Result local,
                                      SupabaseScoreStore.LevelAverage world, String onlineMessage) {
        runOnUiThread(() -> {
            if (gameView == null || isFinishing()) return;
            int currentLives = gameView.first().lives();
            int accuracy = stats.target <= 0 ? 0 :
                    Math.min(100, Math.round(stats.items * 100f / stats.target));
            int routeEfficiency = stats.moves <= 0 ? 0 :
                    Math.min(100, Math.round(stats.minimumMoves * 100f / stats.moves));
            boolean localRecord = local != null && local.previousBestMs > 0 &&
                    stats.durationMs < local.previousBestMs;
            boolean worldRecord = world != null && stats.durationMs < world.bestMs;
            int nerdBonus = (localRecord ? 5 : 0) + (worldRecord ? 10 : 0);
            runNerdBonus += nerdBonus;
            long pauseSeconds = stats.pausedMs / 1000;
            long invincibleSeconds = stats.invincibleMs / 1000;
            int annoyance = Math.max(0, Math.min(100, Math.round(
                    20 + 2 * pauseSeconds + 10 * stats.livesLost + 5 * stats.missedPouches
                            - 3 * stats.bills - .5f * invincibleSeconds - nerdBonus)));
            String localAverage = local == null || local.count == 0 ? "Unavailable" :
                    formatDuration(local.averageMs) + " (n=" + local.count + ")";
            String worldAverage = world == null ? "Unavailable" :
                    formatDuration(world.averageMs) + " (n=" + world.sampleSize + ")";
            int runAccuracy = runTargets == 0 ? 0 :
                    Math.min(100, Math.round(runItems * 100f / runTargets));
            int runAnnoyance = Math.max(0, Math.min(100, Math.round(
                    20 + 2 * (runPausedMs / 1000) + 10 * runLivesLost
                            - 3 * runBills - .5f * (runInvincibleMs / 1000)
                            - runNerdBonus)));
            String levelResult = stats.speedRound
                    ? "White-tobacco pouches collected: " + stats.speedRoundPouches
                    : "Bag goal accuracy: " + accuracy + "% (" + stats.items + "/" + stats.target + ")";
            String message = (stats.speedRound ? "SPEED ROUND COMPLETE" :
                    "LEVEL " + stats.level + " COMPLETE") + "\n\n" +
                    "Level time: " + formatDuration(stats.durationMs) + "\n" +
                    "Local average: " + localAverage + "\n" +
                    "Worldwide average: " + worldAverage + "\n" +
                    levelResult + "\n" +
                    "Route efficiency: " + routeEfficiency + "%\n" +
                    "Tobacco bags: " + stats.bags + " • Bunny Bills: " + stats.bills + "\n" +
                    "Lives gained / lost: +" + stats.livesGained + " / -" + stats.livesLost + "\n" +
                    "Lives remaining: " + currentLives + "\n" +
                    "Paused: " + formatDuration(stats.pausedMs) + " • Missed pouches: " +
                    stats.missedPouches + "\n" +
                    "Bunny annoyance: " + annoyance + "% • Nerd bonus: +" + nerdBonus + "\n\n" +
                    "RUN SO FAR\n" +
                    "Levels: " + runLevels + " • Score: " + gameView.first().score() +
                    " • Lives: " + currentLives + "\n" +
                    "Active / paused: " + formatDuration(runActiveMs) + " / " +
                    formatDuration(runPausedMs) + "\n" +
                    "Bags / Bills: " + runBags + " / " + runBills + "\n" +
                    "Bag goal accuracy: " + runAccuracy + "% • Average level time: " +
                    formatDuration(runActiveMs / Math.max(1, runLevels)) + "\n" +
                    "Lives gained / lost: +" + runLivesGained + " / -" + runLivesLost + "\n" +
                    "Route efficiency: " + (runMoves == 0 ? 0 :
                    Math.min(100, Math.round(runMinimumMoves * 100f / runMoves))) + "% • " +
                    "Bunny annoyance: " + runAnnoyance + "%\n\n" +
                    "For fun only: annoyance starts at 20, adds 2 per paused second and 10 per " +
                    "life lost, then subtracts 3 per Bill, 0.5 per invincibility second, and " +
                    "5/10 for new local/world records; capped at 0–100. Pouches do not expire.";
            String note = onlineMessage;
            if (local != null && local.error != null) {
                note = note == null ? local.error : note + " " + local.error;
            }
            if (note != null && !note.isEmpty()) {
                message += "\n\nTiming note: " + note;
            }
            new AlertDialog.Builder(this)
                    .setTitle(stats.speedRound ? "SPEED ROUND COMPLETE" : "LEVEL COMPLETE")
                    .setMessage(message)
                    .setPositiveButton("NEXT LEVEL", (dialog, which) -> {
                        if (gameView != null) {
                            gameView.advanceLevel();
                            updateHud();
                        }
                    })
                    .setNegativeButton("END RUN", (dialog, which) -> showHome())
                    .setCancelable(false)
                    .show();
        });
    }

    private String formatDuration(long durationMs) {
        long seconds = Math.max(0, durationMs / 1000);
        return String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60);
    }

    private String formatCountdown(long remainingMs) {
        long seconds = (Math.max(0, remainingMs) + 999) / 1000;
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private void togglePause() {
        if (gameView == null) return;
        if (gameView.hasActiveRound()) {
            gameView.pause();
            pauseButton.setText("RESUME");
            state.setText("PAUSED • YOUR RUN IS SAFE");
        } else {
            gameView.resume();
            pauseButton.setText("PAUSE");
            updateHud();
        }
    }

    private void checkForUpdates() {
        if (updateCheckInProgress) return;
        if (inGame && !networkGame && gameView != null && gameView.hasActiveRound()) {
            gameView.pause();
            if (pauseButton != null) pauseButton.setText("RESUME");
            if (state != null) state.setText("PAUSED • YOUR RUN IS SAFE");
        }

        updateCheckInProgress = true;
        AlertDialog checking = new AlertDialog.Builder(this)
                .setTitle("CHECKING FOR UPDATES")
                .setMessage("Checking the latest stable BunnySnipes release on GitHub…")
                .setNegativeButton("CANCEL", (dialog, which) -> {
                    if (updateCall != null) updateCall.cancel();
                    updateCheckInProgress = false;
                })
                .show();
        updateCall = GitHubReleaseUpdater.checkLatest(new GitHubReleaseUpdater.CheckListener() {
            @Override public void onRelease(GitHubReleaseUpdater.Release release) {
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    if (checking.isShowing()) checking.dismiss();
                    updateCheckInProgress = false;
                    showUpdateAvailable(release);
                });
            }

            @Override public void onError(String message) {
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    if (checking.isShowing()) checking.dismiss();
                    updateCheckInProgress = false;
                    if (updateCall == null || !updateCall.isCanceled()) {
                        showNetworkInfo("UPDATE CHECK", message);
                    }
                });
            }
        });
    }

    private void showUpdateAvailable(GitHubReleaseUpdater.Release release) {
        String notes = release.notes.isEmpty() ? "No release notes were provided." : release.notes;
        String message = release.title + "  (" + release.tag + ")\n\n" + notes +
                "\n\nThe APK is checked for the BunnySnipes package, a newer version, and the " +
                "same signing certificate before Android is asked to install it.";
        new AlertDialog.Builder(this)
                .setTitle("UPDATE FOUND")
                .setMessage(message)
                .setPositiveButton("OK, DOWNLOAD", (dialog, which) -> downloadUpdate(release))
                .setNegativeButton("NOT NOW", null)
                .show();
    }

    private void downloadUpdate(GitHubReleaseUpdater.Release release) {
        File destination = new File(new File(getCacheDir(), "updates"), "BunnySnipes-Android.apk");
        LinearLayout content = column();
        content.setPadding(dp(20), dp(12), dp(20), dp(8));
        updateProgressText = text("Starting secure download…", 12, TEXT, false);
        updateProgressBar = new ProgressBar(this, null,
                android.R.attr.progressBarStyleHorizontal);
        updateProgressBar.setMax(100);
        content.addView(updateProgressText, matchWrap());
        content.addView(updateProgressBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(32)));
        updateProgressDialog = new AlertDialog.Builder(this)
                .setTitle("DOWNLOADING UPDATE")
                .setView(content)
                .setNegativeButton("CANCEL", (dialog, which) -> {
                    if (updateCall != null) updateCall.cancel();
                })
                .setCancelable(false)
                .show();
        updateCall = GitHubReleaseUpdater.download(release, destination,
                new GitHubReleaseUpdater.DownloadListener() {
                    @Override public void onProgress(long downloaded, long total) {
                        runOnUiThread(() -> {
                            if (updateProgressBar == null || updateProgressText == null) return;
                            int percent = total <= 0 ? 0 :
                                    (int) Math.min(100, downloaded * 100 / total);
                            updateProgressBar.setProgress(percent);
                            updateProgressText.setText("Downloading… " + percent + "%");
                        });
                    }

                    @Override public void onDownloaded(File apk) {
                        runOnUiThread(() -> {
                            dismissUpdateProgress();
                            if (isFinishing()) return;
                            try {
                                String version = GitHubReleaseUpdater.validateApk(MainActivity.this, apk);
                                pendingUpdateFile = apk;
                                beginUpdateInstall(version);
                            } catch (IOException error) {
                                apk.delete();
                                showNetworkInfo("UPDATE REJECTED",
                                        error.getMessage() == null
                                                ? "The downloaded APK could not be verified."
                                                : error.getMessage());
                            }
                        });
                    }

                    @Override public void onError(String message) {
                        runOnUiThread(() -> {
                            dismissUpdateProgress();
                            if (!isFinishing()) showNetworkInfo("UPDATE DOWNLOAD FAILED", message);
                        });
                    }
                });
    }

    private void beginUpdateInstall(String version) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this)
                    .setTitle("ALLOW THIS UPDATE")
                    .setMessage("BunnySnipes verified " + version +
                            ". Android needs your approval to allow installs from this app.")
                    .setPositiveButton("OPEN SETTINGS", (dialog, which) -> {
                        Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + getPackageName()));
                        try {
                            installPermissionLauncher.launch(settings);
                        } catch (ActivityNotFoundException | SecurityException error) {
                            showNetworkInfo("SYSTEM SETTING UNAVAILABLE",
                                    "Open Android settings and allow BunnySnipes to install this update source.");
                        }
                    })
                    .setNegativeButton("CANCEL", null)
                    .show();
            return;
        }
        installPendingUpdate();
    }

    private void installPendingUpdate() {
        if (pendingUpdateFile == null || !pendingUpdateFile.isFile()) {
            showNetworkInfo("UPDATE UNAVAILABLE", "The verified APK is no longer in the update cache.");
            return;
        }
        try {
            Uri apkUri = FileProvider.getUriForFile(this,
                    getPackageName() + ".updates", pendingUpdateFile);
            Intent installer = new Intent(Intent.ACTION_INSTALL_PACKAGE);
            installer.setDataAndType(apkUri, "application/vnd.android.package-archive");
            installer.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(installer);
        } catch (ActivityNotFoundException | IllegalArgumentException | SecurityException error) {
            showNetworkInfo("INSTALLER UNAVAILABLE",
                    "Android could not open the package installer for this verified APK.");
        }
    }

    private void dismissUpdateProgress() {
        if (updateProgressDialog != null && updateProgressDialog.isShowing()) {
            updateProgressDialog.dismiss();
        }
        updateProgressDialog = null;
        updateProgressBar = null;
        updateProgressText = null;
    }

    private void handleGameOver() {
        if (gameView == null || isFinishing()) return;
        if (hotseat && hotseatPlayer == 1) {
            hotseatScores[0] = gameView.first().score();
            requestPlayerName(1, () -> {
                hotseatPlayer = 2;
                state.setText("PLAYER 2 • YOUR TURN");
                gameView.startNextRun(GameEngine.Mode.CAMPAIGN, 1);
                pauseButton.setText("START");
            });
            return;
        }
        if (hotseat) {
            hotseatScores[1] = gameView.first().score();
            requestPlayerName(2, this::finishHotseat);
            return;
        }
        if (splitScreen) {
            stopRunMusic();
            int one = gameView.first().score();
            int two = gameView.second().score();
            String result = one == two ? "It's a draw." : (one > two ? "Player 1 wins." : "Player 2 wins.");
            boolean scoresSaved = true;
            if (!networkGame) {
                boolean firstSaved = scoreStore.save("split_screen", "PLAYER 1", one);
                boolean secondSaved = scoreStore.save("split_screen", "PLAYER 2", two);
                scoresSaved = firstSaved && secondSaved;
            }
            new AlertDialog.Builder(this)
                    .setTitle(networkGame ? "MATCH FINISH" : "SPLIT SCREEN FINISH")
                    .setMessage(result + "\n\nPlayer 1: " + one + "\nPlayer 2: " + two +
                            (!scoresSaved ? "\n\nLocal scores could not be saved." : ""))
                    .setPositiveButton(networkGame ? "HOME" : "PLAY AGAIN", (dialog, which) -> {
                        if (networkGame) showHome();
                        else startSplitScreen();
                    })
                    .setNegativeButton(networkGame ? "LEAVE MATCH" : "HOME",
                            (dialog, which) -> showHome())
                    .show();
            return;
        }
        showRunResult(gameView.first().mode().name().toLowerCase(Locale.ROOT),
                gameView.first().score(), "RUN OVER");
    }

    private void requestPlayerName(int player, Runnable next) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("Up to 8 characters");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        new AlertDialog.Builder(this)
                .setTitle("PLAYER " + player + " SCORE")
                .setMessage("Pass the phone, then enter a name for the leaderboard.")
                .setView(input)
                .setPositiveButton("CONTINUE", (dialog, which) -> {
                    String name = input.getText().toString().trim();
                    hotseatNames[player - 1] = name.isEmpty() ? "PLAYER " + player : name;
                    next.run();
                })
                .setCancelable(false)
                .show();
    }

    private void finishHotseat() {
        stopRunMusic();
        boolean firstSaved = scoreStore.save("hotseat", hotseatNames[0], hotseatScores[0]);
        boolean secondSaved = scoreStore.save("hotseat", hotseatNames[1], hotseatScores[1]);
        boolean scoresSaved = firstSaved && secondSaved;
        String winner = hotseatScores[0] == hotseatScores[1] ? "It's a draw." :
                hotseatScores[0] > hotseatScores[1] ? hotseatNames[0] + " wins!" : hotseatNames[1] + " wins!";
        new AlertDialog.Builder(this)
                .setTitle(scoresSaved ? "HOTSEAT COMPLETE" : "HOTSEAT COMPLETE • SAVE FAILED")
                .setMessage(winner + "\n\n" + hotseatNames[0] + ": " + hotseatScores[0] +
                        "\n" + hotseatNames[1] + ": " + hotseatScores[1] +
                        (!scoresSaved ? "\n\nOne or both local scores could not be saved." : ""))
                .setPositiveButton("PLAY AGAIN", (dialog, which) -> startHotseat())
                .setNegativeButton("HOME", (dialog, which) -> showHome())
                .show();
    }

    private void showRunResult(String mode, int score, String title) {
        stopRunMusic();
        String normalizedMode = mode.equals("score_attack") ? "score_attack" :
                mode.equals("endurance") ? "endurance" : "campaign";
        boolean qualifies = scoreStore.qualifies(normalizedMode, score);
        boolean canSubmitOnline = supabaseScoreStore.isConfigured()
                && SupabaseScoreStore.databaseMode(normalizedMode) != null;
        List<ScoreStore.Entry> scores = scoreStore.top(normalizedMode);
        StringBuilder text = new StringBuilder("Final score: ").append(score).append("\n\nTOP LOCAL SCORES\n");
        GameEngine engine = gameView.first();
        if (engine.speedRound() || engine.speedRoundOver()) {
            text.append("Speed-round white-tobacco pouches: ")
                    .append(engine.speedRoundPouches()).append("\n\n");
        }
        if (engine.mode() == GameEngine.Mode.SCORE_ATTACK) {
            GameEngine.LevelStats stats = engine.levelStats();
            text.append("Score Attack haul: ").append(stats.bags).append(" pouches • ")
                    .append(stats.bills).append(" Bunny Bills\n\n");
        }
        for (int i = 0; i < Math.min(10, scores.size()); i++) {
            ScoreStore.Entry entry = scores.get(i);
            text.append(i + 1).append(".  ").append(entry.name).append("  —  ").append(entry.score).append('\n');
        }
        if (qualifies || canSubmitOnline) {
            EditText input = new EditText(this);
            input.setSingleLine(true);
            input.setHint("Name (8 characters max)");
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8)});
            new AlertDialog.Builder(this)
                    .setTitle(title + (qualifies ? " • NEW HIGH SCORE" : " • SAVE ONLINE SCORE"))
                    .setMessage(text.toString())
                    .setView(input)
                    .setPositiveButton("SAVE", (dialog, which) -> {
                        String name = input.getText().toString().trim();
                        if (name.isEmpty()) name = "PLAYER";
                        saveScore(normalizedMode, name, score, qualifies);
                    })
                    .setNegativeButton("SKIP", (dialog, which) -> offerRestart(false))
                    .setCancelable(false)
                    .show();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle(title)
                    .setMessage(text.toString())
                    .setPositiveButton("RESTART", (dialog, which) -> startSingle(selectedMode))
                    .setNegativeButton("HOME", (dialog, which) -> showHome())
                    .show();
        }
    }

    private void offerRestart(boolean scoreSaved) {
        new AlertDialog.Builder(this)
                .setTitle(scoreSaved ? "SCORE SAVED LOCALLY" : "SCORE NOT SAVED")
                .setMessage(scoreSaved
                        ? "Your leaderboard is stored on this device."
                        : "This run was not added to the local leaderboard.")
                .setPositiveButton("RESTART", (dialog, which) -> startSingle(selectedMode))
                .setNegativeButton("HOME", (dialog, which) -> showHome())
                .show();
    }

    private void saveScore(String mode, String name, int score, boolean qualifiesLocally) {
        boolean localSaved = qualifiesLocally && scoreStore.save(mode, name, score);
        boolean canSubmitOnline = supabaseScoreStore.isConfigured()
                && SupabaseScoreStore.databaseMode(mode) != null;
        if (!canSubmitOnline) {
            offerRestart(localSaved);
            return;
        }

        AlertDialog syncing = new AlertDialog.Builder(this)
                .setTitle("SYNCING ONLINE SCORE")
                .setMessage(localSaved
                        ? "Your local score is saved. Sending it to the shared leaderboard…"
                        : "Sending your score to the shared leaderboard…")
                .setNegativeButton("CONTINUE", (dialog, which) -> offerRestart(localSaved))
                .create();
        syncing.show();
        supabaseScoreStore.submit(mode, name, score, new SupabaseScoreStore.Callback<Void>() {
            @Override public void onSuccess(Void ignored) {
                runOnUiThread(() -> {
                    if (isFinishing() || !syncing.isShowing()) return;
                    syncing.dismiss();
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("SCORE SYNCED")
                            .setMessage(localSaved
                                    ? "Saved on this device and added to the online leaderboard."
                                    : "Added to the online leaderboard. It was not a local high score.")
                            .setPositiveButton("RESTART", (dialog, which) -> startSingle(selectedMode))
                            .setNegativeButton("HOME", (dialog, which) -> showHome())
                            .show();
                });
            }

            @Override public void onFailure(String message) {
                runOnUiThread(() -> {
                    if (isFinishing() || !syncing.isShowing()) return;
                    syncing.dismiss();
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("ONLINE SAVE FAILED")
                            .setMessage((localSaved ? "Your local score is still saved. " : "") + message)
                            .setPositiveButton("RESTART", (dialog, which) -> startSingle(selectedMode))
                            .setNegativeButton("HOME", (dialog, which) -> showHome())
                            .show();
                });
            }
        });
    }

    private void showScoreboard() {
        String[] labels = {"CAMPAIGN", "SCORE ATTACK", "ENDURANCE", "HOTSEAT", "SPLIT SCREEN"};
        String[] keys = {"campaign", "score_attack", "endurance", "hotseat", "split_screen"};
        new AlertDialog.Builder(this)
                .setTitle("LOCAL LEADERBOARDS")
                .setItems(labels, (dialog, choice) -> showScoreboard(keys[choice], labels[choice]))
                .setNegativeButton("DONE", null)
                .show();
    }

    private void showScoreboard(String mode, String label) {
        List<ScoreStore.Entry> scores = scoreStore.top(mode);
        StringBuilder text = new StringBuilder(label).append(" • THIS DEVICE\n\n");
        if (scores.isEmpty()) text.append("No scores yet.");
        for (int i = 0; i < Math.min(10, scores.size()); i++) {
            ScoreStore.Entry score = scores.get(i);
            text.append(i + 1).append(".  ").append(score.name).append("  —  ").append(score.score).append('\n');
        }
        new AlertDialog.Builder(this)
                .setTitle("BUNNYSNIPES HIGH SCORES")
                .setMessage(text.toString())
                .setPositiveButton("MORE MODES", (dialog, which) -> showScoreboard())
                .setNegativeButton("DONE", null)
                .show();
    }

    private void showOnlineScoreboards() {
        String[] labels = {"CAMPAIGN", "SCORE ATTACK", "ENDURANCE"};
        String[] modes = {"campaign", "score_attack", "endurance"};
        new AlertDialog.Builder(this)
                .setTitle("ONLINE LEADERBOARD")
                .setItems(labels, (dialog, choice) -> showOnlineScoreboard(modes[choice], labels[choice]))
                .setNegativeButton("DONE", null)
                .show();
    }

    private void showOnlineScoreboard(String mode, String label) {
        AlertDialog loading = new AlertDialog.Builder(this)
                .setTitle(label + " • ONLINE")
                .setMessage("Loading scores…")
                .setNegativeButton("CANCEL", null)
                .create();
        loading.show();
        supabaseScoreStore.top(mode, new SupabaseScoreStore.Callback<List<ScoreStore.Entry>>() {
            @Override public void onSuccess(List<ScoreStore.Entry> scores) {
                runOnUiThread(() -> {
                    if (isFinishing() || !loading.isShowing()) return;
                    loading.dismiss();
                    StringBuilder text = new StringBuilder(label).append(" • ONLINE\n\n");
                    if (scores.isEmpty()) text.append("No online scores yet.");
                    for (int i = 0; i < scores.size(); i++) {
                        ScoreStore.Entry entry = scores.get(i);
                        text.append(i + 1).append(".  ").append(entry.name)
                                .append("  —  ").append(entry.score).append('\n');
                    }
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("BUNNYSNIPES HIGH SCORES")
                            .setMessage(text.toString())
                            .setPositiveButton("MORE MODES", (dialog, which) -> showOnlineScoreboards())
                            .setNegativeButton("DONE", null)
                            .show();
                });
            }

            @Override public void onFailure(String message) {
                runOnUiThread(() -> {
                    if (isFinishing() || !loading.isShowing()) return;
                    loading.dismiss();
                    showNetworkInfo("ONLINE LEADERBOARD", message);
                });
            }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        if (musicActiveForRun && !gameMusicController.start()) {
            Toast.makeText(this, "The soundtrack could not be resumed.", Toast.LENGTH_LONG).show();
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (musicActiveForRun) gameMusicController.pause();
        boolean wasNetwork = !networkKind.isEmpty();
        if (wasNetwork) {
            closeNetworkResources();
            networkGame = false;
            networkKind = "";
        }
        if (gameView != null && gameView.hasActiveRound()) {
            gameView.pause();
            if (!wasNetwork && pauseButton != null) pauseButton.setText("RESUME");
            if (state != null) state.setText(wasNetwork
                    ? "MATCH DISCONNECTED • RETURN HOME" : "PAUSED • YOUR RUN IS SAFE");
        }
    }

    @Override protected void onDestroy() {
        if (updateCall != null) updateCall.cancel();
        dismissUpdateProgress();
        if (gameView != null) gameView.pause();
        closeNetworkResources();
        stopRunMusic();
        super.onDestroy();
    }
}
