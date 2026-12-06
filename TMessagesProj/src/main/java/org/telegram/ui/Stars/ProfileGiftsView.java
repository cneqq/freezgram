package org.telegram.ui.Stars;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.ui.Stars.StarsController.findAttribute;

import android.animation.TimeInterpolator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RenderNode;
import android.os.Build;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ImageReceiver;
import app.exteraless.appearance.AppearanceConfig;

import org.telegram.messenger.LiteMode;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.ButtonBounce;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.ProfileMusicPulse;
import org.telegram.ui.Components.ProfileActionsView;
import org.telegram.ui.ProfileActivity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Consumer;

public class ProfileGiftsView extends View implements NotificationCenter.NotificationCenterDelegate {

    private final int currentAccount;
    private final long dialogId;
    private final View avatarContainer;
    private final ProfileActivity.AvatarImageView avatarImage;
    private final Theme.ResourcesProvider resourcesProvider;

    private boolean active = true;
    public void setActive(boolean f) {
        this.active = f;
        if (!f) {
            finishBubbleGesture();
        }
        invalidate();
    }

    public ProfileGiftsView(Context context, int currentAccount, long dialogId, @NonNull View avatarContainer, ProfileActivity.AvatarImageView avatarImage, Theme.ResourcesProvider resourcesProvider) {
        super(context);

        this.currentAccount = currentAccount;
        this.dialogId = dialogId;

        this.avatarContainer = avatarContainer;
        this.avatarImage = avatarImage;

        this.resourcesProvider = resourcesProvider;
    }

    public float expandProgress, collapseProgress;
    public boolean isOpening;

    public void setExpandProgress(float progress) {
        if (this.expandProgress != progress) {
            this.expandProgress = progress;
            invalidate();
        }
    }

    public void setCollapseProgress(float progress, boolean isOpening) {
        this.isOpening = isOpening;
        float newProgress = Utilities.clamp01((progress - 0.3f) / 0.7f);
        if (this.collapseProgress != newProgress) {
            this.collapseProgress = newProgress;
            invalidate();
        }
    }

    private float actionBarProgress;

    public void setActionBarActionMode(float progress) {
//        if (Theme.isCurrentThemeDark()) {
//            return;
//        }
        actionBarProgress = progress;
        invalidate();
    }


    private float left, right, cy;
    private float expandY, maxExpandY;
    private final AnimatedFloat rightAnimated = new AnimatedFloat(this, 0, 350, CubicBezierInterpolator.EASE_OUT_QUINT);

    public void setBounds(float left, float right, float cy, boolean animated, int maxExpandY) {
        boolean changed = Math.abs(left - this.left) > 0.1f || Math.abs(right - this.right) > 0.1f || Math.abs(cy - this.cy) > 0.1f;
        this.left = left;
        this.right = right;
        if (!animated) {
            this.rightAnimated.set(this.right, true);
        }
        this.cy = cy;
        this.maxExpandY = maxExpandY + cy;
        if (changed) {
            invalidate();
        }
    }

    public void setExpandCoords(float y) {
        this.expandY = y;
        invalidate();
    }

    private float progressToInsets = 1f;

    public void setProgressToStoriesInsets(float progressToInsets) {
        if (this.progressToInsets == progressToInsets) {
            return;
        }
        this.progressToInsets = progressToInsets;
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();

        NotificationCenter.getInstance(currentAccount).addWeakObserver(this, NotificationCenter.starUserGiftsLoaded);

        for (Gift gift : gifts) {
            gift.emojiDrawable.addView(this);
        }

        update();
    }

    @Override
    protected void onDetachedFromWindow() {
        finishBubbleGesture();
        lastBubbleFrame = 0;
        super.onDetachedFromWindow();

        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.starUserGiftsLoaded);

        for (Gift gift : gifts) {
            gift.emojiDrawable.removeView(this);
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.starUserGiftsLoaded) {
            if ((long) args[0] == dialogId) {
                update();
            }
        }
    }

    public final class Gift {

        public final long id;
        public final TLRPC.Document document;
        public final long documentId;
        public final int color;
        public final String slug;
        private StarsReactionsSheet.Particles particles;
        private float offsetX, offsetY, velocityX, velocityY;
        private float lift, liftVelocity;
        private float bubbleCenterX, bubbleCenterY, bubbleScale, bubbleAlpha, bubblePulse;
        private boolean returning;
        private float orbitX, orbitY, orbitDepth, orbitZ, orbitAngle;
        private OrbitRing orbitRing;
        private RadialGradient bubbleTint;
        private RadialGradient avatarTint;
        private float avatarGlintX, avatarGlintY, avatarGlintAlpha;
        private final float[] glintX = new float[7];
        private final float[] glintY = new float[7];
        private final long[] glintTime = new long[7];
        private int nextGlint;
        private long lastGlint;

        public int position = -1;

        public Gift(TL_stars.TL_starGiftUnique gift) {
            id = gift.id;
            document = gift.getDocument();
            documentId = document == null ? 0 : document.id;
            final TL_stars.starGiftAttributeBackdrop backdrop = findAttribute(gift.attributes, TL_stars.starGiftAttributeBackdrop.class);
            color = backdrop == null ? 0xff849ab8 : backdrop.center_color | 0xFF000000;
            slug = gift.slug;
            initParticles();
        }

        public Gift(TLRPC.TL_emojiStatusCollectible status) {
            id = status.collectible_id;
            document = null;
            documentId = status.document_id;
            color = status.center_color | 0xFF000000;
            slug = status.slug;
            initParticles();
        }

        private void initParticles() {
            particles = new StarsReactionsSheet.Particles(StarsReactionsSheet.Particles.TYPE_RADIAL, 6);
            final float gsz = dp(36);
            particles.bounds.set(-gsz / 2.0f, -gsz / 2.0f, gsz / 2.0f, gsz / 2.0f);
        }

        public boolean equals(Gift b) {
            return b != null && b.id == id;
        }

        public RadialGradient gradient;
        public final Matrix gradientMatrix = new Matrix();
        public Paint gradientPaint;
        public AnimatedEmojiDrawable emojiDrawable;
        public AnimatedFloat animatedFloat;

        public final RectF bounds = new RectF();
        public final ButtonBounce bounce = new ButtonBounce(ProfileGiftsView.this);

        public void copy(Gift b) {
            gradient = b.gradient;
            emojiDrawable = b.emojiDrawable;
            gradientPaint = b.gradientPaint;
            animatedFloat = b.animatedFloat;
            particles = b.particles;
            position = b.position;
            offsetX = b.offsetX;
            offsetY = b.offsetY;
            velocityX = b.velocityX;
            velocityY = b.velocityY;
            returning = b.returning;
            bubbleTint = b.bubbleTint;
        }

        private void drawBubbleTrail(Canvas canvas, float x, float y, float scale, float alpha, long now) {
            final float reflectionX = x - dpf2(17) * scale;
            final float reflectionY = y - dpf2(16) * scale;
            if (now - lastGlint >= 100) {
                glintX[nextGlint] = reflectionX;
                glintY[nextGlint] = reflectionY;
                glintTime[nextGlint] = now;
                nextGlint = (nextGlint + 1) % glintTime.length;
                lastGlint = now;
            }
            for (int i = 0; i < glintTime.length; i++) {
                final long age = now - glintTime[i];
                if (glintTime[i] == 0 || age >= 700) continue;
                final float fade = 1f - age / 700f;
                final float distance = (float) Math.hypot(reflectionX - glintX[i], reflectionY - glintY[i]);
                final float visibility = alpha * fade * Utilities.clamp01(distance / dpf2(5));
                glintPaint.setColor(color);
                glintPaint.setAlpha(Math.round(visibility * 70));
                canvas.drawCircle(glintX[i], glintY[i], dpf2(4) * fade, glintPaint);
                glintPaint.setColor(0xffffffff);
                glintPaint.setAlpha(Math.round(visibility * 135));
                canvas.drawCircle(glintX[i], glintY[i], dpf2(1.3f) * fade, glintPaint);
            }
        }

        private void drawBubble(Canvas canvas, float cx, float cy, float scale, float alpha, float phase, boolean effects, float pulse) {
            final float radius = dpf2(23);
            final float pullLimit = radius * .26f;
            final float pullX = effects ? Utilities.clamp(-velocityX * .025f, pullLimit, -pullLimit) : 0f;
            final float pullY = effects ? Utilities.clamp(-velocityY * .025f, pullLimit, -pullLimit) : 0f;
            buildBubbleOutline(radius, phase, pullX, pullY);
            bubbleOutline.computeBounds(bounds, true);
            bounds.set(cx + bounds.left * scale, cy + bounds.top * scale,
                    cx + bounds.right * scale, cy + bounds.bottom * scale);
            if (effects) {
                drawBubbleLens(canvas, cx, cy, radius * scale, alpha);
            }
            if (effects && bubbleTint == null) {
                bubbleTint = new RadialGradient(-radius * .26f, -radius * .33f, radius * 1.4f,
                        new int[]{0x33ffffff, (color & 0xffffff) | 0x45000000, (color & 0xffffff) | 0x9f000000},
                        new float[]{0f, .57f, 1f}, Shader.TileMode.CLAMP);
            }
            canvas.save();
            canvas.translate(cx, cy);
            canvas.scale(scale, scale);
            bubblePaint.setShader(effects ? bubbleTint : null);
            bubblePaint.setColor(effects ? 0xffffffff : color);
            bubblePaint.setAlpha(Math.round(alpha * (effects ? 255 : 96)));
            canvas.drawPath(bubbleOutline, bubblePaint);
            bubblePaint.setShader(null);
            if (effects && pulse > .001f) {
                bubblePaint.setColor(color);
                bubblePaint.setAlpha(Math.round(alpha * Math.min(42f, pulse * 270f)));
                canvas.drawPath(bubbleOutline, bubblePaint);
            }

            bubbleRimPaint.setAlpha(Math.round(alpha * (effects ? 76 + 200f * pulse : 50)));
            canvas.drawPath(bubbleOutline, bubbleRimPaint);
            if (effects) {
                bubbleRimPaint.setAlpha(Math.round(alpha * 170));
                final float shimmer = 10f * (float) Math.sin(phase);
                canvas.drawArc(-radius * .77f, -radius * .77f, radius * .77f, radius * .77f,
                        210 + shimmer, 51, false, bubbleRimPaint);
                bubbleRimPaint.setAlpha(Math.round(alpha * 95));
                canvas.drawArc(-radius * .83f, -radius * .83f, radius * .83f, radius * .83f,
                        22 + shimmer, 35, false, bubbleRimPaint);
            }
            drawEmoji(canvas, alpha, dp(28));
            canvas.restore();
        }

        private void drawEmoji(Canvas canvas, float alpha, int size) {
            if (emojiDrawable != null) {
                emojiDrawable.setBounds(-size / 2, -size / 2, size / 2, size / 2);
                emojiDrawable.setAlpha(Math.round(255 * alpha));
                emojiDrawable.draw(canvas);
            }
        }

        public void draw(
                Canvas canvas,
                float cx, float cy,
                float ascale, float rotate,
                float alpha,
                boolean effects
        ) {
            if (alpha <= 0.0f) return;
            final float gsz = dp(45);
            bounds.set(cx - gsz / 2, cy - gsz / 2, cx + gsz / 2, cy + gsz / 2);
            canvas.save();
            canvas.translate(cx, cy);
            canvas.rotate(rotate);
            final float scale = ascale * bounce.getScale(0.1f);
            canvas.scale(scale, scale);
            if (effects) {
                particles.process();
                particles.draw(canvas, color, alpha);
                if (gradientPaint != null) {
                    gradientPaint.setAlpha((int) (0xFF * alpha));
                    canvas.drawRect(-gsz / 2.0f, -gsz / 2.0f, gsz / 2.0f, gsz / 2.0f, gradientPaint);
                }
            }
            drawEmoji(canvas, alpha, dp(24));
            canvas.restore();
        }
    }

    private StarsController.GiftsList list;

    public final ArrayList<Gift> oldGifts = new ArrayList<>();
    public final ArrayList<Gift> gifts = new ArrayList<>();
    public final HashSet<Long> giftIds = new HashSet<>();
    public int maxCount;

    public void update() {
        if (!MessagesController.getInstance(currentAccount).config.enableGiftsInProfile.get()) {
            return;
        }

        maxCount = MessagesController.getInstance(currentAccount).config.stargiftsPinnedToTopLimit.get();
        finishBubbleGesture();
        oldGifts.clear();
        oldGifts.addAll(gifts);
        gifts.clear();
        bubbleDrawOrder.clear();
        giftIds.clear();

        final TLRPC.EmojiStatus emojiStatus;
        if (dialogId >= 0) {
            final TLRPC.User user = MessagesController.getInstance(currentAccount).getUser(dialogId);
            emojiStatus = user == null ? null : user.emoji_status;
        } else {
            final TLRPC.User chat = MessagesController.getInstance(currentAccount).getUser(-dialogId);
            emojiStatus = chat == null ? null : chat.emoji_status;
        }
        if (emojiStatus instanceof TLRPC.TL_emojiStatusCollectible) {
            giftIds.add(((TLRPC.TL_emojiStatusCollectible) emojiStatus).collectible_id);
        }
        list = StarsController.getInstance(currentAccount).getProfileGiftsList(dialogId);
        if (list != null) {
            for (int i = 0; i < list.gifts.size(); i++) {
                final TL_stars.SavedStarGift savedGift = list.gifts.get(i);
                if (!savedGift.unsaved && savedGift.pinned_to_top && savedGift.gift instanceof TL_stars.TL_starGiftUnique) {
                    final Gift gift = new Gift((TL_stars.TL_starGiftUnique) savedGift.gift);
                    if (!giftIds.contains(gift.id)) {
                        gifts.add(gift);
                        giftIds.add(gift.id);
                    }
                }
            }
        }

        boolean changed = false;
        if (gifts.size() != oldGifts.size()) {
            changed = true;
        } else for (int i = 0; i < gifts.size(); i++) {
            if (!gifts.get(i).equals(oldGifts.get(i))) {
                changed = true;
                break;
            }
        }

        for (int i = 0; i < gifts.size(); i++) {
            final Gift g = gifts.get(i);
            Gift oldGift = null;
            for (int j = 0; j < oldGifts.size(); ++j) {
                if (oldGifts.get(j).id == g.id) {
                    oldGift = oldGifts.get(j);
                    break;
                }
            }

            if (oldGift != null) {
                g.copy(oldGift);
            } else {
                g.gradient = new RadialGradient(0, 0, dp(22.5f), new int[]{g.color, Theme.multAlpha(g.color, 0.0f)}, new float[]{0, 1}, Shader.TileMode.CLAMP);
                g.gradientPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                g.gradientPaint.setShader(g.gradient);
                if (g.document != null) {
                    g.emojiDrawable = AnimatedEmojiDrawable.make(currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES, g.document);
                } else {
                    g.emojiDrawable = AnimatedEmojiDrawable.make(currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES, g.documentId);
                }
                final boolean orbit = AppearanceConfig.profileV2();
                g.animatedFloat = new AnimatedFloat(this, 0, orbit ? ORBIT_PRESENCE_DURATION_MS : 320,
                        orbit ? ProfileGiftsView::orbitPresence : null);
                g.animatedFloat.force(0.0f);
                if (isAttachedToWindow()) {
                    g.emojiDrawable.addView(this);
                }
            }
        }

        List<Integer> positions = new ArrayList<>();
        for (int i = 0; i < maxCount; i++) {
            positions.add(i);
        }

        for (int i = 0; i < oldGifts.size(); i++) {
            final Gift g = oldGifts.get(i);
            Gift newGift = null;
            for (int j = 0; j < gifts.size(); ++j) {
                if (gifts.get(j).id == g.id) {
                    newGift = gifts.get(j);
                    break;
                }
            }
            if (newGift == null) {
                g.emojiDrawable.removeView(this);
                g.emojiDrawable = null;
                g.gradient = null;
            } else {
                positions.remove((Object) g.position);
            }
        }

        if (!positions.isEmpty()) {
            BagRandomizer<Integer> bagRandomizer = new BagRandomizer<>(positions);
            for (int i = 0; i < gifts.size(); ++i) {
                final Gift g = gifts.get(i);
                if (g.position == -1) {
                    g.position = bagRandomizer.next();
                }
            }
        }

        if (changed)
            invalidate();
    }

    private final TimeInterpolator giftCollapseXInterpolator = new DecelerateInterpolator();
    private final TimeInterpolator giftCollapseYInterpolator = new LinearInterpolator();

    private final Paint bubblePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint avatarGlintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF avatarGlintBounds = new RectF();
    private final Matrix avatarGlintMatrix = new Matrix();
    private final Path avatarLightClip = new Path();
    private boolean avatarGlintsVisible;
    private static final int BUBBLE_POINTS = 24;
    private static final int ORBIT_PRESENCE_DURATION_MS = 1500;
    private static final double ORBIT_DECAY_RATE = 9.5 * .5;
    private static final double ORBIT_ANGULAR_FREQUENCY = Math.sqrt(160 - ORBIT_DECAY_RATE * ORBIT_DECAY_RATE);

    // Damped unit step, using the stiffness and damping of Telegram iOS ProfileOrbit.
    private static float orbitPresence(float progress) {
        final double t = progress * ORBIT_PRESENCE_DURATION_MS / 1000;
        final double phase = ORBIT_ANGULAR_FREQUENCY * t;
        return (float) (1 - Math.exp(-ORBIT_DECAY_RATE * t)
                * (Math.cos(phase) + ORBIT_DECAY_RATE / ORBIT_ANGULAR_FREQUENCY * Math.sin(phase)));
    }
    private static final float FULL_TURN = (float) (Math.PI * 2);
    private final Path bubbleOutline = new Path();
    private final float[] bubbleX = new float[BUBBLE_POINTS];
    private final float[] bubbleY = new float[BUBBLE_POINTS];
    private ProfileMusicPulse musicPulse;

    public void setMusicPulse(ProfileMusicPulse pulse) {
        musicPulse = pulse;
        invalidate();
    }

    private long lastBubbleFrame;
    private float bubblePhase = .6f, spinVelocity, spinX;
    private long bubbleCollisionsUntil;
    private RenderNode bubbleBackdrop;
    private Consumer<Canvas> bubbleBackdropRenderer;
    private ProfileActionsView litActions;

    public void setLitActions(ProfileActionsView view) {
        litActions = view;
    }
    private boolean backdropReady;
    private final Path bubbleLensClip = new Path();

    public void setBubbleBackdropRenderer(Consumer<Canvas> renderer) {
        bubbleBackdropRenderer = renderer;
    }

    private void recordBubbleBackdrop(Canvas canvas) {
        backdropReady = false;
        final int width = getWidth(), height = Math.min(getHeight(), (int) Math.ceil(expandY + dp(72)));
        if (Build.VERSION.SDK_INT < 33 || bubbleBackdropRenderer == null
                || !canvas.isHardwareAccelerated() || width <= 0 || height <= 0) return;
        if (bubbleBackdrop == null) bubbleBackdrop = new RenderNode("Profile gift backdrop");
        bubbleBackdrop.setPosition(0, 0, width, height);
        final Canvas recording = bubbleBackdrop.beginRecording(width, height);
        try {
            bubbleBackdropRenderer.accept(recording);
            backdropReady = true;
        } finally {
            bubbleBackdrop.endRecording();
        }
    }

    private void drawBubbleLens(Canvas canvas, float x, float y, float radius, float alpha) {
        if (Build.VERSION.SDK_INT < 33 || !backdropReady || radius <= 0) return;
        final float scale = radius / dpf2(23);
        bubbleLensClip.set(bubbleOutline);
        lensMatrix.setScale(scale, scale);
        lensMatrix.postTranslate(x, y);
        bubbleLensClip.transform(lensMatrix);
        final int save = canvas.save();
        canvas.clipPath(bubbleLensClip);
        final int layer = canvas.saveLayerAlpha(x - radius * 1.5f, y - radius * 1.5f,
                x + radius * 1.5f, y + radius * 1.5f, Math.round(228f * alpha));
        final int edge = canvas.save();
        canvas.scale(.93f, .93f, x, y);
        canvas.drawRenderNode(bubbleBackdrop);
        canvas.restoreToCount(edge);
        bubbleLensClip.rewind();
        bubbleLensClip.addCircle(x, y, radius * .78f, Path.Direction.CW);
        canvas.clipPath(bubbleLensClip);
        canvas.scale(1.1f, 1.1f, x, y);
        canvas.drawRenderNode(bubbleBackdrop);
        canvas.restoreToCount(layer);
        canvas.restoreToCount(save);
    }

    private final Matrix lensMatrix = new Matrix();
    private final ArrayList<Gift> bubbleDrawOrder = new ArrayList<>();
    private final Path orbitAvatarClip = new Path();
    private final RectF orbitAvatarBounds = new RectF();

    private static final class OrbitRing {
        final float radius, size, sinTilt, cosTilt, sinRoll, cosRoll;

        OrbitRing(float radius, float size, double tilt, double roll) {
            this.radius = radius;
            this.size = size;
            sinTilt = (float) Math.sin(Math.toRadians(tilt));
            cosTilt = (float) Math.cos(Math.toRadians(tilt));
            sinRoll = (float) Math.sin(Math.toRadians(roll));
            cosRoll = (float) Math.cos(Math.toRadians(roll));
        }
    }

    // ProfileOrbit assigns the first three gifts to the middle, inner and outer rings.
    private static final OrbitRing[] ORBIT_RINGS = {
            new OrbitRing(125f, 26f, 29, -10),
            new OrbitRing(100f, 30f, 34, 14),
            new OrbitRing(149f, 22f, 25, 6)
    };

    private void buildBubbleOutline(float radius, float phase, float pullX, float pullY) {
        final float pullLength = Math.max(1f, (float) Math.hypot(pullX, pullY));
        for (int i = 0; i < BUBBLE_POINTS; i++) {
            final float angle = FULL_TURN * i / BUBBLE_POINTS;
            final float contour = 1f + .075f * (float) Math.cos(2 * angle + .5f)
                    + .054f * (float) Math.sin(3 * angle + phase)
                    + .024f * (float) Math.cos(4 * angle - phase);
            final float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
            final float pull = Math.max(0f, (cos * pullX + sin * pullY) / pullLength);
            bubbleX[i] = radius * contour * cos + pullX * pull;
            bubbleY[i] = radius * contour * sin + pullY * pull;
        }
        bubbleOutline.rewind();
        bubbleOutline.moveTo((bubbleX[BUBBLE_POINTS - 1] + bubbleX[0]) / 2,
                (bubbleY[BUBBLE_POINTS - 1] + bubbleY[0]) / 2);
        for (int i = 0; i < BUBBLE_POINTS; i++) {
            final int next = (i + 1) % BUBBLE_POINTS;
            bubbleOutline.quadTo(bubbleX[i], bubbleY[i],
                    (bubbleX[i] + bubbleX[next]) / 2, (bubbleY[i] + bubbleY[next]) / 2);
        }
        bubbleOutline.close();
    }

    private void drawBubbles(Canvas canvas, boolean effects) {
        final long now = SystemClock.uptimeMillis();
        final boolean animate = active && isShown() && !LiteMode.isPowerSaverApplied()
                && org.telegram.messenger.SharedConfig.animationsEnabled();
        final float avatarWidth = avatarContainer.getWidth() * avatarContainer.getScaleX();
        final float avatarHeight = avatarContainer.getHeight() * avatarContainer.getScaleY();
        final float centerX = avatarContainer.getX() + avatarWidth / 2;
        final float centerY = avatarContainer.getY() + avatarHeight / 2;
        final float alpha = collapseProgress * (1f - expandProgress) * (1f - actionBarProgress)
                * Utilities.clamp01((expandY - AndroidUtilities.statusBarHeight - ActionBar.getCurrentActionBarHeight()) / dp(50));
        if (alpha <= .01f) {
            finishBubbleGesture();
            lastBubbleFrame = 0;
            return;
        }
        final float dt = animate && lastBubbleFrame != 0 ? Math.min(.032f, (now - lastBubbleFrame) / 1000f) : 0f;
        lastBubbleFrame = animate ? now : 0;
        final float groove = musicPulse == null ? 0f : musicPulse.level() * musicPulse.energy();
        if (!animate) spinVelocity = 0f;
        if (!spinningBubbles) {
            bubblePhase = (bubblePhase + dt * (.35f * (1f + .35f * groove) + spinVelocity)) % FULL_TURN;
            spinVelocity *= (float) Math.exp(-2.2f * dt);
        }
        bubbleHitHeight = expandProgress <= .02f ? expandY : 0f;
        backdropReady = false;
        if (effects) recordBubbleBackdrop(canvas);
        bubbleRimPaint.setColor(0xffffffff);
        bubbleRimPaint.setStyle(Paint.Style.STROKE);
        bubbleRimPaint.setStrokeWidth(dpf2(1));
        bubbleRimPaint.setStrokeCap(Paint.Cap.ROUND);
        orbitAvatarBounds.set(centerX - avatarWidth / 2f, centerY - avatarHeight / 2f,
                centerX + avatarWidth / 2f, centerY + avatarHeight / 2f);
        orbitAvatarClip.rewind();
        orbitAvatarClip.addOval(orbitAvatarBounds, Path.Direction.CW);

        final float outerRadius = ORBIT_RINGS[ORBIT_RINGS.length - 1].radius;
        final float orbitScale = Math.min(getWidth() * .33f / outerRadius, avatarWidth / 120f);
        final float crowdScale = gifts.size() <= 3 ? 1f : Math.max(.5f, .92f - .06f * (gifts.size() - 4));
        bubbleDrawOrder.clear();
        for (int i = 0; i < gifts.size(); i++) {
            final Gift gift = gifts.get(i);
            final int ringIndex = i % ORBIT_RINGS.length;
            final int ringCount = (gifts.size() + ORBIT_RINGS.length - 1 - ringIndex) / ORBIT_RINGS.length;
            final OrbitRing ring = ORBIT_RINGS[ringIndex];
            final float angle = bubblePhase + FULL_TURN * (ringIndex / 3f + (i / 3) / (float) ringCount);
            final float sin = (float) Math.sin(angle), cos = (float) Math.cos(angle);
            final float x = cos * ring.radius, y = sin * ring.radius * ring.sinTilt;
            gift.orbitRing = ring;
            gift.orbitAngle = angle;
            gift.orbitX = (x * ring.cosRoll - y * ring.sinRoll) * orbitScale;
            gift.orbitY = (x * ring.sinRoll + y * ring.cosRoll) * orbitScale;
            gift.orbitDepth = sin * ring.cosTilt;
            final boolean held = gift == pressedGift && draggingBubble;
            if (animate) {
                gift.liftVelocity += (200f * ((held ? 1f : 0f) - gift.lift) - 15f * gift.liftVelocity) * dt;
                gift.lift += gift.liftVelocity * dt;
            } else {
                gift.lift = held ? 1f : 0f;
                gift.liftVelocity = 0f;
            }
            gift.orbitZ = held ? Float.POSITIVE_INFINITY
                    : gift.orbitDepth * ring.radius + Utilities.clamp01(gift.lift) * (ring.radius + 180f);
            int order = bubbleDrawOrder.size();
            while (order > 0 && bubbleDrawOrder.get(order - 1).orbitZ > gift.orbitZ) {
                order--;
            }
            bubbleDrawOrder.add(order, gift);
            placeFloatingGift(gift, centerX, centerY, crowdScale, alpha, dt, animate);
        }
        if (animate && expandProgress <= .02f && now < bubbleCollisionsUntil) {
            strikeGifts(dt);
        } else if (bubbleCollisionsUntil != 0 && now >= bubbleCollisionsUntil) {
            bubbleCollisionsUntil = 0;
            for (Gift gift : gifts) gift.returning = false;
        }
        if (effects && expandProgress < .12f) {
            for (Gift gift : bubbleDrawOrder) {
                updateAvatarGlint(gift, centerX, centerY, avatarWidth / 2f);
            }
            if (litActions != null) litActions.drawGiftLights(canvas, this);
        }

        for (Gift gift : bubbleDrawOrder) {
            final int save = canvas.save();
            final boolean lifted = gift == pressedGift && draggingBubble || gift.lift > .025f
                    || Math.abs(gift.offsetY) > dp(4);
            if (!lifted) {
                canvas.clipRect(0, 0, getWidth(), expandY);
            }
            if (gift.orbitZ < 0f) {
                if (android.os.Build.VERSION.SDK_INT >= 26) {
                    canvas.clipOutPath(orbitAvatarClip);
                } else {
                    canvas.clipPath(orbitAvatarClip, Region.Op.DIFFERENCE);
                }
            }
            if (effects && animate && expandProgress <= .02f) {
                gift.drawBubbleTrail(canvas, gift.bubbleCenterX, gift.bubbleCenterY, gift.bubbleScale, gift.bubbleAlpha, now);
            }
            gift.drawBubble(canvas, gift.bubbleCenterX, gift.bubbleCenterY, gift.bubbleScale, gift.bubbleAlpha,
                    effects ? gift.orbitAngle : .6f, effects, gift.bubblePulse);
            canvas.restoreToCount(save);
        }
        if (animate) postInvalidateOnAnimation();
    }

    private void placeFloatingGift(Gift gift, float centerX, float centerY,
                                   float crowdScale, float alpha, float dt, boolean animate) {
        final boolean held = gift == pressedGift && draggingBubble;
        final float lift = Utilities.clamp01(gift.lift);
        final float enter = animate ? gift.animatedFloat.set(1f) : 1f;
        final float presence = Utilities.clamp01(enter);
        final float spread = .66f + .34f * enter;
        final float musicLevel = musicPulse == null ? 0f : musicPulse.level();
        final float pulse = musicLevel == 0f ? 0f : musicLevel * (.12f * musicPulse.beat() + .04f * musicPulse.bass());
        final float perspective = 1f + .32f * gift.orbitDepth * (1f - lift);
        final float scale = gift.orbitRing.size / 23f * 1.10f * crowdScale * perspective
                * lerp(.55f, 1f, enter) * (1f + 1.25f * lift) * (1f + pulse);
        final float inset = Math.min(dpf2(25) * scale, getWidth() / 2f);
        final float homeX = Utilities.clamp(centerX + gift.orbitX * spread * collapseProgress,
                getWidth() - inset, inset);
        final float homeY = centerY + gift.orbitY * spread * collapseProgress;
        final float margin = inset * .55f;
        final float targetX = held ? softenBubbleEdge(dragX, Math.min(holdX, margin),
                Math.max(holdX, getWidth() - margin)) - homeX : 0f;
        final float targetY = held ? softenBubbleEdge(dragY - dp(10) * lift,
                Math.min(holdY, AndroidUtilities.statusBarHeight + margin),
                Math.max(holdY, expandY - margin)) - homeY : 0f;
        if (animate) {
            final float stiffness = held ? 260f : 90f;
            final float damping = held ? 26f : 9f;
            gift.velocityX += (stiffness * (targetX - gift.offsetX) - damping * gift.velocityX) * dt;
            gift.velocityY += (stiffness * (targetY - gift.offsetY) - damping * gift.velocityY) * dt;
            gift.offsetX += gift.velocityX * dt;
            gift.offsetY += gift.velocityY * dt;
        } else {
            gift.offsetX = targetX;
            gift.offsetY = targetY;
            gift.velocityX = gift.velocityY = 0f;
            gift.returning = false;
        }
        if (!held && animate && expandProgress <= .02f) {
            final float radius = getWidth() * (.34f + lift * .14f);
            final float relativeX = homeX + gift.offsetX - centerX;
            final float edge = Utilities.clamp(relativeX, radius, -radius);
            if (relativeX != edge) {
                gift.offsetX -= (relativeX - edge) * Math.min(1f, 16f * dt);
                if (relativeX * gift.velocityX > 0f) {
                    gift.velocityX *= (float) Math.exp(-14f * dt);
                }
            }
        }
        final float outward = animate ? Utilities.clamp01(expandProgress * 2.4f) : 0f;
        final float length = Math.max(1f, (float) Math.hypot(gift.orbitX, gift.orbitY));
        final float flight = outward * outward * dpf2(220);
        final float x = homeX + gift.offsetX + gift.orbitX / length * flight;
        final float y = homeY + gift.offsetY + gift.orbitY / length * flight;
        gift.bubbleCenterX = x;
        gift.bubbleCenterY = y;
        gift.bubbleScale = scale;
        gift.bubblePulse = pulse;
        gift.bubbleAlpha = alpha * presence;
        gift.avatarGlintAlpha = 0f;
    }

    private void updateAvatarGlint(Gift gift, float centerX, float centerY, float avatarRadius) {
        final float dx = gift.bubbleCenterX - centerX, dy = gift.bubbleCenterY - centerY;
        final float distance = (float) Math.hypot(dx, dy);
        if (distance <= dpf2(2) || avatarRadius <= 0f) return;
        final float distanceFromRim = Math.max(0f, Math.abs(distance - avatarRadius) - dpf2(15) * gift.bubbleScale);
        final float reach = Utilities.clamp01(1f - distanceFromRim / dpf2(74));
        final float depth = gift.orbitZ < 0f ? .72f : 1f;
        gift.avatarGlintAlpha = gift.bubbleAlpha * depth * reach * (.64f + .36f * reach);
        if (gift.avatarGlintAlpha > .01f) {
            gift.avatarGlintX = dx / distance;
            gift.avatarGlintY = dy / distance;
            avatarGlintsVisible = true;
        }
    }

    private void strikeGifts(float dt) {
        if (dt <= 0f) return;
        for (Gift gift : gifts) {
            if (gift.returning && Math.hypot(gift.offsetX, gift.offsetY) < dp(3)
                    && Math.hypot(gift.velocityX, gift.velocityY) < dp(24)) {
                gift.returning = false;
            }
        }
        for (int i = 0; i < gifts.size(); i++) {
            final Gift a = gifts.get(i);
            if (a == pressedGift) continue;
            for (int j = i + 1; j < gifts.size(); j++) {
                final Gift b = gifts.get(j);
                if (b == pressedGift || !a.returning && !b.returning) continue;
                strikeGiftPair(a, b, dt);
            }
        }
    }

    private void strikeGiftPair(Gift a, Gift b, float dt) {
        final float gap = dpf2(23) * (a.bubbleScale + b.bubbleScale);
        final float dx = b.bubbleCenterX - a.bubbleCenterX;
        final float dy = b.bubbleCenterY - a.bubbleCenterY;
        final float distance = (float) Math.hypot(dx, dy);
        if (distance >= gap) return;
        final float nx = distance > .01f ? dx / distance : 1f;
        final float ny = distance > .01f ? dy / distance : 0f;
        final boolean differentSides = (a.orbitZ < 0f) != (b.orbitZ < 0f);
        if (differentSides && isInsideOrbitAvatar((a.bubbleCenterX + b.bubbleCenterX) / 2f,
                (a.bubbleCenterY + b.bubbleCenterY) / 2f)) return;
        final float strength = differentSides ? .58f : 1f;
        final float overlap = gap - distance;
        final float closing = (a.velocityX - b.velocityX) * nx + (a.velocityY - b.velocityY) * ny;
        final float impulse = strength * (Math.max(0f, closing) * .58f
                + Math.min(dp(150), Math.max(0f, overlap - dp(2)) * 220f * dt));
        final float correction = strength * Math.min(dp(4), Math.max(0f, overlap - dp(2)) * .24f);
        if (impulse < dp(5) && correction == 0f) return;
        pushGift(a, -nx, -ny, impulse, correction);
        pushGift(b, nx, ny, impulse, correction);
    }

    private boolean isInsideOrbitAvatar(float x, float y) {
        final float rx = (x - orbitAvatarBounds.centerX()) / Math.max(1f, orbitAvatarBounds.width() / 2f);
        final float ry = (y - orbitAvatarBounds.centerY()) / Math.max(1f, orbitAvatarBounds.height() / 2f);
        return rx * rx + ry * ry < 1f;
    }

    private void pushGift(Gift gift, float nx, float ny, float impulse, float correction) {
        final float maxSpeed = dp(820);
        gift.velocityX = Utilities.clamp(gift.velocityX + impulse * nx, maxSpeed, -maxSpeed);
        gift.velocityY = Utilities.clamp(gift.velocityY + impulse * ny, maxSpeed, -maxSpeed);
        gift.offsetX += correction * nx;
        gift.offsetY += correction * ny;
        gift.bubbleCenterX += correction * nx;
        gift.bubbleCenterY += correction * ny;
        gift.returning = true;
    }

    private RadialGradient giftLight(Gift gift) {
        if (gift.avatarTint == null) {
            gift.avatarTint = new RadialGradient(0, 0, 1,
                    new int[]{androidx.core.graphics.ColorUtils.blendARGB(gift.color, 0xffffffff, .65f),
                            gift.color, gift.color & 0x00ffffff},
                    new float[]{0, .35f, 1}, Shader.TileMode.CLAMP);
        }
        return gift.avatarTint;
    }

    public void drawActionGlint(Canvas canvas, RectF bounds, float buttonAlpha) {
        final float radius = bounds.width() * .5f;
        final float cx = bounds.centerX(), cy = bounds.centerY();
        avatarGlintPaint.setStyle(Paint.Style.STROKE);
        for (Gift gift : bubbleDrawOrder) {
            final float dx = gift.bubbleCenterX - cx, dy = gift.bubbleCenterY - cy;
            final float distance = (float) Math.hypot(dx, dy);
            if (distance < .01f) continue;
            final float reach = Utilities.clamp01(1f - (distance - radius - dpf2(13) * gift.bubbleScale) / dp(94));
            if (reach <= .01f) continue;
            final float glowRadius = radius * .78f;
            final RadialGradient shader = giftLight(gift);
            avatarGlintMatrix.setScale(glowRadius, glowRadius);
            avatarGlintMatrix.postTranslate(cx + radius * dx / distance, cy + radius * dy / distance);
            shader.setLocalMatrix(avatarGlintMatrix);
            avatarGlintPaint.setShader(shader);
            avatarGlintPaint.setStrokeWidth(dpf2(1.7f));
            final float depth = gift.orbitZ < 0f ? .55f : 1f;
            avatarGlintPaint.setAlpha(Math.round(164f * gift.bubbleAlpha * buttonAlpha * depth * reach * reach));
            canvas.drawOval(bounds, avatarGlintPaint);
        }
        avatarGlintPaint.setShader(null);
    }

    public void drawAvatarGlints(Canvas canvas) {
        if (!avatarGlintsVisible || !AppearanceConfig.profileV2() || !app.freezgram.LiquidGlassStyle.canDrawGlass()) return;
        final ImageReceiver image = avatarImage.getImageReceiver();
        final float left = image.getImageX(), top = image.getImageY();
        final float width = image.getImageWidth(), height = image.getImageHeight();
        if (width <= 0 || height <= 0) return;
        avatarGlintBounds.set(left, top, left + width, top + height);
        avatarLightClip.rewind();
        avatarLightClip.addOval(avatarGlintBounds, Path.Direction.CW);
        final int save = canvas.save();
        canvas.clipPath(avatarLightClip);
        avatarGlintBounds.inset(dpf2(1.2f), dpf2(1.2f));
        final float glowRadius = Math.min(width, height) * .40f;
        for (Gift gift : gifts) {
            if (gift.avatarGlintAlpha <= .01f) continue;
            final RadialGradient shader = giftLight(gift);
            avatarGlintMatrix.setScale(glowRadius, glowRadius);
            avatarGlintMatrix.postTranslate(avatarGlintBounds.centerX() + avatarGlintBounds.width() * .5f * gift.avatarGlintX,
                    avatarGlintBounds.centerY() + avatarGlintBounds.height() * .5f * gift.avatarGlintY);
            shader.setLocalMatrix(avatarGlintMatrix);
            avatarGlintPaint.setShader(shader);
            avatarGlintPaint.setStyle(Paint.Style.FILL);
            avatarGlintPaint.setAlpha(Math.round(gift.avatarGlintAlpha * 112));
            canvas.drawOval(avatarGlintBounds, avatarGlintPaint);
            avatarGlintPaint.setStyle(Paint.Style.STROKE);
            avatarGlintPaint.setStrokeWidth(dpf2(5));
            avatarGlintPaint.setAlpha(Math.round(gift.avatarGlintAlpha * 104));
            canvas.drawOval(avatarGlintBounds, avatarGlintPaint);
            avatarGlintPaint.setStrokeWidth(dpf2(2.2f));
            avatarGlintPaint.setAlpha(Math.round(gift.avatarGlintAlpha * 242));
            canvas.drawOval(avatarGlintBounds, avatarGlintPaint);
        }
        avatarGlintPaint.setShader(null);
        canvas.restoreToCount(save);
    }

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        bubbleHitHeight = 0;
        final boolean hadAvatarGlints = avatarGlintsVisible;
        avatarGlintsVisible = false;
        if (gifts.isEmpty() || expandProgress >= 1.0f || collapseProgress <= 0f) {
            finishBubbleGesture();
            lastBubbleFrame = 0;
            if (hadAvatarGlints) avatarImage.invalidate();
            return;
        }
        final boolean effects = app.freezgram.LiquidGlassStyle.canDrawGlass();
        if (AppearanceConfig.profileV2()) {
            drawBubbles(canvas, effects);
            if (hadAvatarGlints || avatarGlintsVisible) avatarImage.invalidate();
            return;
        }
        if (hadAvatarGlints) avatarImage.invalidate();

        final float realX = avatarContainer.getX();
        final float realY = avatarContainer.getY();
        final float realW = (avatarContainer.getWidth()) * avatarContainer.getScaleX();
        final float realH = (avatarContainer.getHeight()) * avatarContainer.getScaleY();

        final float sz = dpf2(96);
        final float ax = Math.min(realX, (getWidth() - sz) / 2f);
        final float ay = Math.max(realY, (maxExpandY - sz) / 2f);
        final float aw = Math.max(realW, sz);
        final float ah = Math.max(realH, sz);


        canvas.save();
        canvas.clipRect(0, 0, getWidth(), expandY);

        final float acx = ax + aw / 2.0f;
        final float acy = ay + ah / 2.0f;

        final float realCX = realX + realW / 2.0f;
        final float realCY = realY + realH / 2.0f;

        float expandScale = expandY / maxExpandY;
        float closedAlpha = Utilities.clamp01((expandY - (AndroidUtilities.statusBarHeight + ActionBar.getCurrentActionBarHeight())) / dp(50));

        for (int i = 0; i < gifts.size(); ++i) {
            final Gift gift = gifts.get(i);
            final float enter = gift.animatedFloat.set(1.0f);
            float scale = lerp(0.5f, 1.0f, enter);
            final float alpha = enter * (1.0f - expandProgress) * (1.0f - actionBarProgress) * (closedAlpha);

            float gx, gy;
            float delayValue;

            switch (gift.position) {
                case 0: // left
                    gx = acx / 2f - (dp(20) * expandScale);
                    gy = acy - dp(13);
                    delayValue = 1.6f;
                    break;
                case 1: // top left
                    gx = acx * 2f / 3f - (dp(6) * expandScale);
                    gy = ay - dp(4);
                    delayValue = 0;
                    break;
                case 2: // bottom left
                    gx = acx * 2f / 3f - (dp(12) * expandScale);
                    gy = ay + ah - dp(16);
                    delayValue = 0.9f;
                    break;
                case 3: // right
                    gx = acx * 1.5f + (dp(20) * expandScale);
                    gy = acy - dp(13);
                    delayValue = 1.6f;
                    break;
                case 4: // top right
                    gx = acx * 4f / 3f + (dp(12) * expandScale);
                    gy = ay - dp(4);
                    delayValue = 0.9f;
                    break;
                default: // bottom right
                    gx = acx * 4f / 3f + (dp(12) * expandScale);
                    gy = ay + ah - dp(16);
                    delayValue = 0;
                    break;
            }

            final float collapseProgressWithEnter;
            if (isOpening || enter >= 1f) {
                collapseProgressWithEnter = collapseProgress;
            } else {
                collapseProgressWithEnter = Math.min(enter, collapseProgress);
            }

            final float delayFraction = 0.2f;
            final float maxDelayFraction = 1.6f * delayFraction;
            final float intervalFraction = 1f - maxDelayFraction;

            float delay = delayValue * delayFraction;
            float collapse = collapseProgressWithEnter >= 1f - delay ? 1f
                    : Utilities.clamp01((collapseProgressWithEnter - maxDelayFraction + delay) / intervalFraction);
            if (collapse < 1f) {
                gx = AndroidUtilities.lerp(realCX, gx, giftCollapseXInterpolator.getInterpolation(collapse));
                gy = AndroidUtilities.lerp(realCY, gy, giftCollapseYInterpolator.getInterpolation(collapse));
                scale = AndroidUtilities.lerp(scale / 2f, scale, collapse);
            }

            gift.draw(canvas, gx, gy, scale, 0, alpha, effects);
        }

        canvas.restore();
    }

    private float bubbleHitHeight;

    public Gift getGiftUnder(float x, float y) {
        if (AppearanceConfig.profileV2()) {
            if (y < 0 || y >= bubbleHitHeight || expandProgress >= 1f) return null;
            if (pressedGift != null && pressedGift.bounds.contains(x, y)) return pressedGift;
            final boolean overAvatar = isInsideOrbitAvatar(x, y);
            for (int i = bubbleDrawOrder.size() - 1; i >= 0; i--) {
                final Gift gift = bubbleDrawOrder.get(i);
                if ((!overAvatar || gift.orbitZ >= 0f) && gift.bounds.contains(x, y)) return gift;
            }
            return null;
        }
        for (int i = 0; i < gifts.size(); ++i) {
            if (gifts.get(i).bounds.contains(x, y))
                return gifts.get(i);
        }
        return null;
    }

    private static float softenBubbleEdge(float value, float min, float max) {
        final float limit = dpf2(16);
        final float edge = Utilities.clamp(value, max, min);
        return edge + limit * (float) Math.tanh((value - edge) / limit);
    }

    private Gift pressedGift;
    private VelocityTracker bubbleVelocity;
    private int bubblePointerId;
    private float downX, downY, holdX, holdY, dragX, dragY;
    private boolean draggingBubble, spinningBubbles;
    private final Runnable liftBubbleOnHold = this::startDraggingBubble;

    private void startDraggingBubble() {
        if (pressedGift == null || draggingBubble) return;
        draggingBubble = true;
        pressedGift.returning = false;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        removeCallbacks(liftBubbleOnHold);
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        invalidate();
    }

    private boolean handleBubbleTouch(MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            finishBubbleGesture();
            pressedGift = getGiftUnder(event.getX(), event.getY());
            if (pressedGift == null && (yOutsideSpinArea(event.getY()) || event.getX() < dp(20)
                    || event.getX() > getWidth() - dp(20)
                    || orbitAvatarBounds.contains(event.getX(), event.getY()))) return false;
            bubblePointerId = event.getPointerId(0);
            downX = event.getX();
            downY = event.getY();
            spinX = downX;
            if (pressedGift != null) {
                dragX = holdX = pressedGift.bubbleCenterX;
                dragY = holdY = pressedGift.bubbleCenterY;
            }
            bubbleVelocity = VelocityTracker.obtain();
            bubbleVelocity.addMovement(event);
            if (pressedGift != null) postDelayed(liftBubbleOnHold, ViewConfiguration.getLongPressTimeout());
            return true;
        }
        if (bubbleVelocity == null) return false;
        bubbleVelocity.addMovement(event);
        final int pointer = event.findPointerIndex(bubblePointerId);
        if (action == MotionEvent.ACTION_CANCEL || pointer < 0
                || action == MotionEvent.ACTION_POINTER_UP && event.getActionIndex() == pointer) {
            finishBubbleGesture();
        } else if (action == MotionEvent.ACTION_MOVE) {
            final float dx = event.getX(pointer) - downX;
            final float dy = event.getY(pointer) - downY;
            final int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
            if (pressedGift != null) {
                dragX = holdX + dx;
                dragY = holdY + dy;
                if (Math.hypot(dx, dy) > slop) startDraggingBubble();
            } else {
                if (!spinningBubbles && Math.abs(dx) > slop && Math.abs(dx) > 1.25f * Math.abs(dy)) {
                    spinningBubbles = true;
                    spinVelocity = 0f;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (spinningBubbles) {
                    final float x = event.getX(pointer);
                    bubblePhase = (bubblePhase + (x - spinX) / spinRadius()) % FULL_TURN;
                    spinX = x;
                }
            }
        } else if (action == MotionEvent.ACTION_UP) {
            final Gift gift = pressedGift;
            final boolean click = gift != null && !draggingBubble;
            if (spinningBubbles) {
                bubbleVelocity.computeCurrentVelocity(1000, dp(1400));
                spinVelocity = Utilities.clamp(bubbleVelocity.getXVelocity(bubblePointerId) / spinRadius(), 8f, -8f);
            } else if (gift != null && draggingBubble) {
                bubbleVelocity.computeCurrentVelocity(1000, dp(800));
                gift.velocityX = lerp(gift.velocityX, bubbleVelocity.getXVelocity(bubblePointerId), .65f);
                gift.velocityY = lerp(gift.velocityY, bubbleVelocity.getYVelocity(bubblePointerId), .65f);
                gift.returning = true;
                bubbleCollisionsUntil = SystemClock.uptimeMillis() + 1100;
            }
            finishBubbleGesture();
            if (click) onGiftClick(gift);
        }
        invalidate();
        return true;
    }

    private void finishBubbleGesture() {
        removeCallbacks(liftBubbleOnHold);
        if (bubbleVelocity == null) return;
        bubbleVelocity.recycle();
        bubbleVelocity = null;
        pressedGift = null;
        if ((draggingBubble || spinningBubbles) && getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(false);
        }
        draggingBubble = spinningBubbles = false;
    }

    private float spinRadius() {
        return Math.max(dp(72), getWidth() * .34f);
    }

    private boolean yOutsideSpinArea(float y) {
        return bubbleHitHeight <= 0f || y < Math.max(AndroidUtilities.statusBarHeight, orbitAvatarBounds.top - dp(22))
                || y > Math.min(bubbleHitHeight, orbitAvatarBounds.bottom + dp(12));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!active) return false;
        if (AppearanceConfig.profileV2()) return handleBubbleTouch(event);
        finishBubbleGesture();
        final Gift hit = getGiftUnder(event.getX(), event.getY());
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            pressedGift = hit;
            if (pressedGift != null) {
                pressedGift.bounce.setPressed(true);
            }
        } else if (event.getAction() == MotionEvent.ACTION_MOVE) {
            if (pressedGift != hit && pressedGift != null) {
                pressedGift.bounce.setPressed(false);
                pressedGift = null;
            }
        } else if (event.getAction() == MotionEvent.ACTION_UP) {
            if (pressedGift != null) {
                onGiftClick(pressedGift);
                pressedGift.bounce.setPressed(false);
                pressedGift = null;
            }
        } else if (event.getAction() == MotionEvent.ACTION_CANCEL) {
            if (pressedGift != null) {
                pressedGift.bounce.setPressed(false);
                pressedGift = null;
            }
        }
        return pressedGift != null;
    }

    public void onGiftClick(Gift gift) {
        Browser.openUrl(getContext(), "https://t.me/nft/" + gift.slug);
    }
}
