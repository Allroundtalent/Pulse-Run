package com.example.pulserun;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;

public class GameView extends SurfaceView implements Runnable {
    private static final class Platform {
        final RectF rect;
        final float minX, maxX, minY, maxY, speed;
        float vx = 0f, vy = 0f, dirX = 1f, dirY = 1f;
        Platform(RectF r) { this(r, r.left, r.left, r.top, r.top, 0f); }
        Platform(RectF r, float minX, float maxX, float minY, float maxY, float speed) {
            rect = r; this.minX = minX; this.maxX = maxX; this.minY = minY; this.maxY = maxY; this.speed = speed;
            if (maxX > minX) vx = speed;
            if (maxY > minY) vy = speed;
        }
        void update(float dt) {
            float prevLeft = rect.left, prevTop = rect.top, w = rect.width(), h = rect.height();
            if (maxX > minX && speed > 0f) {
                float nx = rect.left + dirX * speed * dt;
                if (nx < minX) { nx = minX; dirX = 1f; } else if (nx + w > maxX) { nx = maxX - w; dirX = -1f; }
                rect.offsetTo(nx, rect.top);
            }
            if (maxY > minY && speed > 0f) {
                float ny = rect.top + dirY * speed * dt;
                if (ny < minY) { ny = minY; dirY = 1f; } else if (ny + h > maxY) { ny = maxY - h; dirY = -1f; }
                rect.offsetTo(rect.left, ny);
            }
            vx = dt > 0f ? (rect.left - prevLeft) / dt : 0f;
            vy = dt > 0f ? (rect.top - prevTop) / dt : 0f;
        }
    }
    private static final class Spike {
        final RectF bounds, hitbox;
        Spike(float x, float topY, float w, float h) {
            bounds = new RectF(x, topY, x + w, topY + h);
            hitbox = new RectF(x + w * 0.18f, topY + h * 0.28f, x + w * 0.82f, topY + h);
        }
    }
    private static final class Checkpoint {
        final RectF area; final float respawnX, respawnY; boolean active = false;
        Checkpoint(float x, float bottomY, float respawnX, float respawnY) {
            area = new RectF(x, bottomY - 76f, x + 36f, bottomY); this.respawnX = respawnX; this.respawnY = respawnY;
        }
    }
    private Thread thread;
    private volatile boolean running = false;
    private final float worldHeight = 720f;
    private float worldWidth = 1280f, scale = 1f, offsetX = 0f;
    private final float playerSize = 44f, startX = 120f, startY = 420f;
    private float spawnX = startX, spawnY = startY, playerX = startX, playerY = startY, playerVx = 0f, playerVy = 0f;
    private float moveInput = 0f, facing = 1f;
    private final float runMaxSpeed = 480f, groundAccel = 3600f, groundDecel = 3800f, airAccel = 2400f, airDecel = 900f;
    private final float gravity = 2500f, fallGravityMultiplier = 1.45f, jumpVelocity = -940f;
    private boolean onGround = false, canAirDash = true;
    private Platform standingPlatform = null;
    private float coyoteTimer = 0f, coyoteTimeMax = 0.10f, jumpBufferTimer = 0f, jumpBufferMax = 0.12f;
    private float dashTimer = 0f, dashDuration = 0.16f, dashSpeed = 1250f, dashCooldown = 0f, dashCooldownMax = 0.55f;
    private int deaths = 0, wins = 0;
    private final List<Platform> platforms = Arrays.asList(
        new Platform(new RectF(0f, 620f, 520f, 720f)),
        new Platform(new RectF(620f, 560f, 940f, 720f)),
        new Platform(new RectF(1040f, 470f, 1280f, 510f), 1020f, 1400f, 470f, 470f, 150f),
        new Platform(new RectF(1500f, 420f, 1740f, 460f), 1500f, 1500f, 340f, 520f, 130f),
        new Platform(new RectF(1890f, 500f, 2320f, 720f))
    );
    private final List<Spike> spikes = Arrays.asList(new Spike(750f, 532f, 48f, 28f), new Spike(2010f, 472f, 48f, 28f));
    private final List<Checkpoint> checkpoints = Arrays.asList(
        new Checkpoint(860f, 560f, 850f, 510f),
        new Checkpoint(1930f, 500f, 1925f, 450f)
    );
    private final RectF goalRect = new RectF(2180f, 420f, 2260f, 500f);
    private final RectF leftBtn = new RectF(), rightBtn = new RectF(), jumpBtn = new RectF(), dashBtn = new RectF(), resetBtn = new RectF();
    private final Set<Integer> activeMovePointers = new HashSet<>();
    private final Paint bgPaint = new Paint(), gridPaint = new Paint(), platformPaint = new Paint(), moverPaint = new Paint();
    private final Paint spikePaint = new Paint(), cpInactivePaint = new Paint(), cpActivePaint = new Paint(), goalPaint = new Paint();
    private final Paint playerPaint = new Paint(), dashPaint = new Paint(), hudFillPaint = new Paint(), hudStrokePaint = new Paint();
    private final Paint textPaint = new Paint(), labelPaint = new Paint();
    public GameView(Context context) {
        super(context);
        bgPaint.setColor(Color.rgb(14, 17, 26)); gridPaint.setColor(Color.argb(25, 110, 190, 255)); gridPaint.setStrokeWidth(2f);
        platformPaint.setColor(Color.rgb(52, 66, 94)); moverPaint.setColor(Color.rgb(78, 128, 196)); spikePaint.setColor(Color.rgb(245, 72, 92));
        cpInactivePaint.setColor(Color.rgb(120, 140, 180)); cpActivePaint.setColor(Color.rgb(64, 224, 158)); goalPaint.setColor(Color.rgb(255, 196, 48));
        playerPaint.setColor(Color.rgb(64, 224, 158)); dashPaint.setColor(Color.rgb(92, 180, 255));
        hudFillPaint.setColor(Color.argb(120, 28, 35, 52)); hudStrokePaint.setColor(Color.argb(180, 130, 165, 220));
        hudStrokePaint.setStyle(Paint.Style.STROKE); hudStrokePaint.setStrokeWidth(3f);
        textPaint.setColor(Color.WHITE); textPaint.setTextSize(34f); textPaint.setAntiAlias(true);
        labelPaint.setColor(Color.WHITE); labelPaint.setTextSize(32f); labelPaint.setTextAlign(Paint.Align.CENTER); labelPaint.setAntiAlias(true);
    }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        scale = h / worldHeight; worldWidth = Math.max(1280f, w / scale); offsetX = (w - worldWidth * scale) * 0.5f;
        float pad = h * 0.04f, btnSize = h * 0.18f, bottomY = h - pad;
        leftBtn.set(pad, bottomY - btnSize, pad + btnSize, bottomY);
        rightBtn.set(pad + btnSize + pad * 0.6f, bottomY - btnSize, pad + btnSize * 2f + pad * 0.6f, bottomY);
        dashBtn.set(w - pad - btnSize, bottomY - btnSize, w - pad, bottomY);
        jumpBtn.set(w - pad - btnSize * 2f - pad * 0.6f, bottomY - btnSize, w - pad - btnSize - pad * 0.6f, bottomY);
        resetBtn.set(w - pad - btnSize * 1.1f, pad, w - pad, pad + btnSize * 0.65f);
    }
    @Override public void run() {
        SurfaceHolder holder = getHolder(); long lastTime = System.nanoTime();
        while (running) {
            long now = System.nanoTime(); float dt = Math.min(0.05f, (now - lastTime) / 1_000_000_000f); lastTime = now;
            update(dt);
            if (holder.getSurface().isValid()) { Canvas canvas = holder.lockCanvas(); if (canvas != null) { try { render(canvas); } finally { holder.unlockCanvasAndPost(canvas); } } }
        }
    }
    private void resetRun() { for (Checkpoint cp : checkpoints) cp.active = false; spawnX = startX; spawnY = startY; respawn(); }
    private void respawn() {
        playerX = spawnX; playerY = spawnY; playerVx = 0f; playerVy = 0f; onGround = false; standingPlatform = null;
        dashTimer = 0f; coyoteTimer = 0f; jumpBufferTimer = 0f; canAirDash = true;
    }
    private void update(float dt) {
        if (dashCooldown > 0f) dashCooldown = Math.max(0f, dashCooldown - dt);
        if (jumpBufferTimer > 0f) jumpBufferTimer = Math.max(0f, jumpBufferTimer - dt);
        if (moveInput != 0f) facing = moveInput > 0f ? 1f : -1f;
        if (onGround && standingPlatform != null) { playerX += standingPlatform.vx * dt; playerY += standingPlatform.vy * dt; }
        for (Platform p : platforms) p.update(dt);
        if (dashTimer > 0f) { dashTimer = Math.max(0f, dashTimer - dt); playerVx = facing * dashSpeed; playerVy = 0f; }
        else {
            float accel = onGround ? (moveInput != 0f ? groundAccel : groundDecel) : (moveInput != 0f ? airAccel : airDecel);
            float targetVx = moveInput * runMaxSpeed;
            playerVx = playerVx < targetVx ? Math.min(targetVx, playerVx + accel * dt) : Math.max(targetVx, playerVx - accel * dt);
            playerVy += (playerVy > 0f ? gravity * fallGravityMultiplier : gravity) * dt;
        }
        playerX = Math.max(0f, playerX + playerVx * dt);
        for (Platform p : platforms) {
            if (playerY + playerSize > p.rect.top + 2f && playerY < p.rect.bottom - 2f) {
                if (playerVx > 0f && playerX + playerSize > p.rect.left && playerX < p.rect.left) { playerX = p.rect.left - playerSize; playerVx = 0f; }
                else if (playerVx < 0f && playerX < p.rect.right && playerX + playerSize > p.rect.right) { playerX = p.rect.right; playerVx = 0f; }
            }
        }
        if (onGround) { coyoteTimer = coyoteTimeMax; canAirDash = true; } else { coyoteTimer = Math.max(0f, coyoteTimer - dt); }
        if (jumpBufferTimer > 0f && coyoteTimer > 0f && dashTimer <= 0f) { playerVy = jumpVelocity; onGround = false; standingPlatform = null; coyoteTimer = 0f; jumpBufferTimer = 0f; }
        float prevBottom = playerY + playerSize; playerY += playerVy * dt; onGround = false; standingPlatform = null;
        if (dashTimer <= 0f) {
            for (Platform p : platforms) {
                if (playerX + playerSize > p.rect.left + 2f && playerX < p.rect.right - 2f) {
                    if (playerVy >= 0f && prevBottom <= p.rect.top + 12f && playerY + playerSize >= p.rect.top) { playerY = p.rect.top - playerSize; playerVy = 0f; onGround = true; standingPlatform = p; break; }
                    else if (playerVy < 0f && playerY <= p.rect.bottom && playerY >= p.rect.top) { playerY = p.rect.bottom; playerVy = 0f; }
                }
            }
        }
        for (Checkpoint cp : checkpoints) {
            if (!cp.active && playerX + playerSize >= cp.area.left && playerX <= cp.area.right && playerY + playerSize >= cp.area.top && playerY <= cp.area.bottom) {
                cp.active = true; spawnX = cp.respawnX; spawnY = cp.respawnY;
            }
        }
        for (Spike s : spikes) {
            if (playerX + playerSize >= s.hitbox.left && playerX <= s.hitbox.right && playerY + playerSize >= s.hitbox.top && playerY <= s.hitbox.bottom) { deaths++; respawn(); return; }
        }
        if (playerX + playerSize >= goalRect.left && playerX <= goalRect.right && playerY + playerSize >= goalRect.top && playerY <= goalRect.bottom) { wins++; resetRun(); return; }
        if (playerY > worldHeight + 80f) { deaths++; respawn(); }
    }
    private void render(Canvas canvas) {
        canvas.drawRect(0f, 0f, getWidth(), getHeight(), bgPaint);
        canvas.save(); canvas.translate(offsetX, 0f); canvas.scale(scale, scale);
        float camX = Math.max(0f, playerX - worldWidth * 0.32f); canvas.translate(-camX, 0f);
        for (int gx = ((int) (camX / 80f)) * 80; gx < camX + worldWidth + 80f; gx += 80) canvas.drawLine(gx, 0f, gx, worldHeight, gridPaint);
        for (int gy = 0; gy <= (int) worldHeight; gy += 80) canvas.drawLine(camX, gy, camX + worldWidth, gy, gridPaint);
        for (Platform p : platforms) canvas.drawRoundRect(p.rect, 8f, 8f, p.speed > 0f ? moverPaint : platformPaint);
        for (Checkpoint cp : checkpoints) canvas.drawRoundRect(cp.area, 8f, 8f, cp.active ? cpActivePaint : cpInactivePaint);
        for (Spike s : spikes) drawSpike(canvas, s.bounds);
        canvas.drawRoundRect(goalRect, 10f, 10f, goalPaint);
        boolean fast = dashTimer > 0f || Math.abs(playerVx) > runMaxSpeed * 1.15f;
        canvas.drawRoundRect(new RectF(playerX, playerY, playerX + playerSize, playerY + playerSize), 10f, 10f, fast ? dashPaint : playerPaint);
        canvas.restore();
        canvas.drawText("WINS: " + wins + "   DEATHS: " + deaths, 32f, 56f, textPaint);
        drawBtn(canvas, leftBtn, "<"); drawBtn(canvas, rightBtn, ">"); drawBtn(canvas, jumpBtn, "JUMP"); drawBtn(canvas, dashBtn, "DASH"); drawBtn(canvas, resetBtn, "RST");
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        int idx = event.getActionIndex(), pointerId = event.getPointerId(idx);
        float x = event.getX(idx), y = event.getY(idx);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: case MotionEvent.ACTION_POINTER_DOWN:
                if (resetBtn.contains(x, y)) resetRun();
                else if (jumpBtn.contains(x, y)) jumpBufferTimer = jumpBufferMax;
                else if (dashBtn.contains(x, y) && dashCooldown <= 0f && dashTimer <= 0f && (onGround || canAirDash)) {
                    if (!onGround) canAirDash = false; dashTimer = dashDuration; dashCooldown = dashCooldownMax;
                } else if (leftBtn.contains(x, y) || rightBtn.contains(x, y)) { activeMovePointers.add(pointerId); recomputeMoveInput(event); }
                return true;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < event.getPointerCount(); i++) {
                    int pid = event.getPointerId(i);
                    if (leftBtn.contains(event.getX(i), event.getY(i)) || rightBtn.contains(event.getX(i), event.getY(i))) activeMovePointers.add(pid);
                    else activeMovePointers.remove(pid);
                }
                recomputeMoveInput(event); return true;
            case MotionEvent.ACTION_UP: case MotionEvent.ACTION_POINTER_UP: case MotionEvent.ACTION_CANCEL:
                activeMovePointers.remove(pointerId); recomputeMoveInput(event); return true;
            default: return super.onTouchEvent(event);
        }
    }
    private void recomputeMoveInput(MotionEvent event) {
        float dir = 0f;
        for (int i = 0; i < event.getPointerCount(); i++) {
            if (!activeMovePointers.contains(event.getPointerId(i))) continue;
            if (leftBtn.contains(event.getX(i), event.getY(i))) dir -= 1f;
            if (rightBtn.contains(event.getX(i), event.getY(i))) dir += 1f;
        }
        moveInput = Math.max(-1f, Math.min(1f, dir));
    }
    public void resume() { if (running) return; running = true; thread = new Thread(this); thread.start(); }
    public void pause() {
        running = false;
        if (thread != null) { try { thread.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } thread = null; }
    }
    private void drawSpike(Canvas canvas, RectF bounds) {
        Path path = new Path();
        path.moveTo(bounds.left, bounds.bottom);
        path.lineTo((bounds.left + bounds.right) * 0.5f, bounds.top);
        path.lineTo(bounds.right, bounds.bottom);
        path.close();
        canvas.drawPath(path, spikePaint);
    }
    private void drawBtn(Canvas canvas, RectF rect, String label) {
        canvas.drawRoundRect(rect, 16f, 16f, hudFillPaint);
        canvas.drawRoundRect(rect, 16f, 16f, hudStrokePaint);
        float textY = rect.centerY() - (labelPaint.descent() + labelPaint.ascent()) * 0.5f;
        canvas.drawText(label, rect.centerX(), textY, labelPaint);
    }
}