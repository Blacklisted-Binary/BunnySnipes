package com.blacklistedbinary.bunnysnipes;

import android.graphics.Point;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

final class GameEngine {
    private static final long SCORE_ATTACK_DURATION_MS = 90_000;
    private static final int MIN_SPEED_ROUND_SECONDS = 45;
    private static final int MAX_SPEED_ROUND_SECONDS = 170;
    private static final long MAX_LEVEL_DURATION_MS = 300_000;
    private static final long MIN_LEVEL_DURATION_MS = 150_000;

    enum FoodType {
        TOBACCO, BILL, SPEED_BAG
    }

    enum Mode {
        CAMPAIGN, SCORE_ATTACK, ENDURANCE, SPLIT_SCREEN, NEARBY, ONLINE
    }

    static final class LevelStats {
        final int level;
        final int target;
        final int items;
        final int bags;
        final int bills;
        final int livesGained;
        final int livesLost;
        final int moves;
        final int minimumMoves;
        final long durationMs;
        final long pausedMs;
        final long invincibleMs;
        final int missedPouches;
        final boolean speedRound;
        final int speedRoundPouches;

        LevelStats(int level, int target, int items, int bags, int bills, int livesGained,
                   int livesLost, int moves, int minimumMoves, long durationMs, long pausedMs,
                   long invincibleMs, int missedPouches, boolean speedRound,
                   int speedRoundPouches) {
            this.level = level;
            this.target = target;
            this.items = items;
            this.bags = bags;
            this.bills = bills;
            this.livesGained = livesGained;
            this.livesLost = livesLost;
            this.moves = moves;
            this.minimumMoves = minimumMoves;
            this.durationMs = durationMs;
            this.pausedMs = pausedMs;
            this.invincibleMs = invincibleMs;
            this.missedPouches = missedPouches;
            this.speedRound = speedRound;
            this.speedRoundPouches = speedRoundPouches;
        }
    }

    private final Random random = new Random();
    private final ArrayList<Point> snake = new ArrayList<>();
    private final ArrayList<Point> previousSnake = new ArrayList<>();
    private final ArrayDeque<Point> turns = new ArrayDeque<>();
    private Mode mode;
    private int columns;
    private int rows;
    private int directionX = 1;
    private int directionY;
    private int score;
    private int level = 1;
    private int lives = 5;
    private int levelScore;
    private int target = 10;
    private int foodX;
    private int foodY;
    private FoodType foodType = FoodType.TOBACCO;
    private int bagsSinceBill;
    private int nextBillAt;
    private int pendingGrowth;
    private long remainingMs = MAX_LEVEL_DURATION_MS;
    private long speedRoundDurationMs = MAX_LEVEL_DURATION_MS;
    private int speedRoundLevel;
    private boolean speedRound;
    private boolean speedRoundOver;
    private boolean levelWasSpeedRound;
    private int speedRoundPouches;
    private long stepAccumulator;
    private boolean running;
    private boolean awaitingInput;
    private boolean gameOver;
    private boolean grew;
    private boolean networkReplica;
    private boolean levelIntermissions;
    private boolean levelComplete;
    private boolean invincible;
    private int levelBags;
    private int levelBills;
    private int levelLivesGained;
    private int levelLivesLost;
    private int levelMoves;
    private int levelMinimumMoves;
    private int foodMinimumMoves;
    private long levelElapsedMs;
    private long levelPausedMs;
    private long levelInvincibleMs;
    private long pauseStartedAt;

    GameEngine(Mode mode, int columns, int rows) {
        resize(columns, rows);
        newRun(mode);
    }

    void resize(int newColumns, int newRows) {
        columns = Math.max(8, newColumns);
        rows = Math.max(8, newRows);
        resetSnake();
        placeFood();
    }

    void newRun(Mode nextMode) {
        mode = nextMode;
        score = 0;
        level = 1;
        levelScore = 0;
        lives = 5;
        remainingMs = nextMode == Mode.SCORE_ATTACK
                ? SCORE_ATTACK_DURATION_MS : levelDurationMsFor(level);
        speedRoundLevel = 0;
        speedRound = false;
        speedRoundOver = false;
        stepAccumulator = 0;
        gameOver = false;
        levelComplete = false;
        invincible = false;
        bagsSinceBill = 0;
        nextBillAt = 5 + random.nextInt(16);
        running = false;
        awaitingInput = true;
        resetLevelStats();
        chooseTarget();
        resetSnake();
        placeFood();
    }

    private void resetLevelStats() {
        levelBags = 0;
        levelBills = 0;
        levelLivesGained = 0;
        levelLivesLost = 0;
        levelMoves = 0;
        levelMinimumMoves = 0;
        levelElapsedMs = 0;
        levelPausedMs = 0;
        levelInvincibleMs = 0;
        pauseStartedAt = 0;
        speedRound = (mode == Mode.CAMPAIGN || mode == Mode.ENDURANCE) &&
                level > 1 && level % 5 == 0 && speedRoundLevel != level;
        levelWasSpeedRound = speedRound;
        speedRoundPouches = 0;
        if (speedRound) {
            speedRoundLevel = level;
            speedRoundDurationMs = speedRoundDurationMsFor(level, random.nextDouble());
        } else {
            speedRoundDurationMs = levelDurationMsFor(level);
        }
        speedRoundOver = false;
        if (mode != Mode.SCORE_ATTACK) {
            remainingMs = speedRound ? speedRoundDurationMs : levelDurationMsFor(level);
        }
    }

    static long speedRoundDurationMsFor(int level, double randomValue) {
        double progress = Math.max(0d, Math.min(1d, (level - 5) / 95d));
        double bias = .85d + progress * .3d;
        double sample = Math.max(0d, Math.min(1d, randomValue));
        int seconds = MIN_SPEED_ROUND_SECONDS + Math.min(
                MAX_SPEED_ROUND_SECONDS - MIN_SPEED_ROUND_SECONDS,
                (int) Math.floor(Math.pow(sample, bias) *
                        (MAX_SPEED_ROUND_SECONDS - MIN_SPEED_ROUND_SECONDS + 1)));
        return seconds * 1000L;
    }

    static long levelDurationMsFor(int level) {
        int elapsedBands = (Math.max(1, level) - 1) / 10;
        return Math.max(MIN_LEVEL_DURATION_MS,
                MAX_LEVEL_DURATION_MS - elapsedBands * 60_000L);
    }

    private void chooseTarget() {
        if (speedRound) {
            target = 3;
        } else if (mode == Mode.CAMPAIGN) {
            target = 5 + random.nextInt(11);
        } else if (mode == Mode.ENDURANCE) {
            target = Math.min(30, 10 + ((level - 1) / 3) * 2);
        } else if (mode == Mode.SCORE_ATTACK) {
            target = 0;
        } else {
            target = 10;
        }
    }

    private void resetSnake() {
        snake.clear();
        previousSnake.clear();
        turns.clear();
        pendingGrowth = 0;
        int x = columns / 2;
        int y = rows / 2;
        snake.add(new Point(x, y));
        previousSnake.add(new Point(x, y));
        directionX = 1;
        directionY = 0;
        stepAccumulator = 0;
    }

    void setDirection(int x, int y) {
        if (gameOver || Math.abs(x) + Math.abs(y) != 1) return;
        if (awaitingInput) {
            directionX = x;
            directionY = y;
            awaitingInput = false;
            if (speedRoundOver) remainingMs = levelDurationMsFor(level);
            speedRoundOver = false;
            running = true;
            stepAccumulator = 0;
            return;
        }
        if (!running) return;
        Point last = turns.peekLast();
        int basisX = last == null ? directionX : last.x;
        int basisY = last == null ? directionY : last.y;
        if (basisX + x == 0 && basisY + y == 0) return;
        if (basisX == x && basisY == y) return;
        if (turns.size() < 2) turns.addLast(new Point(x, y));
    }

    void update(long deltaMs) {
        if (networkReplica || !running || gameOver) return;
        long boundedDelta = Math.max(0, Math.min(100, deltaMs));
        levelElapsedMs += boundedDelta;
        if (invincible) levelInvincibleMs += boundedDelta;
        remainingMs = Math.max(0, remainingMs - boundedDelta);
        if (remainingMs == 0) {
            if (speedRound) {
                finishSpeedRound();
                return;
            }
            gameOver = true;
            running = false;
            return;
        }
        stepAccumulator += boundedDelta;
        int ticks = 0;
        while (stepAccumulator >= movementInterval() && ticks < 3 && !gameOver) {
            long interval = movementInterval();
            stepAccumulator -= interval;
            step();
            ticks++;
        }
    }

    private void finishSpeedRound() {
        while (pendingGrowth > 0) {
            growTail();
            pendingGrowth--;
        }
        speedRound = false;
        speedRoundOver = true;
        if (lives < 20) {
            lives++;
            levelLivesGained++;
        }
        score += 15;
        int bonusLives = Math.min(2, 20 - lives);
        lives += bonusLives;
        levelLivesGained += bonusLives;
        if (levelIntermissions) {
            levelComplete = true;
            running = false;
            awaitingInput = false;
        } else {
            speedRoundOver = false;
            level++;
            levelScore = 0;
            resetLevelStats();
            chooseTarget();
            resetSnake();
            placeFood();
            awaitingInput = true;
            running = false;
        }
    }

    private int movementInterval() {
        return Math.max(58, 155 - Math.min(12, level - 1) * 8);
    }

    private void step() {
        levelMoves++;
        previousSnake.clear();
        for (Point segment : snake) previousSnake.add(new Point(segment.x, segment.y));
        Point turn = turns.pollFirst();
        if (turn != null) {
            directionX = turn.x;
            directionY = turn.y;
        }
        Point head = snake.get(0);
        int nextX = head.x + directionX;
        int nextY = head.y + directionY;
        if (invincible) {
            nextX = (nextX + columns) % columns;
            nextY = (nextY + rows) % rows;
        }
        boolean eating = nextX == foodX && nextY == foodY;
        boolean grows = eating && foodType != FoodType.BILL;
        int checkLength = grows ? snake.size() : snake.size() - 1;
        boolean collision = !invincible &&
                (nextX < 0 || nextY < 0 || nextX >= columns || nextY >= rows);
        for (int i = 0; !invincible && !collision && i < checkLength; i++) {
            Point part = snake.get(i);
            collision = part.x == nextX && part.y == nextY;
        }
        if (collision) {
            levelLivesLost++;
            lives--;
            if (lives <= 0) {
                gameOver = true;
                running = false;
                awaitingInput = false;
            } else {
                FoodType preservedFood = foodType;
                resetSnake();
                placeFood(preservedFood);
                running = false;
                awaitingInput = true;
            }
            return;
        }

        snake.add(0, new Point(nextX, nextY));
        if (eating) {
            boolean collectedBill = foodType == FoodType.BILL;
            boolean doublePouch = invincible && foodType != FoodType.BILL;
            score += collectedBill ? 1 : doublePouch ? 2 : 1;
            levelScore += collectedBill ? 0 : doublePouch ? 2 : 1;
            if (collectedBill) {
                levelBills++;
                if (lives >= 20) {
                    invincible = true;
                } else {
                    int gained = Math.min(2, 20 - lives);
                    lives += gained;
                    levelLivesGained += gained;
                }
                bagsSinceBill = 0;
                nextBillAt = 5 + random.nextInt(16);
                snake.remove(snake.size() - 1);
            } else {
                levelBags += doublePouch ? 2 : 1;
                if (speedRound) speedRoundPouches += doublePouch ? 2 : 1;
                levelMinimumMoves += foodMinimumMoves;
                bagsSinceBill += doublePouch ? 2 : 1;
                if (invincible) invincible = false;
            }
            grew = !collectedBill;
            if (mode == Mode.CAMPAIGN || mode == Mode.ENDURANCE) {
                if (!speedRound && levelScore >= target) {
                    if (lives < 20) {
                        lives++;
                        levelLivesGained++;
                    }
                    if (levelIntermissions) {
                        levelComplete = true;
                        running = false;
                        awaitingInput = false;
                    } else {
                        speedRound = false;
                        level++;
                        levelScore = 0;
                        if (mode != Mode.SCORE_ATTACK) remainingMs = levelDurationMsFor(level);
                        chooseTarget();
                    }
                }
            }
            if (doublePouch) pendingGrowth++;
            FoodType nextFood = speedRound ? FoodType.SPEED_BAG :
                    !collectedBill && bagsSinceBill >= nextBillAt ? FoodType.BILL : FoodType.TOBACCO;
            placeFood(nextFood);
            if (levelComplete && pendingGrowth > 0) {
                growTail();
                pendingGrowth--;
            }
        } else if (pendingGrowth > 0) {
            pendingGrowth--;
        } else {
            snake.remove(snake.size() - 1);
        }
    }

    private void placeFood() {
        placeFood(speedRound ? FoodType.SPEED_BAG : FoodType.TOBACCO);
    }

    private void placeFood(FoodType type) {
        foodType = type;
        if (columns <= 0 || rows <= 0) return;
        for (int attempt = 0; attempt < columns * rows; attempt++) {
            int x = random.nextInt(columns);
            int y = random.nextInt(rows);
            boolean occupied = false;
            for (Point segment : snake) {
                if (segment.x == x && segment.y == y) {
                    occupied = true;
                    break;
                }
            }
            if (!occupied) {
                foodX = x;
                foodY = y;
                Point head = snake.get(0);
                foodMinimumMoves = Math.abs(head.x - foodX) + Math.abs(head.y - foodY);
                return;
            }
        }
        foodX = -1;
        foodY = -1;
        if (!speedRound && mode != Mode.SCORE_ATTACK) {
            gameOver = true;
            running = false;
            awaitingInput = false;
        }
    }

    List<Point> snake() {
        return snake;
    }

    List<Point> previousSnake() {
        return previousSnake;
    }

    int columns() { return columns; }
    int rows() { return rows; }
    int foodX() { return foodX; }
    int foodY() { return foodY; }
    FoodType foodType() { return foodType; }
    int directionX() { return directionX; }
    int directionY() { return directionY; }
    int score() { return score; }
    int level() { return level; }
    int lives() { return lives; }
    int target() { return target; }
    int levelScore() { return levelScore; }
    boolean levelComplete() { return levelComplete; }
    boolean invincible() { return invincible; }
    boolean speedRound() { return speedRound; }
    boolean speedRoundOver() { return speedRoundOver; }
    int speedRoundPouches() { return speedRoundPouches; }
    LevelStats levelStats() {
        return new LevelStats(level, target, levelScore, levelBags, levelBills,
                levelLivesGained, levelLivesLost, levelMoves, levelMinimumMoves,
                levelElapsedMs, levelPausedMs, levelInvincibleMs, 0,
                levelWasSpeedRound, speedRoundPouches);
    }
    long remainingMs() { return remainingMs; }
    long timerDurationMs() {
        return speedRound || speedRoundOver ? speedRoundDurationMs :
                mode == Mode.SCORE_ATTACK ? SCORE_ATTACK_DURATION_MS : levelDurationMsFor(level);
    }
    long movementIntervalMs() { return movementInterval(); }
    long stepAccumulatorMs() { return stepAccumulator; }
    boolean gameOver() { return gameOver; }
    boolean awaitingInput() { return awaitingInput; }
    boolean grew() { return grew; }
    void clearGrew() { grew = false; }
    void pause() {
        if (running) pauseStartedAt = SystemClock.elapsedRealtime();
        running = false;
    }

    void resume() {
        if (!gameOver && !levelComplete) {
            if (pauseStartedAt > 0) {
                levelPausedMs += Math.max(0, SystemClock.elapsedRealtime() - pauseStartedAt);
                pauseStartedAt = 0;
            }
            awaitingInput = false;
            running = true;
        }
    }

    void setLevelIntermissions(boolean enabled) {
        levelIntermissions = enabled;
    }

    void advanceLevel() {
        if (!levelComplete || gameOver) return;
        level++;
        levelScore = 0;
        levelComplete = false;
        resetLevelStats();
        chooseTarget();
        resetSnake();
        placeFood();
        awaitingInput = true;
        running = false;
    }

    private void growTail() {
        Point tail = snake.get(snake.size() - 1);
        Point before = snake.size() > 1 ? snake.get(snake.size() - 2) :
                new Point(tail.x - directionX, tail.y - directionY);
        int x = tail.x + tail.x - before.x;
        int y = tail.y + tail.y - before.y;
        boolean occupied = false;
        for (Point segment : snake) {
            if (segment.x == x && segment.y == y) {
                occupied = true;
                break;
            }
        }
        if (x < 0 || y < 0 || x >= columns || y >= rows || occupied) {
            x = tail.x;
            y = tail.y;
        }
        snake.add(new Point(x, y));
    }

    boolean running() { return running; }
    Mode mode() { return mode; }

    void setNetworkReplica(boolean value) {
        networkReplica = value;
    }

    JSONObject snapshot() throws JSONException {
        JSONObject state = new JSONObject();
        state.put("columns", columns);
        state.put("rows", rows);
        state.put("score", score);
        state.put("level", level);
        state.put("lives", lives);
        state.put("levelScore", levelScore);
        state.put("target", target);
        state.put("foodX", foodX);
        state.put("foodY", foodY);
        state.put("foodType", foodType == FoodType.BILL ? "bill" :
                foodType == FoodType.SPEED_BAG ? "speed" : "tobacco");
        state.put("invincible", invincible);
        state.put("directionX", directionX);
        state.put("directionY", directionY);
        state.put("remainingMs", remainingMs);
        state.put("speedRound", speedRound);
        state.put("running", running);
        state.put("gameOver", gameOver);
        JSONArray body = new JSONArray();
        for (Point segment : snake) {
            JSONArray point = new JSONArray();
            point.put(segment.x);
            point.put(segment.y);
            body.put(point);
        }
        state.put("snake", body);
        return state;
    }

    void applySnapshot(JSONObject state) throws JSONException {
        if (state.getInt("columns") != columns || state.getInt("rows") != rows) {
            throw new JSONException("Room board dimensions do not match.");
        }
        int nextFoodX = state.getInt("foodX");
        int nextFoodY = state.getInt("foodY");
        String nextFoodType = state.optString("foodType", "tobacco");
        boolean nextInvincible = state.optBoolean("invincible", false);
        int nextDirectionX = state.getInt("directionX");
        int nextDirectionY = state.getInt("directionY");
        int nextScore = state.getInt("score");
        int nextLevel = state.getInt("level");
        int nextLives = state.getInt("lives");
        int nextLevelScore = state.getInt("levelScore");
        int nextTarget = state.getInt("target");
        long nextRemainingMs = state.getLong("remainingMs");
        boolean nextSpeedRound = state.optBoolean("speedRound", false);
        boolean nextRunning = state.getBoolean("running");
        boolean nextGameOver = state.getBoolean("gameOver");
        JSONArray body = state.getJSONArray("snake");
        boolean noFood = nextFoodX == -1 && nextFoodY == -1;
        if (body.length() < 1 || body.length() > columns * rows ||
                (!noFood && (nextFoodX < 0 || nextFoodY < 0 ||
                        nextFoodX >= columns || nextFoodY >= rows)) ||
                !("bill".equals(nextFoodType) || "tobacco".equals(nextFoodType) ||
                        "speed".equals(nextFoodType)) ||
                (noFood && (!nextGameOver || body.length() != columns * rows)) ||
                Math.abs(nextDirectionX) + Math.abs(nextDirectionY) != 1 ||
                nextScore < 0 || nextLevel < 1 || nextLives < 0 || nextLives > 20 ||
                nextTarget < 1 || nextTarget > 30 || nextLevelScore < 0 ||
                nextRemainingMs < 0 || nextRemainingMs > MAX_LEVEL_DURATION_MS ||
                (nextGameOver && nextRunning)) {
            throw new JSONException("Room sent an invalid snake.");
        }
        ArrayList<Point> nextSnake = new ArrayList<>();
        Set<Integer> occupied = new HashSet<>();
        for (int i = 0; i < body.length(); i++) {
            JSONArray point = body.getJSONArray(i);
            int x = point.getInt(0), y = point.getInt(1);
            int cell = y * columns + x;
            if (x < 0 || y < 0 || x >= columns || y >= rows ||
                    !occupied.add(cell) ||
                    (!noFood && x == nextFoodX && y == nextFoodY)) {
                throw new JSONException("Room sent an invalid snake position.");
            }
            nextSnake.add(new Point(x, y));
        }
        previousSnake.clear();
        for (Point segment : snake) previousSnake.add(new Point(segment.x, segment.y));
        snake.clear();
        snake.addAll(nextSnake);
        foodX = nextFoodX;
        foodY = nextFoodY;
        foodType = "bill".equals(nextFoodType) ? FoodType.BILL :
                "speed".equals(nextFoodType) ? FoodType.SPEED_BAG : FoodType.TOBACCO;
        invincible = nextInvincible;
        directionX = nextDirectionX;
        directionY = nextDirectionY;
        score = nextScore;
        level = nextLevel;
        lives = nextLives;
        levelScore = nextLevelScore;
        target = nextTarget;
        remainingMs = nextRemainingMs;
        speedRound = nextSpeedRound;
        if (speedRound) speedRoundLevel = nextLevel;
        running = nextRunning;
        awaitingInput = !nextRunning && !nextGameOver;
        gameOver = nextGameOver;
    }

    float interpolationProgress() {
        return running ? Math.min(1f, (float) stepAccumulator / movementInterval()) : 1f;
    }

    float renderX(int index) {
        Point current = snake.get(index);
        Point previous = index < previousSnake.size() ? previousSnake.get(index) : current;
        return previous.x + (current.x - previous.x) * interpolationProgress();
    }

    float renderY(int index) {
        Point current = snake.get(index);
        Point previous = index < previousSnake.size() ? previousSnake.get(index) : current;
        return previous.y + (current.y - previous.y) * interpolationProgress();
    }
}
