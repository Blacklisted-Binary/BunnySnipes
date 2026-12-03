package com.blacklistedbinary.bunnysnipes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.Choreographer;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class GameView extends View implements Choreographer.FrameCallback {
    interface Listener {
        void onStateChanged();
        void onLevelComplete(GameEngine.LevelStats stats);
        void onGameOver();
    }

    private static final int GOLD = Color.rgb(224, 179, 91);
    private static final int PAPER = Color.rgb(243, 234, 213);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF fallenBounds = new RectF();
    private final ArrayList<Smoke> smoke = new ArrayList<>();
    private final ArrayList<Spark> sparks = new ArrayList<>();
    private GameEngine first;
    private GameEngine second;
    private Listener listener;
    private Bitmap background;
    private Canvas backgroundCanvas;
    private long lastFrame;
    private long lastSmoke;
    private int lastFirstScore;
    private int lastSecondScore;
    private boolean split;
    private boolean fixedGrid;
    private boolean active = true;
    private boolean reducedMotion;
    private boolean reportedLevelComplete;
    private boolean reportedGameOver;
    private float density;

    private static final class Smoke {
        float x, y, vx, vy, radius, life;
        Smoke(float x, float y, float vx, float vy, float radius) {
            this.x = x; this.y = y; this.vx = vx; this.vy = vy; this.radius = radius; life = 1;
        }
    }

    private static final class Spark {
        float x, y, vx, vy, life;
        Spark(float x, float y, float vx, float vy) {
            this.x = x; this.y = y; this.vx = vx; this.vy = vy; life = 1;
        }
    }

    GameView(Context context, GameEngine first, GameEngine second, boolean split, Listener listener) {
        super(context);
        this.first = first;
        this.second = second;
        this.split = split;
        this.listener = listener;
        density = getResources().getDisplayMetrics().density;
        reducedMotion = Build.VERSION.SDK_INT >= 19 &&
                android.provider.Settings.Global.getFloat(
                        context.getContentResolver(),
                        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
    }

    void setListener(Listener value) { listener = value; }
    GameEngine first() { return first; }
    GameEngine second() { return second; }
    boolean isSplit() { return split; }
    void setFixedGrid(boolean value) { fixedGrid = value; }

    void setNetworkReplica(boolean value) {
        first.setNetworkReplica(value);
        if (second != null) second.setNetworkReplica(value);
    }

    void applyNetworkSnapshot(JSONObject snapshot) throws JSONException {
        first.applySnapshot(snapshot.getJSONObject("player1"));
        if (second != null) second.applySnapshot(snapshot.getJSONObject("player2"));
        invalidate();
    }

    void setDirection(int player, int x, int y) {
        engine(player).setDirection(x, y);
    }

    void pause() {
        active = false;
        first.pause();
        if (second != null) second.pause();
        invalidate();
    }

    void resume() {
        if (first.gameOver() && (second == null || second.gameOver())) return;
        active = true;
        if (!first.gameOver()) first.resume();
        if (second != null && !second.gameOver()) second.resume();
        lastFrame = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    boolean hasActiveRound() {
        return first.running() || (second != null && second.running());
    }

    void startNextRun(GameEngine.Mode mode, int player) {
        GameEngine target = engine(player);
        target.newRun(mode);
        reportedLevelComplete = false;
        reportedGameOver = false;
        lastFrame = 0;
        active = true;
        Choreographer.getInstance().postFrameCallback(this);
        invalidate();
    }

    private GameEngine engine(int player) {
        return player == 2 && second != null ? second : first;
    }

    @Override public void doFrame(long frameTimeNanos) {
        if (!active || !isAttachedToWindow()) return;
        long now = frameTimeNanos / 1_000_000L;
        long delta = lastFrame == 0 ? 0 : Math.min(50, Math.max(0, now - lastFrame));
        lastFrame = now;
        first.update(delta);
        if (second != null) second.update(delta);
        updateEffects(delta, now);
        postInvalidateOnAnimation();
        if (listener != null) listener.onStateChanged();
        if (first.levelComplete() && !reportedLevelComplete) {
            reportedLevelComplete = true;
            active = false;
            if (listener != null) listener.onLevelComplete(first.levelStats());
            return;
        }
        boolean finished = second == null
                ? first.gameOver()
                : first.gameOver() && second.gameOver();
        if (finished && !reportedGameOver) {
            reportedGameOver = true;
            active = false;
            if (listener != null) listener.onGameOver();
            return;
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    void advanceLevel() {
        first.advanceLevel();
        reportedLevelComplete = false;
        active = true;
        lastFrame = 0;
        Choreographer.getInstance().postFrameCallback(this);
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        lastFrame = 0;
        if (active) Choreographer.getInstance().postFrameCallback(this);
    }

    private void updateEffects(long delta, long now) {
        int firstScore = first.score();
        if (firstScore > lastFirstScore) burst(first, 0);
        lastFirstScore = firstScore;
        if (second != null) {
            int secondScore = second.score();
            if (secondScore > lastSecondScore) burst(second, 1);
            lastSecondScore = secondScore;
        }
        if (reducedMotion) {
            smoke.clear();
            sparks.clear();
            return;
        }
        if (now - lastSmoke > 110 && first.snake().size() >= 3 && smoke.size() < 64) {
            PointTail tail = tail(first, 0);
            float cell = cellSize(first, boardBounds(0));
            smoke.add(new Smoke(tail.x + (float) (Math.random() - .5) * cell * .08f,
                    tail.y - cell * .08f, (float) (Math.random() - .5) * 2.4f * density,
                    -(3f + (float) Math.random() * 2f) * density,
                    cell * (.22f + (float) Math.random() * .07f)));
            lastSmoke = now;
        }
        float dt = delta / 16.67f;
        for (int i = smoke.size() - 1; i >= 0; i--) {
            Smoke puff = smoke.get(i);
            puff.x += puff.vx * dt;
            puff.y += puff.vy * dt;
            puff.life -= .006f * dt;
            if (puff.life <= 0) smoke.remove(i);
        }
        for (int i = sparks.size() - 1; i >= 0; i--) {
            Spark spark = sparks.get(i);
            spark.x += spark.vx * dt;
            spark.y += spark.vy * dt;
            spark.vy += .16f * density * dt;
            spark.life -= .055f * dt;
            if (spark.life <= 0) sparks.remove(i);
        }
    }

    private static final class PointTail { float x, y; }

    private PointTail tail(GameEngine engine, int player) {
        PointTail point = new PointTail();
        RectF bounds = boardBounds(player);
        float cell = cellSize(engine, bounds);
        float originX = bounds.left + (bounds.width() - engine.columns() * cell) / 2f;
        float originY = bounds.top + (bounds.height() - engine.rows() * cell) / 2f;
        point.x = originX + (engine.renderX(engine.snake().size() - 1) + .5f) * cell;
        point.y = originY + (engine.renderY(engine.snake().size() - 1) + .5f) * cell;
        return point;
    }

    private void burst(GameEngine engine, int player) {
        RectF bounds = boardBounds(player);
        float cell = cellSize(engine, bounds);
        float x = bounds.left + (engine.foodX() + .5f) * cell;
        float y = bounds.top + (engine.foodY() + .5f) * cell;
        for (int i = 0; i < 10; i++) {
            double angle = Math.PI * 2 * i / 10;
            float speed = (2.1f + (i % 3) * .8f) * density;
            sparks.add(new Spark(x, y, (float) Math.cos(angle) * speed,
                    (float) Math.sin(angle) * speed));
        }
        while (sparks.size() > 48) sparks.remove(0);
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (width <= 0 || height <= 0) return;
        if (background != null) background.recycle();
        background = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        backgroundCanvas = new Canvas(background);
        drawBackdrop(backgroundCanvas, width, height);
        if (!fixedGrid && split) {
            int cols = Math.max(8, (int) (width * .5f / (30f * density)));
            int rows = Math.max(8, (int) (height / (30f * density)));
            first.resize(cols, rows);
            second.resize(cols, rows);
        } else if (!fixedGrid) {
            int cols = Math.max(8, (int) (width / (34f * density)));
            int rows = Math.max(8, (int) (height / (34f * density)));
            first.resize(cols, rows);
        }
    }

    private void drawBackdrop(Canvas target, int width, int height) {
        paint.setShader(new LinearGradient(0, 0, width, height,
                new int[]{Color.rgb(24, 27, 21), Color.rgb(14, 17, 14), Color.rgb(10, 13, 11)},
                null, Shader.TileMode.CLAMP));
        target.drawRect(0, 0, width, height, paint);
        paint.setShader(new RadialGradient(width * .48f, height * .38f, Math.max(width, height) * .8f,
                new int[]{Color.argb(37, 220, 166, 82), Color.argb(14, 112, 120, 74), Color.TRANSPARENT},
                null, Shader.TileMode.CLAMP));
        target.drawRect(0, 0, width, height, paint);
        paint.setShader(null);

        float step = 24f * density;
        paint.setColor(Color.argb(20, 214, 199, 157));
        paint.setStrokeWidth(Math.max(1, density));
        for (float x = 0; x < width; x += step) target.drawLine(x, 0, x, height, paint);
        for (float y = 0; y < height; y += step) target.drawLine(0, y, width, y, paint);
        for (int i = 0; i < 380; i++) {
            int px = (i * 131 + 19) % width;
            int py = (i * 79 + 41) % height;
            paint.setColor(Color.argb(8 + i % 8, 235, 220, 182));
            target.drawPoint(px, py, paint);
        }
        paint.setShader(new RadialGradient(width * .5f, height * .48f,
                Math.max(width, height) * .78f,
                new int[]{Color.TRANSPARENT, Color.argb(20, 0, 0, 0), Color.argb(145, 0, 0, 0)},
                new float[]{0f, .68f, 1f}, Shader.TileMode.CLAMP));
        target.drawRect(0, 0, width, height, paint);
        paint.setShader(null);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (background != null) canvas.drawBitmap(background, 0, 0, paint);
        if (split) {
            float mid = getWidth() / 2f;
            paint.setColor(Color.argb(130, 224, 179, 91));
            paint.setStrokeWidth(1f * density);
            canvas.drawLine(mid, 0, mid, getHeight(), paint);
            drawEngine(canvas, first, 0);
            drawEngine(canvas, second, 1);
            if (first.gameOver() || second.gameOver()) {
                if (first.gameOver()) fallenBounds.set(0, 0, mid, getHeight());
                else fallenBounds.set(mid, 0, getWidth(), getHeight());
                paint.setColor(Color.argb(178, 8, 10, 8));
                canvas.drawRect(fallenBounds, paint);
                textPaint.setColor(Color.WHITE);
                textPaint.setTextSize(12f * density);
                textPaint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                textPaint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText("OUT", fallenBounds.centerX(), fallenBounds.centerY(), textPaint);
                textPaint.setTextAlign(Paint.Align.LEFT);
            }
        } else {
            drawEngine(canvas, first, 0);
        }
        drawEffects(canvas);
        if (split) {
            drawBurnTimer(canvas, first, 0);
            drawBurnTimer(canvas, second, 1);
        } else {
            drawBurnTimer(canvas, first, 0);
        }
        if (split) {
            drawHiddenFoodCue(canvas, first, 0);
            drawHiddenFoodCue(canvas, second, 1);
        } else {
            drawHiddenFoodCue(canvas, first, 0);
        }
    }

    private void drawEngine(Canvas canvas, GameEngine engine, int player) {
        RectF bounds = boardBounds(player);
        float cell = cellSize(engine, bounds);
        float boardWidth = engine.columns() * cell;
        float boardHeight = engine.rows() * cell;
        float originX = bounds.left + (bounds.width() - boardWidth) / 2f;
        float originY = bounds.top + (bounds.height() - boardHeight) / 2f;
        canvas.save();
        canvas.clipRect(bounds);
        drawFood(canvas, originX + (engine.foodX() + .5f) * cell,
                originY + (engine.foodY() + .5f) * cell, cell, engine.foodType(),
                engine.mode() == GameEngine.Mode.SCORE_ATTACK);

        List<android.graphics.Point> segments = engine.snake();
        Path body = new Path();
        body.moveTo(originX + (engine.renderX(0) + .5f) * cell,
                originY + (engine.renderY(0) + .5f) * cell);
        for (int i = 1; i < segments.size(); i++) {
            body.lineTo(originX + (engine.renderX(i) + .5f) * cell,
                    originY + (engine.renderY(i) + .5f) * cell);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        if (engine.invincible()) {
            paint.setStrokeWidth(cell * .62f);
            paint.setColor(Color.argb(122, 105, 236, 132));
            paint.setShadowLayer(cell * .42f, 0, 0, Color.argb(184, 105, 236, 132));
            canvas.drawPath(body, paint);
            paint.clearShadowLayer();
        }
        paint.setStrokeWidth(cell * .44f);
        paint.setColor(Color.rgb(136, 118, 92));
        paint.setShadowLayer(5f * density, 0, 2f * density, Color.argb(130, 0, 0, 0));
        canvas.drawPath(body, paint);
        paint.clearShadowLayer();
        paint.setStrokeWidth(cell * .36f);
        paint.setShader(new LinearGradient(0, originY, 0, originY + engine.rows() * cell,
                new int[]{Color.rgb(255, 253, 243), Color.rgb(245, 237, 219),
                        Color.rgb(225, 212, 187), Color.rgb(185, 169, 140)},
                new float[]{0f, .28f, .7f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(body, paint);
        paint.setShader(null);
        paint.setStrokeWidth(Math.max(1.3f * density, cell * .045f));
        paint.setColor(Color.argb(115, 255, 255, 244));
        Path highlight = new Path();
        for (int i = 0; i < segments.size(); i++) {
            float x = originX + (engine.renderX(i) + .5f) * cell;
            float y = originY + (engine.renderY(i) + .5f) * cell - cell * .12f;
            if (i == 0) highlight.moveTo(x, y); else highlight.lineTo(x, y);
        }
        canvas.drawPath(highlight, paint);
        paint.setStyle(Paint.Style.FILL);

        float headX = originX + (engine.renderX(0) + .5f) * cell;
        float headY = originY + (engine.renderY(0) + .5f) * cell;
        drawFilterFace(canvas, headX, headY, cell, engine);
        drawEmber(canvas, originX + (engine.renderX(segments.size() - 1) + .5f) * cell,
                originY + (engine.renderY(segments.size() - 1) + .5f) * cell, cell);
        if (split) {
            textPaint.setTextSize(11f * density);
            textPaint.setTypeface(android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD));
            textPaint.setColor(player == 0 ? GOLD : Color.rgb(111, 211, 197));
            canvas.drawText(player == 0 ? "PLAYER 1" : "PLAYER 2", bounds.left + 12 * density,
                    bounds.top + 18 * density, textPaint);
        }
        canvas.restore();
    }

    private void drawHiddenFoodCue(Canvas canvas, GameEngine engine, int player) {
        if (engine.foodX() < 0 || engine.foodY() < 0) return;
        RectF bounds = boardBounds(player);
        float cell = cellSize(engine, bounds);
        float boardWidth = engine.columns() * cell;
        float boardHeight = engine.rows() * cell;
        float originX = bounds.left + (bounds.width() - boardWidth) / 2f;
        float originY = bounds.top + (bounds.height() - boardHeight) / 2f;
        float x = originX + (engine.foodX() + .5f) * cell;
        float y = originY + (engine.foodY() + .5f) * cell;
        boolean obscured = false;
        for (int i = 0; i < engine.snake().size(); i++) {
            float segmentX = originX + (engine.renderX(i) + .5f) * cell;
            float segmentY = originY + (engine.renderY(i) + .5f) * cell;
            if (Math.hypot(x - segmentX, y - segmentY) < cell * .62f) {
                obscured = true;
                break;
            }
        }
        if (!obscured) {
            for (Smoke puff : smoke) {
                float radius = puff.radius * (1.8f - puff.life * .4f);
                if (Math.hypot(x - puff.x, y - puff.y) <= radius + cell * .18f) {
                    obscured = true;
                    break;
                }
            }
        }
        if (!obscured) return;
        float width = engine.foodType() == GameEngine.FoodType.BILL ? cell * 1.48f : cell * .9f;
        RectF outline = new RectF(x - width / 2, y - cell * .51f,
                x + width / 2, y + cell * .51f);
        canvas.save();
        canvas.clipRect(bounds);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.5f * density, cell * .055f));
        paint.setColor(Color.rgb(114, 255, 104));
        paint.setShadowLayer(cell * .42f, 0, 0, Color.rgb(87, 255, 74));
        canvas.drawRoundRect(outline, cell * .13f, cell * .13f, paint);
        paint.clearShadowLayer();
        paint.setStrokeWidth(Math.max(1f * density, cell * .025f));
        paint.setColor(Color.argb(225, 190, 255, 165));
        outline.inset(cell * .06f, cell * .06f);
        canvas.drawRoundRect(outline, cell * .1f, cell * .1f, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.restore();
    }

    private RectF boardBounds(int player) {
        if (!split) return new RectF(0, 0, getWidth(), getHeight());
        float middle = getWidth() / 2f;
        return player == 0
                ? new RectF(0, 0, middle, getHeight())
                : new RectF(middle, 0, getWidth(), getHeight());
    }

    private float cellSize(GameEngine engine, RectF bounds) {
        float margin = 14f * density;
        return Math.max(4f * density, Math.min(
                (bounds.width() - margin * 2) / engine.columns(),
                (bounds.height() - margin * 2) / engine.rows()));
    }

    private void drawFood(Canvas canvas, float x, float y, float cell,
                          GameEngine.FoodType foodType, boolean scoreAttack) {
        if (foodType == GameEngine.FoodType.BILL) {
            RectF bill = new RectF(x - cell * .38f, y - cell * .28f,
                    x + cell * .38f, y + cell * .28f);
            paint.setColor(Color.rgb(103, 207, 123));
            paint.setShadowLayer(cell * .18f, 0, 0, Color.argb(150, 103, 207, 123));
            canvas.drawRoundRect(bill, cell * .08f, cell * .08f, paint);
            paint.clearShadowLayer();
            paint.setColor(Color.rgb(24, 68, 43));
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, cell * .035f));
            canvas.drawRoundRect(bill, cell * .08f, cell * .08f, paint);
            paint.setStyle(Paint.Style.FILL);
            textPaint.setColor(Color.rgb(24, 68, 43));
            textPaint.setTextSize(cell * .43f);
            textPaint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            textPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("$", x, y + cell * .15f, textPaint);
            textPaint.setTextAlign(Paint.Align.LEFT);
            return;
        }
        double nowS = System.nanoTime() / 1_000_000_000d;
        float bob = reducedMotion ? 0 : (float) Math.sin(nowS * 2.4) * cell * .045f;
        canvas.save();
        canvas.translate(x, y + bob);
        canvas.rotate(15f + (reducedMotion ? 0 : (float) Math.sin(nowS * 1.7) * 1.4f));
        canvas.translate(-x, -(y + bob));
        y += bob;
        RectF bag = new RectF(x - cell * .38f, y - cell * .44f,
                x + cell * .38f, y + cell * .44f);
        paint.setColor(Color.argb(120, 0, 0, 0));
        paint.setShadowLayer(cell * .22f, 0, cell * .1f, Color.argb(150, 0, 0, 0));
        canvas.drawRoundRect(bag, cell * .1f, cell * .1f, paint);
        paint.clearShadowLayer();
        boolean speedBag = foodType == GameEngine.FoodType.SPEED_BAG;
        boolean whiteTobacco = speedBag || scoreAttack;
        paint.setShader(new LinearGradient(bag.left, bag.top, bag.right, bag.bottom,
                speedBag
                        ? new int[]{Color.rgb(255, 246, 190), Color.rgb(233, 178, 70), Color.rgb(161, 103, 37)}
                        : new int[]{Color.rgb(246, 243, 222), Color.rgb(202, 211, 186), Color.rgb(143, 156, 128)},
                null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(bag, cell * .1f, cell * .1f, paint);
        paint.setShader(null);
        RectF tobacco = new RectF(bag.left + cell * .04f, y - cell * .02f,
                bag.right - cell * .04f, y + cell * .24f);
        paint.setShader(new LinearGradient(tobacco.left, tobacco.top, tobacco.left, tobacco.bottom,
                whiteTobacco
                        ? new int[]{Color.rgb(255, 255, 246), Color.rgb(218, 219, 211)}
                        : new int[]{Color.rgb(184, 128, 69), Color.rgb(107, 70, 39)},
                null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(tobacco, cell * .04f, cell * .04f, paint);
        paint.setShader(null);
        paint.setColor(whiteTobacco ? Color.argb(230, 255, 255, 245) : Color.argb(210, 242, 207, 151));
        paint.setStrokeWidth(Math.max(1f, cell * .025f));
        for (int i = 0; i < 5; i++) {
            float fiberX = bag.left + cell * (.13f + i * .09f);
            canvas.drawLine(fiberX, y + cell * .04f, fiberX + cell * .06f, y + cell * (.12f + (i % 2) * .05f), paint);
        }
        paint.setColor(Color.argb(220, 254, 255, 244));
        paint.setStrokeWidth(Math.max(1f, cell * .035f));
        canvas.drawLine(bag.left + cell * .09f, bag.top + cell * .11f,
                bag.right - cell * .09f, bag.top + cell * .11f, paint);
        for (int i = -2; i <= 2; i++) {
            float ridgeX = x + i * cell * .09f;
            paint.setColor(Color.argb(130, 80, 89, 72));
            canvas.drawLine(ridgeX, bag.top + cell * .025f, ridgeX, bag.top + cell * .16f, paint);
        }
        paint.setColor(Color.rgb(67, 75, 61));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, cell * .035f));
        canvas.drawRoundRect(bag, cell * .1f, cell * .1f, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.restore();
    }

    private void drawFilterFace(Canvas canvas, float x, float y, float cell, GameEngine engine) {
        canvas.save();
        canvas.rotate((float) Math.toDegrees(Math.atan2(engine.directionY(), engine.directionX())), x, y);
        RectF filter = new RectF(x - cell * .72f, y - cell * .18f, x + cell * .64f, y + cell * .18f);
        paint.setShadowLayer(4f * density, 0, 2f * density, Color.argb(170, 0, 0, 0));
        paint.setShader(new LinearGradient(filter.left, filter.top, filter.left, filter.bottom,
                new int[]{Color.rgb(253, 247, 225), Color.rgb(219, 194, 151), Color.rgb(161, 122, 76)},
                null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(filter, cell * .19f, cell * .19f, paint);
        paint.clearShadowLayer();
        paint.setShader(null);
        paint.setColor(Color.rgb(129, 83, 44));
        canvas.drawRect(x - cell * .22f, filter.top + 1, x - cell * .08f, filter.bottom - 1, paint);
        paint.setColor(Color.argb(220, 255, 253, 238));
        canvas.drawLine(filter.left + cell * .14f, filter.top + cell * .045f,
                x - cell * .25f, filter.top + cell * .045f, paint);
        paint.setColor(Color.rgb(48, 39, 29));
        float eye = cell * .035f;
        canvas.drawCircle(x + cell * .2f, y - cell * .07f, eye, paint);
        canvas.drawCircle(x + cell * .2f, y + cell * .07f, eye, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.2f, cell * .028f));
        Path smile = new Path();
        smile.moveTo(x + cell * .35f, y - cell * .01f);
        smile.quadTo(x + cell * .42f, y + cell * .07f, x + cell * .49f, y - cell * .01f);
        canvas.drawPath(smile, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.restore();
    }

    private void drawEmber(Canvas canvas, float x, float y, float cell) {
        glowPaint.setShader(new RadialGradient(x, y, cell * .22f,
                new int[]{Color.rgb(255, 232, 153), Color.rgb(255, 128, 49), Color.argb(0, 235, 62, 31)},
                null, Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, cell * .19f, glowPaint);
        glowPaint.setShader(null);
    }

    private void drawEffects(Canvas canvas) {
        if (!reducedMotion && first.snake().size() >= 3) {
            PointTail tail = tail(first, 0);
            float cell = cellSize(first, boardBounds(0));
            double t = System.nanoTime() / 1_000_000d;
            float sway = (float) Math.sin(t * .0028) * cell * .18f;
            float swayFar = (float) Math.sin(t * .0021 + 1.4) * cell * .34f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(Color.argb(76, 196, 202, 199));
            paint.setStrokeWidth(cell * .09f);
            Path ribbon = new Path();
            ribbon.moveTo(tail.x, tail.y - cell * .12f);
            ribbon.cubicTo(tail.x + sway, tail.y - cell * .4f,
                    tail.x + swayFar, tail.y - cell * .7f,
                    tail.x + swayFar * .65f, tail.y - cell * 1.08f);
            canvas.drawPath(ribbon, paint);
            paint.setColor(Color.argb(46, 229, 232, 229));
            paint.setStrokeWidth(cell * .035f);
            canvas.drawPath(ribbon, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        for (Smoke puff : smoke) {
            float cell = cellSize(first, boardBounds(0));
            float radius = puff.radius + (1f - puff.life) * cell * .9f;
            int a = (int) (puff.life * 102);
            glowPaint.setShader(new RadialGradient(puff.x, puff.y, radius,
                    new int[]{Color.argb(a, 225, 229, 226),
                            Color.argb((int) (a * .6f), 194, 199, 196),
                            Color.argb(0, 160, 166, 164)},
                    new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(puff.x, puff.y, radius, glowPaint);
            glowPaint.setShader(null);
            paint.setColor(Color.argb((int) (puff.life * 82), 212, 216, 213));
            canvas.drawOval(new RectF(puff.x - radius * .9f, puff.y - radius * .4f,
                    puff.x + radius * .26f, puff.y + radius * .56f), paint);
            canvas.drawOval(new RectF(puff.x - radius * .18f, puff.y - radius * .54f,
                    puff.x + radius * .86f, puff.y + radius * .3f), paint);
        }
        for (Spark spark : sparks) {
            paint.setColor(Color.argb((int) (spark.life * 235), 237, 190, 107));
            canvas.drawCircle(spark.x, spark.y, 2.2f * density, paint);
        }
    }

    private void drawBurnTimer(Canvas canvas, GameEngine engine, int player) {
        RectF bounds = boardBounds(player);
        float baseWidth = 210f * density;
        float availableWidth = bounds.width() - 16f * density;
        if (availableWidth <= 0) return;
        float scale = Math.min(1f, availableWidth / baseWidth);
        float remaining = Math.max(0f, Math.min(1f,
                (float) engine.remainingMs() / Math.max(1, engine.timerDurationMs())));
        canvas.save();
        canvas.clipRect(bounds);
        canvas.translate(bounds.left + 8f * density, bounds.top + 8f * density);
        canvas.scale(scale, scale);

        RectF panel = new RectF(0, 0, baseWidth, 40f * density);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(Color.argb(235, 15, 18, 15));
        paint.setShadowLayer(5f * density, 0, 2f * density, Color.argb(145, 0, 0, 0));
        canvas.drawRoundRect(panel, 10f * density, 10f * density, paint);
        paint.clearShadowLayer();
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density));
        paint.setColor(Color.argb(105, 226, 200, 150));
        canvas.drawRoundRect(panel, 10f * density, 10f * density, paint);
        paint.setStyle(Paint.Style.FILL);

        textPaint.setTypeface(android.graphics.Typeface.create(
                "sans-serif", android.graphics.Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(Color.rgb(211, 183, 127));
        textPaint.setTextSize(7f * density);
        String timerLabel = engine.mode() == GameEngine.Mode.SCORE_ATTACK ? "RUN" :
                engine.speedRound() || engine.speedRoundOver() ? "SPEED" : "LEVEL";
        canvas.drawText(timerLabel, 8f * density, 13f * density, textPaint);
        textPaint.setColor(Color.rgb(247, 240, 223));
        textPaint.setTextSize(14f * density);
        canvas.drawText(formatCountdown(engine.remainingMs()), 8f * density,
                30f * density, textPaint);

        float cigaretteX = 64f * density;
        float cigaretteY = 14f * density;
        float filterWidth = 24f * density;
        float cigaretteHeight = 12f * density;
        float fullPaperWidth = 112f * density;
        RectF filter = new RectF(cigaretteX, cigaretteY, cigaretteX + filterWidth,
                cigaretteY + cigaretteHeight);
        paint.setShader(new LinearGradient(filter.left, filter.top, filter.left, filter.bottom,
                new int[]{Color.rgb(237, 201, 142), Color.rgb(192, 138, 77), Color.rgb(143, 96, 56)},
                null, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(filter, 4f * density, 4f * density, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, density));
        paint.setColor(Color.rgb(129, 91, 55));
        canvas.drawRoundRect(filter, 4f * density, 4f * density, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(190, 91, 59, 34));
        canvas.drawLine(cigaretteX + filterWidth - 5f * density, filter.top + density,
                cigaretteX + filterWidth - 5f * density, filter.bottom - density, paint);

        float paperWidth = fullPaperWidth * remaining;
        float tipX = cigaretteX + filterWidth + paperWidth;
        if (paperWidth > .5f * density) {
            RectF paper = new RectF(cigaretteX + filterWidth - density, cigaretteY + density,
                    tipX, cigaretteY + cigaretteHeight - density);
            paint.setShader(new LinearGradient(paper.left, paper.top, paper.left, paper.bottom,
                    new int[]{Color.rgb(255, 253, 243), Color.rgb(238, 229, 209),
                            Color.rgb(185, 168, 137)}, null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(paper, 3f * density, 3f * density, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, density));
            paint.setColor(Color.rgb(136, 120, 95));
            canvas.drawRoundRect(paper, 3f * density, 3f * density, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(175, 255, 255, 248));
            canvas.drawLine(paper.left + 3f * density, paper.top + 2f * density,
                    paper.right - 4f * density, paper.top + 2f * density, paint);

            paint.setColor(Color.argb((int) (210 * remaining), 69, 65, 58));
            RectF ash = new RectF(tipX - 2f * density, cigaretteY + 2f * density,
                    tipX + 3f * density, cigaretteY + 9f * density);
            canvas.drawRoundRect(ash, 2f * density, 2f * density, paint);
            glowPaint.setShader(new RadialGradient(tipX + 2f * density,
                    cigaretteY + 6f * density, 8f * density,
                    new int[]{Color.rgb(255, 232, 153), Color.rgb(255, 128, 49),
                            Color.argb(0, 235, 62, 31)},
                    null, Shader.TileMode.CLAMP));
            glowPaint.setAlpha((int) (255 * Math.min(1f, remaining * 25f)));
            canvas.drawCircle(tipX + 2f * density, cigaretteY + 6f * density,
                    7f * density, glowPaint);
            glowPaint.setShader(null);
            glowPaint.setAlpha(255);

            if (!reducedMotion) {
                float phase = (System.nanoTime() % 900_000_000L) / 900_000_000f;
                for (int i = 0; i < 2; i++) {
                    float particlePhase = (phase + i * .5f) % 1f;
                    paint.setColor(Color.argb((int) (190 * (1f - particlePhase)),
                            176, 166, 145));
                    canvas.drawCircle(tipX + (3f + particlePhase * 5f) * density,
                            cigaretteY + (8f + particlePhase * 7f) * density,
                            Math.max(density, 1.4f * density * (1f - particlePhase)), paint);
                }
            }
        }
        canvas.restore();
    }

    private String formatCountdown(long remainingMs) {
        long seconds = (Math.max(0, remainingMs) + 999) / 1000;
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
    }

    @Override protected void onDetachedFromWindow() {
        Choreographer.getInstance().removeFrameCallback(this);
        if (background != null) {
            background.recycle();
            background = null;
        }
        super.onDetachedFromWindow();
    }
}
