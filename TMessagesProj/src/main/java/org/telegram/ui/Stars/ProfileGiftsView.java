package org.telegram.ui.Stars;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.ui.Stars.StarsController.findAttribute;

import android.animation.TimeInterpolator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Path;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RenderNode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Region;
import android.graphics.Shader;
import android.os.Build;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.AnimationUtils;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.core.graphics.ColorUtils;
import androidx.annotation.RequiresApi;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ImageReceiver;
import app.exteraless.appearance.AppearanceConfig;

import org.telegram.messenger.LiteMode;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.tlgen.*;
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
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * The pinned gifts around the profile's avatar. On Android 13+ with a GPU of the high class they are glass drops of liquid ({@link GiftDropShader})
 * going round the avatar as round a sphere: each on its own tilted orbit, larger and over the avatar in front of it,
 * smaller, shaded and under it behind it (the front ones are drawn by {@link #getFrontLayer()}, above the avatar). On the
 * others, flat gifts in fixed places around it.
 */
public class ProfileGiftsView extends View implements NotificationCenter.NotificationCenterDelegate {

    /** Bubbles or flat gifts, see {@link #setBubbles}. */
    private boolean bubbles = bubblesSupported();

    /** The drops need Android 13+ and a GPU of the high class: their shaders cost too much on the others. */
    private static boolean bubblesSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && SharedConfig.getDevicePerformanceClass() >= SharedConfig.PERFORMANCE_CLASS_HIGH;
    }
    /** The bubble, in dp: its radius, the width of its glow, the gift in it. */
    private static final float BUBBLE_RADIUS = 21, BUBBLE_GLOW = 10, BUBBLE_GIFT = 26;
    /** How fast the liquid flows, in its phase a second; how much the edge breathes at rest; the rings' turn, rad/s. */
    private static final float DROP_FLOW_SPEED = 0.9f, DROP_WOBBLE = 1.05f, DROP_CRUISE = 0.35f;
    /** The shade of a drop behind the avatar, at its farthest (dp behind the avatar's plane for the whole of it). */
    private static final float DROP_DIM = 0.08f, DROP_DIM_DEPTH = 100;
    /** The system's animations are off: the rings stand and no spring overshoots. Read on attach. */
    private boolean reduceMotion;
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

    private View frontLayer;

    /** Flat gifts in fixed places instead of the bubbles (where the device can draw them); before the gifts are loaded. */
    public void setBubbles(boolean enabled) {
        bubbles = bubblesSupported() && enabled;
        updateListening();
    }

    /** The header's colour at its centre, 0 for a standard header: only a coloured one goes dark in the club. */
    public void setClubColor(IntSupplier clubColor) {
        this.clubColor = clubColor;
    }

    private void updateListening() {
        final boolean listen = bubbles && isAttachedToWindow();
        if (listening != listen) {
            listening = listen;
            if (listen) {
                pulse.acquire();
            } else {
                pulse.release();
                setAvatarBeat(1f);
            }
        }
    }

    /** The avatar's scale on the beat. */
    private void setAvatarBeat(float scale) {
        if (avatarBeat != scale) {
            avatarBeat = scale;
            // round the middle while it beats; the avatar keeps its corner pivot otherwise
            avatarImage.setPivotX(scale == 1f ? 0 : avatarImage.getWidth() / 2f);
            avatarImage.setPivotY(scale == 1f ? 0 : avatarImage.getHeight() / 2f);
            avatarImage.setScaleX(scale);
            avatarImage.setScaleY(scale);
        }
    }

    /** The bubbles in front of the avatar, to be added right above it; null where the gifts are flat. */
    public View getFrontLayer() {
        if (!bubbles) {
            return null;
        }
        if (frontLayer == null) {
            frontLayer = new View(getContext()) {
                @Override
                protected void onDraw(@NonNull Canvas canvas) {
                    if (ProfileGiftsView.this.getVisibility() != VISIBLE) {
                        return;
                    }
                    final float alpha = ProfileGiftsView.this.getAlpha();
                    if (alpha <= 0f) {
                        return;
                    }
                    if (alpha < 1f) {
                        canvas.saveLayerAlpha(0, 0, getWidth(), getHeight(), (int) (0xFF * alpha));
                    }
                    drawNativeBubbles(canvas, true);
                    if (alpha < 1f) {
                        canvas.restore();
                    }
                }
            };
        }
        return frontLayer;
    }

    @Override
    public void invalidate() {
        super.invalidate();
        if (frontLayer != null) {
            frontLayer.invalidate();
        }
    }

    @Override
    public void setAlpha(float alpha) {
        super.setAlpha(alpha);
        if (frontLayer != null) {
            frontLayer.invalidate();
        }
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
        reduceMotion = AndroidUtilities.getAnimatorDurationScale() == 0f;

        NotificationCenter.getInstance(currentAccount).addWeakObserver(this, NotificationCenter.starUserGiftsLoaded);

        for (Gift gift : gifts) {
            gift.emojiDrawable.addView(this);
            if (gift.patternDrawable != null) gift.patternDrawable.addView(this);
            if (gift.symbol != null) {
                gift.symbol.attach(this);
            }
        }

        update();
        updateListening();
    }

    @Override
    protected void onDetachedFromWindow() {
        finishBubbleGesture();
        lastBubbleFrame = 0;
        super.onDetachedFromWindow();
        updateListening();

        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.starUserGiftsLoaded);

        for (Gift gift : gifts) {
            gift.emojiDrawable.removeView(this);
            if (gift.patternDrawable != null) gift.patternDrawable.removeView(this);
            if (gift.symbol != null) {
                gift.symbol.detach(this);
            }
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
        private final TLRPC.Document patternDocument;
        private final long patternId;
        private AnimatedEmojiDrawable patternDrawable;
        private StarsReactionsSheet.Particles particles;
        private float offsetX, offsetY, velocityX, velocityY;
        private float lift, liftVelocity;
        private float phaseOffset, phaseVelocity;
        private float homeX, homeY, spread, tangentX, tangentY;
        private float pullX, pullY, pullVelocityX, pullVelocityY;
        private float dentX, dentY, contactX, contactY;
        private float lastCenterX, lastCenterY, speedX, speedY;
        private boolean hasCenter;
        private float accelerationX, accelerationY;
        private FreezgramProfileGiftSparkles sparkles;
        private float bubbleCenterX, bubbleCenterY, bubbleScale, bubbleAlpha, bubblePulse;
        private boolean returning;
        private float orbitX, orbitY, orbitDepth, orbitZ, orbitAngle;
        private OrbitRing orbitRing;
        private RadialGradient bubbleTint, bubbleHaze, avatarTint;
        private RenderNode lensSurface;
        private float avatarGlintAngle, avatarGlintSpread, avatarGlintAlpha;

        public int position = -1;

        public Gift(TL_stars.TL_starGiftUnique gift) {
            id = gift.id;
            document = gift.getDocument();
            documentId = document == null ? 0 : document.id;
            final TLGen_StarGiftAttribute_starGiftAttributeBackdrop backdrop = findAttribute(gift.attributes, TLGen_StarGiftAttribute_starGiftAttributeBackdrop.class);
            final TLGen_StarGiftAttribute_starGiftAttributePattern pattern = findAttribute(gift.attributes, TLGen_StarGiftAttribute_starGiftAttributePattern.class);
            patternDocument = pattern == null ? null : pattern.document;
            patternId = patternDocument == null ? 0 : patternDocument.id;
            color = backdrop == null ? 0xff849ab8 : backdrop.center_color | 0xFF000000;
            slug = gift.slug;
            initParticles();
        }

        public Gift(TLRPC.TL_emojiStatusCollectible status) {
            id = status.collectible_id;
            document = null;
            documentId = status.document_id;
            patternDocument = null;
            patternId = status.pattern_document_id;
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
        /** The drop's shaders, Android 13+. */
        public GiftDropShader drop;
        public AnimatedEmojiDrawable emojiDrawable;
        public AnimatedFloat animatedFloat;

        public final RectF bounds = new RectF();
        public final ButtonBounce bounce = new ButtonBounce(ProfileGiftsView.this);

        public void copy(Gift b) {
            gradient = b.gradient;
            emojiDrawable = b.emojiDrawable;
            patternDrawable = b.patternDrawable;
            gradientPaint = b.gradientPaint;
            drop = b.drop;
            dropSparkles = b.dropSparkles;
            symbol = b.symbol;
            hasIcon = b.hasIcon;
            animatedFloat = b.animatedFloat;
            particles = b.particles;
            position = b.position;
            offsetX = b.offsetX;
            offsetY = b.offsetY;
            velocityX = b.velocityX;
            velocityY = b.velocityY;
            returning = b.returning;
            phaseOffset = b.phaseOffset;
            phaseVelocity = b.phaseVelocity;
            lift = b.lift;
            liftVelocity = b.liftVelocity;
            pullX = b.pullX;
            pullY = b.pullY;
            pullVelocityX = b.pullVelocityX;
            pullVelocityY = b.pullVelocityY;
            dentX = b.dentX;
            dentY = b.dentY;
            sparkles = b.sparkles;
            bubbleTint = b.bubbleTint;
            bubbleHaze = b.bubbleHaze;
            lensSurface = b.lensSurface;
        }

        private void drawBubble(Canvas canvas, float time, boolean effects) {
            final float radius = dpf2(23);
            if (bubbleScale < .05f || bubbleAlpha < .01f) {
                bounds.setEmpty();
                return;
            }
            final float pullLimit = radius * .53f;
            final float shapePullX = Utilities.clamp(pullX / bubbleScale, pullLimit, -pullLimit);
            final float shapePullY = Utilities.clamp(pullY / bubbleScale, pullLimit, -pullLimit);
            final float flow = time * .68f + position * 1.14f;
            buildBubbleOutline(radius, flow, shapePullX, shapePullY, dentX, dentY, lift);
            bubbleOutline.computeBounds(bounds, true);
            bounds.set(bubbleCenterX + bounds.left * bubbleScale, bubbleCenterY + bounds.top * bubbleScale,
                    bubbleCenterX + bounds.right * bubbleScale, bubbleCenterY + bounds.bottom * bubbleScale);

            if (effects) {
                drawBubbleLens(canvas, this, radius, shapePullX, shapePullY, flow);
                if (bubbleTint == null) {
                    final int tint = color & 0xffffff;
                    bubbleTint = new RadialGradient(-radius * .18f, -radius * .22f, radius * 1.27f,
                            new int[]{tint | 0x12000000, tint | 0x29000000, tint | 0x66000000, tint | 0xc8000000},
                            new float[]{0f, .40f, .76f, 1f}, Shader.TileMode.CLAMP);
                    final int hazeTint = ColorUtils.blendARGB(color, 0xffffffff, .04f);
                    bubbleHaze = new RadialGradient(0f, 0f, radius * .83f,
                            hazeTint, hazeTint & 0xffffff, Shader.TileMode.CLAMP);
                }
            }

            final int save = canvas.save();
            canvas.translate(bubbleCenterX, bubbleCenterY);
            canvas.scale(bubbleScale, bubbleScale);
            bubblePaint.setColor(color);
            bubblePaint.setShader(effects ? bubbleTint : null);
            final float held = Utilities.clamp01(lift);
            bubblePaint.setAlpha(Math.round(bubbleAlpha * (effects ? 224f + 18f * held : 86f)));
            canvas.drawPath(bubbleOutline, bubblePaint);
            bubblePaint.setShader(null);

            final float liquidX = shapePullX * .4f, liquidY = shapePullY * .4f;
            final int inner = canvas.save();
            canvas.clipPath(bubbleOutline);
            if (effects) {
                final int haze = canvas.save();
                canvas.translate(liquidX + radius * .31f * (float) Math.sin(flow * .77f),
                        liquidY + radius * .24f * (float) Math.cos(flow * .63f));
                bubblePaint.setShader(bubbleHaze);
                bubblePaint.setAlpha(Math.round(bubbleAlpha * (38f + 34f * held + 106f * bubblePulse)));
                canvas.drawCircle(0f, 0f, radius * .83f, bubblePaint);
                bubblePaint.setShader(null);
                canvas.restoreToCount(haze);
                bubblePaint.setShader(bubbleShade);
                bubblePaint.setAlpha(Math.round(bubbleAlpha * 160f));
                canvas.drawPath(bubbleOutline, bubblePaint);
                bubblePaint.setShader(null);
                drawBubbleSparkles(canvas, radius, liquidX, liquidY, time, false);
            }
            canvas.save();
            canvas.translate(liquidX + radius * .07f * (float) Math.sin(time * .43f),
                    liquidY + radius * .06f * (float) Math.sin(time * .61f + 1f));
            canvas.rotate(5f * (float) Math.sin(time * .5f));
            drawEmoji(canvas, bubbleAlpha, Math.round(radius * .98f * (1f + .2f * Utilities.clamp01(lift))));
            canvas.restore();
            if (effects) {
                drawBubbleSparkles(canvas, radius, liquidX, liquidY, time, true);
                final float reflectionShift = radius * .08f * (float) Math.sin(flow * .81f);
                drawSoftBubbleHighlight(canvas, liquidX - radius * .43f + reflectionShift, liquidY - radius * .55f,
                        radius * .35f, radius * .14f, -34f, bubbleAlpha * (.37f - .14f * held));
                drawSoftBubbleHighlight(canvas, liquidX + radius * .46f, liquidY + radius * .46f - reflectionShift,
                        radius * .34f, radius * .22f, -36f, bubbleAlpha * .13f);
                bubbleRimPaint.setStrokeWidth(dpf2(3.1f));
                bubbleRimPaint.setShader(bubbleInnerRim);
                bubbleRimPaint.setAlpha(Math.round(bubbleAlpha * 190f));
                canvas.drawPath(bubbleOutline, bubbleRimPaint);
            }
            canvas.restoreToCount(inner);

            bubbleRimPaint.setStrokeWidth(dpf2(effects ? 1.05f : .8f) / Math.max(.7f, bubbleScale));
            bubbleRimPaint.setShader(effects ? bubbleRimLight : null);
            bubbleRimPaint.setAlpha(Math.round(bubbleAlpha * (effects ? 220 : 40)));
            canvas.drawPath(bubbleOutline, bubbleRimPaint);
            bubbleRimPaint.setShader(null);
            canvas.restoreToCount(save);
        }

        private void drawBubbleSparkles(Canvas canvas, float radius, float x, float y, float time, boolean front) {
            if (sparkles == null) sparkles = new FreezgramProfileGiftSparkles(id);
            final boolean hasPattern = prepareBubblePattern();
            final float grow = Utilities.clamp01(lift);
            for (int i = front ? 7 : 0; i < (front ? 12 : 7); i++) {
                final FreezgramProfileGiftSparkles.Particle particle = sparkles.particles[i];
                final float visibility = i % 2 == 0 ? 1f : 1f - grow;
                final float cx = x + radius * particle.x;
                final float cy = y + radius * particle.y;
                final float flicker = .48f + .42f * (float) Math.sin(time * particle.flickerRate + particle.phase);
                final float size = radius * particle.size * (1f + grow);
                if (hasPattern && i % 3 != 2) {
                    final float half = radius * (i % 3 == 0 ? .145f : .103f) * (1f + .35f * grow);
                    bubblePatternBounds.set(Math.round(cx - half), Math.round(cy - half),
                            Math.round(cx + half), Math.round(cy + half));
                    patternDrawable.draw(canvas, bubblePatternBounds,
                            bubbleAlpha * visibility * lerp(.55f, .95f, flicker) * (front ? .65f : .37f));
                    continue;
                }
                sparklePaint.setColor(0xffffffff);
                sparklePaint.setAlpha(Math.round(bubbleAlpha * visibility * flicker * (front ? 128f : 73f)));
                sparklePath.rewind();
                sparklePath.moveTo(cx, cy - size * 1.6f);
                sparklePath.quadTo(cx + size * .2f, cy - size * .25f, cx + size, cy);
                sparklePath.quadTo(cx + size * .2f, cy + size * .25f, cx, cy + size * 1.6f);
                sparklePath.quadTo(cx - size * .2f, cy + size * .25f, cx - size, cy);
                sparklePath.quadTo(cx - size * .2f, cy - size * .25f, cx, cy - size * 1.6f);
                canvas.drawPath(sparklePath, sparklePaint);
            }
        }

        private boolean prepareBubblePattern() {
            if (patternId == 0) return false;
            if (patternDrawable == null) {
                final int cacheType = AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_STATIC;
                patternDrawable = patternDocument == null
                        ? new AnimatedEmojiDrawable(cacheType, currentAccount, patternId)
                        : new AnimatedEmojiDrawable(cacheType, currentAccount, patternDocument);
                if (isAttachedToWindow()) patternDrawable.addView(ProfileGiftsView.this);
            }
            final ImageReceiver receiver = patternDrawable.getImageReceiver();
            if (receiver == null || !receiver.hasBitmapImage()) return false;
            receiver.setColorFilter(bubblePatternFilter);
            return true;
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

        /* Where the drop is this frame, see layoutBubbles: its centre (px), radius and depth (dp, below 0 behind the avatar) */
        float bubbleX, bubbleY, bubbleRadius, bubbleZ, bubbleOrder;
        ProfileGiftOrbit.Satellite satellite;
        ProfileGiftSparkles dropSparkles;
        ProfileGiftSymbol symbol;
        boolean hasIcon;

        void drawBubble(Canvas canvas, GiftDropShader.Backdrop backdrop) {
            // a drop's first frame has no size yet: its shaders divide by the radius, the lens would spill over the header
            if (bubbleAlpha <= 0f || bubbleRadius < 0.5f) return;
            final float dpScale = AndroidUtilities.density;
            final float radius = bubbleRadius;
            final float r = radius * dpScale;
            bounds.set(bubbleX - r, bubbleY - r, bubbleX + r, bubbleY + r);
            // RuntimeShader throws on software canvases
            final boolean liquid = drop != null && canvas.isHardwareAccelerated();
            if (liquid && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                final ProfileGiftOrbit.Satellite s = satellite;
                final float grow = s == null ? 0f : (float) s.grow;
                if (!hasIcon && symbol != null) {
                    final Bitmap atlas = symbol.atlas();
                    if (atlas != null) {
                        drop.setIcon(atlas);
                        hasIcon = true;
                    }
                }
                drop.setStars(starsData, dropSparkles.pack(starsData, radius, dropTime, grow, orbit.throb()));
                final float dim = DROP_DIM * Utilities.clamp01(-bubbleZ / DROP_DIM_DEPTH);
                final float liquidness = s == null ? 1f : (float) s.liquid;
                final float wobble = DROP_WOBBLE * (1f - 0.45f * Utilities.clamp01(grow)) * liquidness;
                // in the club the drops glow neon
                final float glow = (float) Math.min(s == null ? 0 : s.glow, 1.4) * (1f + 1.3f * night) + 0.25f * night;
                if (s != null) {
                    drop.set(radius, 1f / dpScale, dropTime, dropFlow, wobble, dim, glow, 1f + grow, (float) s.pullX, (float) s.pullY, (float) s.squashX, (float) s.squashY, bubbleAlpha);
                } else {
                    drop.set(radius, 1f / dpScale, dropTime, dropFlow, wobble, dim, glow, 1f, 0f, 0f, 0f, 0f, bubbleAlpha);
                }
                if (backdrop != null) {
                    drop.drawLens(canvas, backdrop.node, bubbleX, bubbleY, radius, dpScale, clubDim());
                }
                canvas.save();
                canvas.translate(bubbleX, bubbleY);
                canvas.scale(dpScale, dpScale);
                canvas.drawCircle(0, 0, drop.bodyReach(), drop.body);
                canvas.restore();
            } else {
                canvas.save();
                canvas.translate(bubbleX, bubbleY);
                final float scale = radius / BUBBLE_RADIUS;
                canvas.scale(scale, scale);
                if (gradientPaint != null) {
                    gradientPaint.setAlpha((int) (0xFF * bubbleAlpha));
                    canvas.drawCircle(0, 0, dp(BUBBLE_RADIUS) + dp(BUBBLE_GLOW), gradientPaint);
                }
                particles.process();
                particles.draw(canvas, Theme.multAlpha(0xFFFFFFFF, 0.9f), bubbleAlpha);
                canvas.restore();
            }
            if (emojiDrawable != null) {
                canvas.save();
                canvas.translate(bubbleX, bubbleY);
                final int side = (int) (r * BUBBLE_GIFT / BUBBLE_RADIUS);
                if (liquid) {
                    // the gift floats in the liquid, swaying ±5°
                    final float t = dropTime;
                    canvas.translate(r * 0.07f * (float) Math.sin(t * 0.43f), r * (0.06f * (float) Math.sin(t * 0.61f + 1f) + 0.03f * (float) Math.sin(t * 1.1f)));
                    canvas.rotate(5f * (float) Math.sin(t * 0.5f));
                }
                emojiDrawable.setBounds(-side / 2, -side / 2, side / 2, side / 2);
                emojiDrawable.setAlpha((int) (0xFF * bubbleAlpha));
                emojiDrawable.draw(canvas);
                canvas.restore();
            }
            if (liquid && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                canvas.save();
                canvas.translate(bubbleX, bubbleY);
                canvas.scale(dpScale, dpScale);
                final float reach = radius * 1.1f;
                canvas.drawRect(-reach, -reach, reach, reach, drop.front);
                canvas.restore();
            }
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
            final TLGen_User user = MessagesController.getInstance(currentAccount).getUser(dialogId);
            emojiStatus = user == null ? null : user.emoji_status;
        } else {
            final TLGen_User chat = MessagesController.getInstance(currentAccount).getUser(-dialogId);
            emojiStatus = chat == null ? null : chat.emoji_status;
        }
        if (emojiStatus instanceof TLRPC.TL_emojiStatusCollectible) {
            giftIds.add(((TLRPC.TL_emojiStatusCollectible) emojiStatus).collectible_id);
        }
        list = StarsController.getInstance(currentAccount).getProfileGiftsList(dialogId);
        if (list != null) {
            for (int i = 0; i < list.gifts.size(); i++) {
                final TLGen_SavedStarGift savedGift = list.gifts.get(i);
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
                if (bubbles && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.drop = GiftDropShader.create(g.color);
                    g.dropSparkles = new ProfileGiftSparkles(g.id);
                    if (g.patternDocument != null) {
                        g.symbol = new ProfileGiftSymbol(currentAccount, g.patternDocument);
                        if (isAttachedToWindow()) {
                            g.symbol.attach(this);
                        }
                    }
                }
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
                if (g.patternDrawable != null) g.patternDrawable.removeView(this);
                g.emojiDrawable = null;
                g.gradient = null;
                if (g.symbol != null) {
                    g.symbol.detach(this);
                    g.symbol = null;
                }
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

        if (bubbles) {
            final long[] ids = new long[gifts.size()];
            for (int i = 0; i < ids.length; ++i) {
                ids[i] = gifts.get(i).id;
            }
            orbit.setIds(ids, true);
        }

        if (changed)
            invalidate();
    }

    private final TimeInterpolator giftCollapseXInterpolator = new DecelerateInterpolator();
    private final TimeInterpolator giftCollapseYInterpolator = new LinearInterpolator();

    private final Paint bubblePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparklePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path sparklePath = new Path();
    private final Rect bubblePatternBounds = new Rect();
    private final PorterDuffColorFilter bubblePatternFilter = new PorterDuffColorFilter(0xfffaf7f1, PorterDuff.Mode.SRC_IN);
    private final RadialGradient bubbleHighlight = new RadialGradient(0f, 0f, 1f,
            0xffffffff, 0x00ffffff, Shader.TileMode.CLAMP);
    private final LinearGradient bubbleRimLight = new LinearGradient(-dpf2(17), -dpf2(23), dpf2(16), dpf2(21),
            new int[]{0xc1ffffff, 0x6bffffff, 0x18ffffff, 0x65ffffff},
            new float[]{0f, .27f, .69f, 1f}, Shader.TileMode.CLAMP);
    private final LinearGradient bubbleInnerRim = new LinearGradient(-dpf2(17), -dpf2(23), dpf2(16), dpf2(21),
            new int[]{0x3cffffff, 0x06ffffff, 0x20000000, 0x16ffffff},
            new float[]{0f, .38f, .74f, 1f}, Shader.TileMode.CLAMP);
    private final LinearGradient bubbleShade = new LinearGradient(-dpf2(12), -dpf2(16), dpf2(18), dpf2(23),
            new int[]{0x00000000, 0x02000000, 0x48000000},
            new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP);
    private final Paint avatarGlintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF avatarGlintBounds = new RectF();
    private final Matrix avatarGlintMatrix = new Matrix();
    private final Path avatarLightClip = new Path();
    private final PorterDuffXfermode additiveLight = new PorterDuffXfermode(PorterDuff.Mode.ADD);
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
    private float bubblePhase = .6f, bubbleTime;
    private float spinVelocity, spinX, cruiseDirection = 1f, cruiseSpeed, orbitUnitScale;
    private RenderNode bubbleBackdrop;
    private ProfileGiftBubbleLens bubbleLens;
    private boolean bubbleLensUnavailable;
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

    private void drawBubbleLens(Canvas canvas, Gift gift, float radius, float pullX, float pullY, float flow) {
        if (Build.VERSION.SDK_INT < 33 || !backdropReady || bubbleLensUnavailable) return;
        try {
            if (bubbleLens == null) bubbleLens = new ProfileGiftBubbleLens();
            if (gift.lensSurface == null) gift.lensSurface = new RenderNode("Profile gift lens");
            bubbleLensClip.set(bubbleOutline);
            lensMatrix.setScale(gift.bubbleScale, gift.bubbleScale);
            lensMatrix.postTranslate(gift.bubbleCenterX, gift.bubbleCenterY);
            bubbleLensClip.transform(lensMatrix);
            final int save = canvas.save();
            try {
                canvas.clipPath(bubbleLensClip);
                bubbleLens.draw(canvas, gift.lensSurface, bubbleBackdrop, gift.bubbleCenterX, gift.bubbleCenterY,
                        radius * gift.bubbleScale, pullX / radius, pullY / radius, flow, gift.bubbleAlpha * .94f);
            } finally {
                canvas.restoreToCount(save);
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            bubbleLensUnavailable = true;
            org.telegram.messenger.FileLog.e(e);
        }
    }

    private void drawSoftBubbleHighlight(Canvas canvas, float x, float y, float width, float height, float angle, float alpha) {
        final int save = canvas.save();
        canvas.translate(x, y);
        canvas.rotate(angle);
        canvas.scale(width, height);
        bubblePaint.setShader(bubbleHighlight);
        bubblePaint.setAlpha(Math.round(255f * alpha));
        canvas.drawCircle(0f, 0f, 1f, bubblePaint);
        bubblePaint.setShader(null);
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

        float x(float cos, float sin) {
            return radius * (cos * cosRoll - sin * sinTilt * sinRoll);
        }

        float y(float cos, float sin) {
            return radius * (cos * sinRoll + sin * sinTilt * cosRoll);
        }
    }

    // ProfileOrbit assigns the first three gifts to the middle, inner and outer rings.
    private static final OrbitRing[] ORBIT_RINGS = {
            new OrbitRing(125f, 26f, 29, -10),
            new OrbitRing(100f, 30f, 34, 14),
            new OrbitRing(149f, 22f, 25, 6)
    };

    private void buildBubbleOutline(float radius, float phase, float pullX, float pullY,
                                    float dentX, float dentY, float lift) {
        final float pullLength = (float) Math.hypot(pullX, pullY);
        final float ux = pullX / Math.max(1f, pullLength);
        final float uy = pullY / Math.max(1f, pullLength);
        final float stretch = Math.min(.65f, pullLength / radius);
        final float wobble = 1f - .28f * Utilities.clamp01(lift);
        for (int i = 0; i < BUBBLE_POINTS; i++) {
            final float angle = FULL_TURN * i / BUBBLE_POINTS;
            final float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
            final float facing = cos * ux + sin * uy;
            final float contour = 1f + wobble * (.079f * (float) Math.sin(angle * 2 + phase)
                    + .052f * (float) Math.sin(angle * 3 - phase * .93f)
                    + .026f * (float) Math.cos(angle * 4 + phase * .57f)
                    + .013f * (float) Math.sin(angle * 6 - phase * .46f));
            final float dent = Math.max(0f, cos * dentX + sin * dentY);
            final float edge = radius * (contour - dent * dent * 3.2f) / (1f + .25f * stretch);
            final float elongation = radius * stretch * facing * (.84f + .11f * facing);
            bubbleX[i] = edge * cos + elongation * ux + pullX * .4f;
            bubbleY[i] = edge * sin + elongation * uy + pullY * .4f;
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
        final boolean animate = active && isShown() && !LiteMode.isAnyPowerSaverApplied()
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
        if (animate && effects) bubbleTime += dt;
        cruiseSpeed = spinningBubbles ? 0f : cruiseDirection * .35f * (1f + .35f * groove) + spinVelocity;
        final float phaseStep = dt * cruiseSpeed;
        bubblePhase = (bubblePhase + phaseStep) % FULL_TURN;
        spinVelocity *= (float) Math.exp(-2.2f * dt);
        bubbleHitHeight = expandProgress <= .02f ? expandY : 0f;
        backdropReady = false;
        if (effects && !bubbleLensUnavailable) recordBubbleBackdrop(canvas);
        bubbleRimPaint.setColor(0xffffffff);
        bubbleRimPaint.setStyle(Paint.Style.STROKE);
        bubbleRimPaint.setStrokeCap(Paint.Cap.ROUND);
        orbitAvatarBounds.set(centerX - avatarWidth / 2f, centerY - avatarHeight / 2f,
                centerX + avatarWidth / 2f, centerY + avatarHeight / 2f);
        orbitAvatarClip.rewind();
        orbitAvatarClip.addOval(orbitAvatarBounds, Path.Direction.CW);

        final float outerRadius = ORBIT_RINGS[ORBIT_RINGS.length - 1].radius;
        orbitUnitScale = Math.min(getWidth() * .33f / outerRadius, avatarWidth / 120f);
        final float crowdScale = gifts.size() <= 3 ? 1f : Math.max(.5f, .92f - .06f * (gifts.size() - 4));
        bubbleDrawOrder.clear();
        for (int i = 0; i < gifts.size(); i++) {
            final Gift gift = gifts.get(i);
            final int ringIndex = i % ORBIT_RINGS.length;
            final int ringCount = (gifts.size() + ORBIT_RINGS.length - 1 - ringIndex) / ORBIT_RINGS.length;
            final OrbitRing ring = ORBIT_RINGS[ringIndex];
            final boolean held = gift == pressedGift && bubbleVelocity != null;
            if (held) {
                gift.phaseOffset = wrapOrbit(gift.phaseOffset - phaseStep);
            } else if (animate && !spinningBubbles) {
                final float targetSpeed = Utilities.clamp(-1.45f * gift.phaseOffset, 2.4f, -2.4f);
                gift.phaseVelocity = lerp(gift.phaseVelocity, targetSpeed, 1f - (float) Math.exp(-dt / .9f));
                gift.phaseOffset = wrapOrbit(gift.phaseOffset + gift.phaseVelocity * dt);
            }
            final float angle = bubblePhase + FULL_TURN * (ringIndex / 3f + (i / 3) / (float) ringCount) + gift.phaseOffset;
            gift.orbitRing = ring;
            resolveOrbitPose(gift, angle);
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
        if (animate && expandProgress <= .02f) strikeGifts(dt);
        for (Gift gift : gifts) {
            updateBubbleMotion(gift, dt, animate, effects);
        }
        if (effects && expandProgress < .12f) {
            for (Gift gift : bubbleDrawOrder) {
                updateAvatarGlint(gift, centerX, centerY, avatarWidth / 2f);
            }
            if (litActions != null) litActions.drawGiftLights(canvas, this);
        }

        for (Gift gift : bubbleDrawOrder) {
            final int save = canvas.save();
            final boolean lifted = gift == pressedGift && bubbleVelocity != null || gift.lift > .025f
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
            gift.drawBubble(canvas, bubbleTime, effects);
            canvas.restoreToCount(save);
        }
        if (animate) postInvalidateOnAnimation();
    }

    private static float wrapOrbit(float angle) {
        return (float) Math.atan2(Math.sin(angle), Math.cos(angle));
    }

    private void resolveOrbitPose(Gift gift, float angle) {
        final OrbitRing ring = gift.orbitRing;
        final float sin = (float) Math.sin(angle), cos = (float) Math.cos(angle);
        gift.orbitAngle = angle;
        gift.orbitX = ring.x(cos, sin) * orbitUnitScale;
        gift.orbitY = ring.y(cos, sin) * orbitUnitScale;
        gift.tangentX = ring.x(-sin, cos) * orbitUnitScale;
        gift.tangentY = ring.y(-sin, cos) * orbitUnitScale;
        gift.orbitDepth = sin * ring.cosTilt;
    }

    private float bubbleInset(float scale) {
        return Math.min(dpf2(25) * scale, getWidth() / 2f);
    }

    private void placeFloatingGift(Gift gift, float centerX, float centerY,
                                   float crowdScale, float alpha, float dt, boolean animate) {
        final boolean held = gift == pressedGift && bubbleVelocity != null;
        final float lift = Utilities.clamp01(gift.lift);
        final float enter = animate ? gift.animatedFloat.set(1f) : 1f;
        final float presence = Utilities.clamp01(enter);
        gift.spread = (.66f + .34f * enter) * collapseProgress;
        final float musicLevel = animate && musicPulse != null ? musicPulse.level() : 0f;
        final float distance = (float) Math.hypot(gift.orbitX, gift.orbitY) * gift.spread / AndroidUtilities.density;
        final float wave = musicLevel > 0f && !held ? musicPulse.orbitRipple(distance) : 0f;
        final float bass = musicLevel > 0f ? musicLevel * musicPulse.bass() : 0f;
        final float pulse = .12f * wave + .02f * bass;
        final float perspective = 1f + .32f * gift.orbitDepth * (1f - lift);
        final float scale = gift.orbitRing.size / 23f * 1.10f * crowdScale * perspective
                * lerp(.55f, 1f, enter) * (1f + 2f * lift) * (1f + pulse);
        final float inset = bubbleInset(scale);
        final float homeX = gift.homeX = Utilities.clamp(centerX + gift.orbitX * gift.spread,
                getWidth() - inset, inset);
        final float homeY = gift.homeY = centerY + gift.orbitY * gift.spread;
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
        gift.bubblePulse = .12f * Math.max(0f, wave) + .04f * bass;
        gift.bubbleAlpha = alpha * presence;
        gift.avatarGlintAlpha = 0f;
        gift.contactX = gift.contactY = 0f;
    }

    private void updateBubbleMotion(Gift gift, float dt, boolean animate, boolean effects) {
        final boolean held = gift == pressedGift && bubbleVelocity != null;
        if (!animate) {
            gift.hasCenter = false;
            gift.pullX = gift.pullY = gift.pullVelocityX = gift.pullVelocityY = 0f;
            gift.speedX = gift.speedY = gift.dentX = gift.dentY = gift.accelerationX = gift.accelerationY = 0f;
            return;
        }
        final float x = gift.bubbleCenterX, y = gift.bubbleCenterY;
        if (gift.hasCenter && dt > 0f) {
            final float blend = 1f - (float) Math.exp(-dt / .05f);
            final float previousSpeedX = gift.speedX, previousSpeedY = gift.speedY;
            gift.speedX = lerp(gift.speedX, (x - gift.lastCenterX) / dt, blend);
            gift.speedY = lerp(gift.speedY, (y - gift.lastCenterY) / dt, blend);
            gift.accelerationX = lerp(gift.accelerationX, (gift.speedX - previousSpeedX) / dt, blend);
            gift.accelerationY = lerp(gift.accelerationY, (gift.speedY - previousSpeedY) / dt, blend);
        }
        gift.lastCenterX = x;
        gift.lastCenterY = y;
        gift.hasCenter = true;
        final float radius = dpf2(23) * gift.bubbleScale;
        final float tether = held ? Math.min((float) Math.hypot(gift.offsetX, gift.offsetY) / dpf2(220), 1f) * .4f : 0f;
        final float offset = Math.max(1f, (float) Math.hypot(gift.offsetX, gift.offsetY));
        final float lagX = -gift.speedX * .03f - gift.offsetX / offset * radius * tether;
        final float lagY = -gift.speedY * .03f - gift.offsetY / offset * radius * tether;
        gift.pullVelocityX += (170f * (lagX - gift.pullX) - 12f * gift.pullVelocityX) * dt;
        gift.pullVelocityY += (170f * (lagY - gift.pullY) - 12f * gift.pullVelocityY) * dt;
        gift.pullX += gift.pullVelocityX * dt;
        gift.pullY += gift.pullVelocityY * dt;
        final float contact = Math.max(1f, (float) Math.hypot(gift.contactX, gift.contactY) / .30f);
        final float settle = 1f - (float) Math.exp(-dt / .08f);
        gift.dentX = lerp(gift.dentX, gift.contactX / contact, settle);
        gift.dentY = lerp(gift.dentY, gift.contactY / contact, settle);
        if (effects && gift.sparkles != null && radius > dpf2(1) && expandProgress <= .02f) {
            gift.sparkles.step(dt, gift.accelerationX / radius, gift.accelerationY / radius,
                    Utilities.clamp01(gift.bubblePulse * 8f));
        }
    }

    private void updateAvatarGlint(Gift gift, float centerX, float centerY, float avatarRadius) {
        final float dx = gift.bubbleCenterX - centerX, dy = gift.bubbleCenterY - centerY;
        final float distance = (float) Math.hypot(dx, dy);
        if (distance <= dpf2(2) || avatarRadius <= 0f) {
            gift.avatarGlintAlpha = 0f;
            return;
        }
        final float radius = dpf2(23) * gift.bubbleScale;
        final float gap = Math.max(0f, distance - avatarRadius - radius);
        final float depth = lerp(.55f, 1f, Utilities.clamp01(.5f + gift.orbitDepth * .75f));
        final float photoFade = Utilities.clamp01(1f - expandProgress / .12f);
        gift.avatarGlintAlpha = gift.bubbleAlpha * photoFade * depth * (float) Math.exp(-gap / dpf2(43));
        if (gift.avatarGlintAlpha > .01f) {
            gift.avatarGlintAngle = (float) Math.toDegrees(Math.atan2(dy, dx));
            gift.avatarGlintSpread = (float) Math.toDegrees(.38 + Math.asin(Math.min(.96f, radius / distance)));
            avatarGlintsVisible = true;
        }
    }

    private void strikeGifts(float dt) {
        if (dt <= 0f) return;
        for (Gift gift : gifts) {
            if (gift.returning && Math.hypot(gift.bubbleCenterX - gift.homeX, gift.bubbleCenterY - gift.homeY) < dp(3)
                    && Math.hypot(gift.velocityX, gift.velocityY) < dp(30)) {
                gift.returning = false;
            }
        }
        for (int i = 0; i < gifts.size(); i++) {
            final Gift a = gifts.get(i);
            if (a == pressedGift) continue;
            if (a.returning) strikeAvatar(a, dt);
            for (int j = i + 1; j < gifts.size(); j++) {
                final Gift b = gifts.get(j);
                if (b == pressedGift || !a.returning && !b.returning) continue;
                strikeGiftPair(a, b, dt);
            }
        }
    }

    private void strikeGiftPair(Gift a, Gift b, float dt) {
        final float radiusA = dpf2(23) * a.bubbleScale, radiusB = dpf2(23) * b.bubbleScale;
        final float gap = radiusA + radiusB + dpf2(3);
        final float depth = Utilities.clamp01(1f - Math.abs(physicalDepth(a) - physicalDepth(b)) / (gap * 1.6f));
        final float dx = b.bubbleCenterX - a.bubbleCenterX;
        final float dy = b.bubbleCenterY - a.bubbleCenterY;
        final float distance = (float) Math.hypot(dx, dy);
        if (depth <= 0f || distance >= gap) return;

        final float nx = distance > .01f ? dx / distance : 1f;
        final float ny = distance > .01f ? dy / distance : 0f;
        final float overlap = gap - distance;
        final float closing = (a.velocityX - b.velocityX) * nx + (a.velocityY - b.velocityY) * ny;
        final float impulse = depth * Math.min(dpf2(160), (260f * overlap + 36f * Math.max(0f, closing)) * dt * .5f);
        final float dent = depth * Math.min(.30f, overlap / Math.max(1f, Math.min(radiusA, radiusB)));
        a.contactX += nx * dent;
        a.contactY += ny * dent;
        b.contactX -= nx * dent;
        b.contactY -= ny * dent;
        pushGift(a, -nx * impulse, -ny * impulse);
        pushGift(b, nx * impulse, ny * impulse);
    }

    private float physicalDepth(Gift gift) {
        return gift.orbitDepth * gift.orbitRing.radius * orbitUnitScale * gift.spread;
    }

    private void strikeAvatar(Gift gift, float dt) {
        final float radius = orbitAvatarBounds.width() / 2f;
        final float reach = Utilities.clamp01(1f - Math.abs(physicalDepth(gift)) / Math.max(1f, radius));
        final float dx = gift.bubbleCenterX - orbitAvatarBounds.centerX();
        final float dy = gift.bubbleCenterY - orbitAvatarBounds.centerY();
        final float distance = (float) Math.hypot(dx, dy);
        final float overlap = radius + dpf2(16) * gift.bubbleScale - distance;
        if (reach <= 0f || overlap <= 0f) return;
        final float nx = distance > .01f ? dx / distance : 1f;
        final float ny = distance > .01f ? dy / distance : 0f;
        final float closing = -(gift.velocityX * nx + gift.velocityY * ny);
        final float impulse = reach * Math.min(dpf2(180), (260f * overlap + 40f * Math.max(0f, closing)) * dt);
        pushGift(gift, nx * impulse, ny * impulse);
    }

    private boolean isInsideOrbitAvatar(float x, float y) {
        final float rx = (x - orbitAvatarBounds.centerX()) / Math.max(1f, orbitAvatarBounds.width() / 2f);
        final float ry = (y - orbitAvatarBounds.centerY()) / Math.max(1f, orbitAvatarBounds.height() / 2f);
        return rx * rx + ry * ry < 1f;
    }

    private float orbitVelocity(Gift gift, float x, float y) {
        final float tangentX = gift.tangentX * gift.spread;
        final float tangentY = gift.tangentY * gift.spread;
        return (x * tangentX + y * tangentY) / Math.max(1f, tangentX * tangentX + tangentY * tangentY);
    }

    private void pushGift(Gift gift, float x, float y) {
        final float angularImpulse = .5f * orbitVelocity(gift, x, y);
        gift.phaseVelocity = Utilities.clamp(gift.phaseVelocity + angularImpulse, 8f, -8f);
        final float maxSpeed = dp(1500);
        gift.velocityX = Utilities.clamp(gift.velocityX + x - angularImpulse * gift.tangentX * gift.spread, maxSpeed, -maxSpeed);
        gift.velocityY = Utilities.clamp(gift.velocityY + y - angularImpulse * gift.tangentY * gift.spread, maxSpeed, -maxSpeed);
    }

    private RadialGradient giftLight(Gift gift) {
        if (gift.avatarTint == null) {
            gift.avatarTint = new RadialGradient(0, 0, 1,
                    new int[]{ColorUtils.blendARGB(gift.color, 0xffffffff, .08f),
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
            avatarGlintPaint.setAlpha(Math.round(191f * gift.bubbleAlpha * buttonAlpha * depth * reach * reach));
            canvas.drawOval(bounds, avatarGlintPaint);
        }
        avatarGlintPaint.setShader(null);
        avatarGlintPaint.setXfermode(null);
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
        final float radius = Math.min(width, height) * .5f;
        final float cx = avatarGlintBounds.centerX(), cy = avatarGlintBounds.centerY();
        avatarGlintPaint.setStyle(Paint.Style.STROKE);
        for (Gift gift : gifts) {
            if (gift.avatarGlintAlpha <= .01f) continue;
            final float angle = (float) Math.toRadians(gift.avatarGlintAngle);
            final float spread = gift.avatarGlintSpread;
            final float glowRadius = radius * Math.min(.95f, .32f + spread / 105f);
            final RadialGradient shader = giftLight(gift);
            avatarGlintMatrix.setScale(glowRadius, glowRadius);
            avatarGlintMatrix.postTranslate(cx + width * .5f * (float) Math.cos(angle),
                    cy + height * .5f * (float) Math.sin(angle));
            shader.setLocalMatrix(avatarGlintMatrix);
            avatarGlintPaint.setShader(shader);

            final float glowInset = Math.min(dpf2(5), radius * .15f);
            avatarGlintBounds.set(left + glowInset, top + glowInset, left + width - glowInset, top + height - glowInset);
            avatarGlintPaint.setStrokeWidth(Math.min(dpf2(12), radius * .32f));
            avatarGlintPaint.setAlpha(Math.round(gift.avatarGlintAlpha * 82));
            canvas.drawArc(avatarGlintBounds, gift.avatarGlintAngle - spread * 1.22f, spread * 2.44f, false, avatarGlintPaint);

            final float rimInset = Math.min(dpf2(1), radius * .05f);
            avatarGlintBounds.set(left + rimInset, top + rimInset, left + width - rimInset, top + height - rimInset);
            avatarGlintPaint.setStrokeWidth(dpf2(2.8f));
            avatarGlintPaint.setAlpha(Math.round(gift.avatarGlintAlpha * 171));
            canvas.drawArc(avatarGlintBounds, gift.avatarGlintAngle - spread, 2f * spread, false, avatarGlintPaint);
            avatarGlintPaint.setXfermode(additiveLight);
            avatarGlintPaint.setStrokeWidth(dpf2(.9f));
            avatarGlintPaint.setAlpha(Math.round(gift.avatarGlintAlpha * 89));
            canvas.drawArc(avatarGlintBounds, gift.avatarGlintAngle - spread, 2f * spread, false, avatarGlintPaint);
            avatarGlintPaint.setXfermode(null);
        }
        avatarGlintPaint.setShader(null);
        avatarGlintPaint.setXfermode(null);
        canvas.restoreToCount(save);
    }

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        bubbleHitHeight = 0;
        final boolean hadAvatarGlints = avatarGlintsVisible;
        avatarGlintsVisible = false;
        if (bubbles) {
            layoutBubbles();
            drawNativeBubbles(canvas, false);
            if (frontLayer != null) {
                frontLayer.invalidate();
            }
            return;
        }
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

    private final ArrayList<Gift> sortedGifts = new ArrayList<>();
    private boolean bubblesVisible;

    /** The drops' rings and physics, in dp. */
    private final ProfileGiftOrbit orbit = new ProfileGiftOrbit();
    private final float[] ringsExtent = new float[2];
    private static final float[] starsData = new float[ProfileGiftSparkles.COUNT * ProfileGiftSparkles.STRIDE];
    /** The frame the orbit was last stepped at (ms); the drops' clock (s) and their liquid's flow phase. */
    private long orbitTime;
    private float dropTime, dropFlow;

    /** The drops gift_light.agsl takes, and its numbers a drop. */
    private static final int LIGHT_DROPS = 16, LIGHT_STRIDE = 7;
    private final ProfileMusicPulseSource pulse = ProfileMusicPulseSource.TAP;
    private boolean listening;
    private IntSupplier clubColor;
    /** The club channel: to 1 while this profile's analysed music plays (in over 0.9 s, out over 0.6 s, no bounce). */
    private double club, clubVelocity;
    /** How much the music is in force (every profile: the avatar's pulse, the drops' dance), and the club's dark (a coloured profile only). */
    private float groove, night;
    private float avatarBeat = 1f;
    private float avatarCX, avatarCY, avatarR;
    private Object lightShader;
    private final float[] lightsClub = new float[LIGHT_DROPS * LIGHT_STRIDE];
    private final float[] lightsRim = new float[LIGHT_DROPS * LIGHT_STRIDE];
    private int lightCount;

    private static float smooth(float x) {
        return x * x * (3 - 2 * x);
    }

    private static float ramp(float x, float from, float to) {
        return Utilities.clamp01((x - from) / (to - from));
    }

    /** Draws what is behind the drops (the header's background) in this view's coordinates, for their lenses. */
    public interface LensBackground {
        void draw(Canvas canvas);
    }

    private LensBackground lensBackground;
    private GiftDropShader.Backdrop backBackdrop, frontBackdrop;

    public void setLensBackground(LensBackground background) {
        lensBackground = background;
    }

    /**
     * The drops' places this frame, from their physics ({@link ProfileGiftOrbit}) round the avatar's place in the open
     * header, stepped once a frame for both layers; while the header opens or closes they come out of the avatar.
     */
    private void layoutBubbles() {
        sortedGifts.clear();
        bubblesVisible = !gifts.isEmpty() && expandProgress < 1.0f && collapseProgress > 0f;
        if (!bubblesVisible) {
            orbitTime = 0;
            setAvatarBeat(1f);
            return;
        }
        final float realX = avatarContainer.getX();
        final float realY = avatarContainer.getY();
        final float realW = avatarContainer.getWidth() * avatarContainer.getScaleX();
        final float realH = avatarContainer.getHeight() * avatarContainer.getScaleY();

        final float sz = dpf2(96);
        final float ax = Math.min(realX, (getWidth() - sz) / 2f);
        final float ay = Math.max(realY, (maxExpandY - sz) / 2f);
        final float aw = Math.max(realW, sz);
        final float ah = Math.max(realH, sz);
        final float acx = ax + aw / 2f, acy = ay + ah / 2f;
        final float realCX = realX + realW / 2f, realCY = realY + realH / 2f;

        final float density = AndroidUtilities.density;
        final boolean moving = LiteMode.isEnabled(LiteMode.FLAG_PARTICLES);
        orbit.centerX = acx / density;
        orbit.centerY = acy / density;
        orbit.avatarRadius = aw / 2f / density;
        // the outer ring with its drops inside the screen
        orbit.scale = Math.min(1.0, (getWidth() / 2f / density - 4) / (176 + 22 * 1.4));
        orbit.minX = 0;
        orbit.minY = AndroidUtilities.statusBarHeight / density;
        orbit.maxX = getWidth() / density;
        orbit.maxY = expandY / density;
        // the rings turn whatever the particles: the drops behind the avatar come round
        orbit.setCruise(reduceMotion ? 0 : DROP_CRUISE);
        final long now = SystemClock.uptimeMillis();
        double dt = 0;
        if (orbitTime != now) {
            dt = orbitTime == 0 ? 0 : Math.min(now - orbitTime, 100) / 1000.0;
            orbitTime = now;
            pulse.step(dt, currentAccount, dialogId);
            final double target = pulse.isAnalysed() ? 1 : 0;
            final double omega = 2 * Math.PI / (target > 0 ? 0.9 : 0.6);
            if (dt > 0) {
                clubVelocity += (omega * omega * (target - club) - 2 * omega * clubVelocity) * dt;
                club += clubVelocity * dt;
                if (Math.abs(club - target) < 0.001 && Math.abs(clubVelocity) < 0.001) {
                    club = target;
                    clubVelocity = 0;
                }
            }
            orbit.step(dt, now / 1000.0, reduceMotion, pulse);
            if (moving && dt > 0) {
                dropTime = (float) ((dropTime + dt) % 3600);
                dropFlow = (float) ((dropFlow + DROP_FLOW_SPEED * dt) % 3600);
            }
        }
        orbit.ringsExtent(ringsExtent);
        spinAreaCX = acx;
        spinAreaCY = acy;
        spinAreaHalfW = ringsExtent[0] * density;
        spinAreaHalfH = ringsExtent[1] * density;
        final float closedAlpha = Utilities.clamp01((expandY - (AndroidUtilities.statusBarHeight + ActionBar.getCurrentActionBarHeight())) / dp(50));

        for (int i = 0; i < gifts.size(); ++i) {
            final Gift gift = gifts.get(i);
            final ProfileGiftOrbit.Satellite s = orbit.find(gift.id);
            gift.satellite = s;
            if (s == null) {
                continue;
            }
            if (dt > 0 && gift.dropSparkles != null) {
                gift.dropSparkles.step(dt, s.x, s.y, s.radius, s.grow);
            }
            float gx = (float) s.x * density, gy = (float) s.y * density;
            float radius = (float) s.radius;

            final float enter = Utilities.clamp01((float) s.presence);
            final float collapseWithEnter = isOpening || enter >= 1f ? collapseProgress : Math.min(enter, collapseProgress);
            final float delay = s.ringIndex * 0.16f;
            final float collapse = collapseWithEnter >= 1f - delay ? 1f : Utilities.clamp01((collapseWithEnter - 0.32f + delay) / 0.68f);
            if (collapse < 1f) {
                gx = lerp(realCX, gx, giftCollapseXInterpolator.getInterpolation(collapse));
                gy = lerp(realCY, gy, giftCollapseYInterpolator.getInterpolation(collapse));
                radius = lerp(radius / 2f, radius, collapse);
            }

            gift.bubbleX = gx;
            gift.bubbleY = gy;
            gift.bubbleRadius = radius;
            gift.bubbleZ = (float) s.z;
            gift.bubbleOrder = (float) s.order();
            // the far side a bit fainter
            final float depth = Utilities.clamp((float) s.z / 100f, 1f, -1f);
            gift.bubbleAlpha = (1.0f - expandProgress) * (1.0f - actionBarProgress) * closedAlpha * lerp(0.75f, 1f, (depth + 1f) / 2f);
            sortedGifts.add(gift);
        }
        Collections.sort(sortedGifts, (a, b) -> Float.compare(a.bubbleOrder, b.bubbleOrder));

        avatarCX = realCX / density;
        avatarCY = realCY / density;
        avatarR = realW / 2f / density;
        // less as the photo opens and as the header closes
        groove = (float) Math.max(club, 0) * (1f - actionBarProgress) * (1f - smooth(ramp(expandProgress, 0.05f, 0.6f))) * smooth(ramp(collapseProgress, 0f, 0.5f));
        night = clubColor != null && clubColor.getAsInt() != 0 ? groove : 0f;
        setAvatarBeat(moving && groove > 0.001f ? 1f + (float) (0.05 * pulse.ripple(0)) * groove : 1f);
        lightCount = 0;
        for (int i = 0; i < sortedGifts.size() && lightCount < LIGHT_DROPS; ++i) {
            final Gift gift = sortedGifts.get(i);
            final ProfileGiftOrbit.Satellite s = gift.satellite;
            if (gift.drop == null || s == null) continue;
            final int o = lightCount * LIGHT_STRIDE;
            final float r = ((gift.color >> 16) & 0xFF) / 255f, g = ((gift.color >> 8) & 0xFF) / 255f, b = (gift.color & 0xFF) / 255f;
            lightsClub[o] = lightsRim[o] = gift.bubbleX / density;
            lightsClub[o + 1] = lightsRim[o + 1] = gift.bubbleY / density;
            lightsClub[o + 2] = gift.bubbleRadius * gift.bubbleAlpha;
            lightsRim[o + 2] = gift.bubbleRadius;
            lightsClub[o + 3] = lightsRim[o + 3] = r;
            lightsClub[o + 4] = lightsRim[o + 4] = g;
            lightsClub[o + 5] = lightsRim[o + 5] = b;
            lightsClub[o + 6] = (float) s.glow;
            // drops behind the avatar light it at 0.55
            lightsRim[o + 6] = (gift.bubbleZ > 0 ? 1f : 0.55f) * gift.bubbleAlpha;
            lightCount++;
        }
    }

    private void drawNativeBubbles(Canvas canvas, boolean front) {
        if (!bubblesVisible) {
            return;
        }
        GiftDropShader.Backdrop backdrop = null;
        if (lensBackground != null && canvas.isHardwareAccelerated() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backdrop = recordBackdrop(front);
        }
        canvas.save();
        canvas.clipRect(0, 0, getWidth(), expandY);
        if (canvas.isHardwareAccelerated() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (front) {
                drawRim(canvas);
            } else {
                drawClub(canvas);
            }
        }
        for (int i = 0; i < sortedGifts.size(); ++i) {
            final Gift gift = sortedGifts.get(i);
            if (gift.bubbleOrder >= 0 == front) {
                gift.drawBubble(canvas, backdrop);
            }
        }
        canvas.restore();
        if (!front && (LiteMode.isEnabled(LiteMode.FLAG_PARTICLES) || orbit.isMoving() || pulse.needsFrames() || club != 0 || clubVelocity != 0)) {
            // they keep going round
            postInvalidateOnAnimation();
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    private GiftLightShader light() {
        if (lightShader == null) {
            lightShader = GiftLightShader.create();
            if (lightShader == null) {
                lightShader = Boolean.FALSE;
            }
        }
        return lightShader instanceof GiftLightShader ? (GiftLightShader) lightShader : null;
    }

    private static boolean isInsideBubble(Gift gift, float x, float y) {
        if (!gift.bounds.contains(x, y)) return false;
        final float dx = (x - gift.bounds.centerX()) / Math.max(1f, gift.bounds.width() * .5f);
        final float dy = (y - gift.bounds.centerY()) / Math.max(1f, gift.bounds.height() * .5f);
        return dx * dx + dy * dy <= 1f;
    }

    private static float softenBubbleEdge(float value, float min, float max) {
        final float limit = dpf2(16);
        final float edge = Utilities.clamp(value, max, min);
        return edge + limit * (float) Math.tanh((value - edge) / limit);
    }

    private static final long BUBBLE_TAP_MS = 500;
    /** How much the club darkens the background (without its light): the lenses show it so. */
    private float clubDim() {
        if (night <= 0.001f) {
            return 0f;
        }
        final float bass = LiteMode.isEnabled(LiteMode.FLAG_PARTICLES) ? (float) (pulse.on * pulse.music.bass) : 0f;
        return night * (0.5f - 0.14f * bass);
    }

    /** The night club over the header's background, under the drops and the photo. */
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    private void drawClub(Canvas canvas) {
        if (night <= 0.001f) {
            return;
        }
        final GiftLightShader light = light();
        if (light == null) {
            return;
        }
        final int color = clubColor.getAsInt();
        // the flash without gifts: the background's centre, 30 % towards white
        final int fallback = Theme.blendOver(color, 0x4DFFFFFF);
        final boolean beats = LiteMode.isEnabled(LiteMode.FLAG_PARTICLES);
        final float on = (float) pulse.on;
        light.setClub(avatarCX, avatarCY, avatarR, night, beats ? on * (float) pulse.music.beat : 0f, beats ? on * (float) pulse.music.bass : 0f, fallback, lightsClub, lightCount);
        light.drawClub(canvas, getWidth(), expandY, AndroidUtilities.density);
    }

    /** The drops' light on the avatar's rim, while the photo is a circle. */
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    private void drawRim(Canvas canvas) {
        final float alpha = (1f - smooth(ramp(expandProgress, 0f, 0.1f))) * (1f - actionBarProgress);
        if (lightCount == 0 || alpha <= 0.01f || avatarR <= 1f) {
            return;
        }
        final GiftLightShader light = light();
        if (light == null) {
            return;
        }
        light.setRim(avatarCX, avatarCY, avatarR, lightsRim, lightCount, alpha);
        final float density = AndroidUtilities.density;
        final float half = avatarR * 1.04f + 4f;
        canvas.save();
        canvas.scale(density, density);
        canvas.drawRect(avatarCX - half, avatarCY - half, avatarCX + half, avatarCY + half, light.rim);
        canvas.restore();
    }

    /** What the lenses of a layer refract: the header's background, and the avatar under the drops in front of it. */
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    private GiftDropShader.Backdrop recordBackdrop(boolean front) {
        GiftDropShader.Backdrop backdrop = front ? frontBackdrop : backBackdrop;
        if (backdrop == null) {
            backdrop = new GiftDropShader.Backdrop();
            if (front) {
                frontBackdrop = backdrop;
            } else {
                backBackdrop = backdrop;
            }
        }
        final Canvas c = backdrop.begin(getWidth(), getHeight());
        lensBackground.draw(c);
        if (front && avatarContainer.getVisibility() == VISIBLE && avatarContainer.getAlpha() > 0f) {
            c.save();
            c.translate(avatarContainer.getLeft(), avatarContainer.getTop());
            c.concat(avatarContainer.getMatrix());
            avatarContainer.draw(c);
            c.restore();
        }
        backdrop.end();
        return backdrop;
    }

    public Gift getGiftUnder(float x, float y) {
        if (AppearanceConfig.profileV2()) {
            if (y < 0 || y >= bubbleHitHeight || expandProgress >= 1f) return null;
            if (pressedGift != null && isInsideBubble(pressedGift, x, y)) return pressedGift;
            final boolean overAvatar = isInsideOrbitAvatar(x, y);
            for (int i = bubbleDrawOrder.size() - 1; i >= 0; i--) {
                final Gift gift = bubbleDrawOrder.get(i);
                if ((!overAvatar || gift.orbitZ >= 0f) && isInsideBubble(gift, x, y)) return gift;
            }
            return null;
        }
        for (int i = 0; i < gifts.size(); ++i) {
            if (gifts.get(i).bounds.contains(x, y))
                return gifts.get(i);
        }
        return null;
    }

    private float spinAreaCX, spinAreaCY, spinAreaHalfW, spinAreaHalfH;
    /** A finger on the drops: a drop held from the touch down, or the rings spun by a horizontal swipe. */
    private boolean touchHolding, touchSpinning, touchTracking;
    private float touchDownX, touchDownY;
    private VelocityTracker touchTracker;

    /** Whether a touch at (x, y) of this view is the drops': on one, or a horizontal swipe round the avatar. */
    public boolean isInSpinArea(float x, float y) {
        if (!bubbles || !active || !bubblesVisible || getVisibility() != VISIBLE || getAlpha() < 1f || expandProgress > 0f || collapseProgress < 1f || y > expandY) {
            return false;
        }
        return Math.abs(x - spinAreaCX) <= spinAreaHalfW && Math.abs(y - spinAreaCY) <= spinAreaHalfH;
    }

    /** Whether the touch is the drops' now. */
    public boolean isSpinning() {
        return touchHolding || touchSpinning;
    }

    /**
     * A touch of the screen, (x, y) in this view's coordinates, before its views get it: true while the touch is the
     * drops' (the others are to be cancelled then). A drop is taken at once and follows the finger; let go, it flies back
     * to its ring, a tap opens its gift. A horizontal swipe elsewhere round the avatar spins the rings.
     */
    public boolean onSpinTouchEvent(MotionEvent e, float x, float y) {
        final float density = AndroidUtilities.density;
        final double now = SystemClock.uptimeMillis() / 1000.0;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                touchHolding = touchSpinning = touchTracking = false;
                if (!isInSpinArea(x, y)) {
                    return false;
                }
                touchDownX = x;
                touchDownY = y;
                if (touchTracker == null) {
                    touchTracker = VelocityTracker.obtain();
                } else {
                    touchTracker.clear();
                }
                touchTracker.addMovement(e);
                // no swipe of the screens above starts here: a horizontal one is the drops'
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                final ProfileGiftOrbit.Satellite hit = orbit.hit(x / density, y / density);
                if (hit != null) {
                    orbit.grab(hit, now);
                    touchHolding = true;
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    invalidate();
                    return true;
                }
                touchTracking = true;
                return false;
            }
            case MotionEvent.ACTION_MOVE: {
                if (!touchHolding && !touchSpinning && !touchTracking) {
                    return false;
                }
                if (touchTracker != null) {
                    touchTracker.addMovement(e);
                }
                final float dx = x - touchDownX, dy = y - touchDownY;
                if (touchTracking) {
                    final int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
                    if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.2f) {
                        touchTracking = false;
                        touchSpinning = true;
                        orbit.startSpin();
                    } else {
                        if (Math.abs(dy) > slop) {
                            touchTracking = false;
                        }
                        return false;
                    }
                }
                orbit.drag(dx / density, dy / density);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                final boolean claimed = touchHolding || touchSpinning;
                if (claimed) {
                    if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                        float vx = 0, vy = 0;
                        if (touchTracker != null) {
                            touchTracker.addMovement(e);
                            touchTracker.computeCurrentVelocity(1000);
                            vx = touchTracker.getXVelocity() / density;
                            vy = touchTracker.getYVelocity() / density;
                        }
                        final ProfileGiftOrbit.Satellite held = touchHolding ? orbit.holding() : null;
                        final int event = orbit.release((x - touchDownX) / density, (y - touchDownY) / density, vx, vy, now, reduceMotion);
                        if (event == ProfileGiftOrbit.EVENT_TAPPED && held != null) {
                            for (Gift gift : gifts) {
                                if (gift.id == held.id) {
                                    onGiftClick(gift);
                                    break;
                                }
                            }
                        }
                    } else {
                        orbit.cancelTouch();
                    }
                    invalidate();
                }
                touchHolding = touchSpinning = touchTracking = false;
                if (touchTracker != null) {
                    touchTracker.recycle();
                    touchTracker = null;
                }
                return claimed;
            }
        }
        return isSpinning();
    }

    private Gift pressedGift;
    private VelocityTracker bubbleVelocity;
    private int bubblePointerId;
    private float downX, downY, holdX, holdY, dragX, dragY;
    private boolean bubbleTap, spinningBubbles;

    private boolean handleBubbleTouch(MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            finishBubbleGesture();
            if (event.getX() < dp(16)) return false;
            pressedGift = getGiftUnder(event.getX(), event.getY());
            if (pressedGift == null && (yOutsideSpinArea(event.getY()) || event.getX() > getWidth() - dp(20)
                    || orbitAvatarBounds.contains(event.getX(), event.getY()))) return false;
            bubblePointerId = event.getPointerId(0);
            downX = event.getX();
            downY = event.getY();
            spinX = downX;
            bubbleVelocity = VelocityTracker.obtain();
            bubbleVelocity.addMovement(event);
            if (pressedGift != null) {
                bubbleTap = true;
                dragX = holdX = pressedGift.bubbleCenterX;
                dragY = holdY = pressedGift.bubbleCenterY;
                pressedGift.returning = false;
                pressedGift.phaseVelocity = 0f;
                getParent().requestDisallowInterceptTouchEvent(true);
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                invalidate();
            }
            return true;
        }
        if (bubbleVelocity == null) return false;
        bubbleVelocity.addMovement(event);
        final int pointer = event.findPointerIndex(bubblePointerId);
        if (action == MotionEvent.ACTION_CANCEL || pointer < 0
                || action == MotionEvent.ACTION_POINTER_UP && event.getActionIndex() == pointer) {
            if (pressedGift != null) releaseBubble(pressedGift, 0f, 0f);
            finishBubbleGesture();
        } else if (action == MotionEvent.ACTION_MOVE) {
            final float dx = event.getX(pointer) - downX;
            final float dy = event.getY(pointer) - downY;
            if (pressedGift != null) {
                dragX = holdX + dx;
                dragY = holdY + dy;
                bubbleTap &= dx * dx + dy * dy < dpf2(8) * dpf2(8);
            } else {
                if (!spinningBubbles && Math.abs(dx) > dpf2(8) && Math.abs(dx) > Math.abs(dy)) {
                    spinningBubbles = true;
                    spinVelocity = 0f;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (spinningBubbles) {
                    final float x = event.getX(pointer);
                    bubblePhase = (bubblePhase - (x - spinX) / spinRadius()) % FULL_TURN;
                    spinX = x;
                }
            }
        } else if (action == MotionEvent.ACTION_UP) {
            final Gift gift = pressedGift;
            final float dx = event.getX(pointer) - downX, dy = event.getY(pointer) - downY;
            final boolean click = gift != null && bubbleTap && dx * dx + dy * dy < dpf2(8) * dpf2(8)
                    && event.getEventTime() - event.getDownTime() < BUBBLE_TAP_MS;
            bubbleVelocity.computeCurrentVelocity(1000, dp(1500));
            final float vx = bubbleVelocity.getXVelocity(bubblePointerId), vy = bubbleVelocity.getYVelocity(bubblePointerId);
            if (spinningBubbles) {
                final float speed = Utilities.clamp(-vx / spinRadius(), 8f, -8f);
                if (Math.abs(speed) > .25f) cruiseDirection = Math.signum(speed);
                spinVelocity = speed - cruiseDirection * .35f;
            } else if (gift != null && !click) {
                releaseBubble(gift, vx, vy);
            }
            finishBubbleGesture();
            if (click) onGiftClick(gift);
        }
        invalidate();
        return true;
    }

    private void releaseBubble(Gift gift, float vx, float vy) {
        if (gift.orbitRing == null || gift.spread < .05f) return;
        final float centerX = orbitAvatarBounds.centerX(), centerY = orbitAvatarBounds.centerY();
        final float scale = orbitUnitScale * gift.spread;
        final float inset = bubbleInset(gift.bubbleScale);
        final OrbitRing ring = gift.orbitRing;
        float nearestAngle = 0f, nearestDistance = Float.POSITIVE_INFINITY;
        // Only the visible half is a landing spot. Keep the offset from it so release never snaps.
        for (int step = 0; step <= 48; step++) {
            final float angle = (float) Math.PI * (.08f + .84f * step / 48f);
            final float sin = (float) Math.sin(angle), cos = (float) Math.cos(angle);
            final float x = Utilities.clamp(centerX + ring.x(cos, sin) * scale, getWidth() - inset, inset);
            final float y = centerY + ring.y(cos, sin) * scale;
            final float dx = x - gift.bubbleCenterX, dy = y - gift.bubbleCenterY;
            final float distance = dx * dx + dy * dy;
            if (distance < nearestDistance) {
                nearestAngle = angle;
                nearestDistance = distance;
            }
        }

        gift.phaseOffset = wrapOrbit(gift.phaseOffset + nearestAngle - gift.orbitAngle);
        resolveOrbitPose(gift, nearestAngle);
        gift.homeX = Utilities.clamp(centerX + gift.orbitX * gift.spread, getWidth() - inset, inset);
        gift.homeY = centerY + gift.orbitY * gift.spread;
        gift.offsetX = gift.bubbleCenterX - gift.homeX;
        gift.offsetY = gift.bubbleCenterY - gift.homeY;
        final float along = Utilities.clamp(orbitVelocity(gift, vx, vy), 8f, -8f);
        gift.phaseVelocity = along - cruiseSpeed;
        gift.velocityX = vx - along * gift.tangentX * gift.spread;
        gift.velocityY = vy - along * gift.tangentY * gift.spread;
        final float speed = Math.max(1f, (float) Math.hypot(gift.velocityX, gift.velocityY) / dp(1500));
        gift.velocityX /= speed;
        gift.velocityY /= speed;
        gift.returning = true;
    }

    private void finishBubbleGesture() {
        if (bubbleVelocity == null) return;
        bubbleVelocity.recycle();
        bubbleVelocity = null;
        if ((pressedGift != null || spinningBubbles) && getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(false);
        }
        pressedGift = null;
        bubbleTap = spinningBubbles = false;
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
        if (!active || bubbles) return false;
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
