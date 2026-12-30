package org.telegram.ui.Components.chat;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.RoundedCorner;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.blur3.BlurredBackgroundWithFadeDrawable;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.inset.InAppKeyboardInsetView;
import org.telegram.ui.Components.inset.WindowInsetsProvider;

public class ChatInputViewsContainer extends FrameLayout implements Theme.Colorable {
    public static final int INPUT_BUBBLE_RADIUS = 22;
    public static final int INPUT_KEYBOARD_RADIUS = 29;

    public static final int INPUT_BUBBLE_BOTTOM = 9;

    private WindowInsetsProvider windowInsetsProvider;

    private final View fadeView;
    private final FrameLayout inputIslandBubbleContainer;
    private final FrameLayout inAppKeyboardBubbleContainer;

    public ChatInputViewsContainer(@NonNull Context context) {
        super(context);

        inputIslandBubbleContainer = new FrameLayout(context);
        addView(inputIslandBubbleContainer,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        inAppKeyboardBubbleContainer = new FrameLayout(context) {
            @Override
            public void addView(View child, int width, int height) {
                super.addView(child, width, height);
                checkViewsPositions();
            }
        };
        addView(inAppKeyboardBubbleContainer,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        fadeView = new View(context) {
            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                if (backgroundWithFadeDrawable != null) {
                    backgroundWithFadeDrawable.draw(canvas);
                }
                super.dispatchDraw(canvas);
            }
        };
    }

    public View getFadeView() {
        return fadeView;
    }

    public void setWindowInsetsProvider(WindowInsetsProvider windowInsetsProvider) {
        this.windowInsetsProvider = windowInsetsProvider;
    }



    public boolean drawInputBackground = true;

    /** [DICTATION] draws the listening / enhancing glow right above the input island's glass. */
    public interface IslandDrawer {
        void draw(Canvas canvas, Rect island);
    }

    public IslandDrawer dictationDrawer; // [DICTATION]
    public IslandDrawer voiceRimDrawer; // [VOICE-RIM-WAVES] Night: the recording's light pulses along the island's rim
    public IslandDrawer aiGlowDrawer; // [AI-ALWAYS] subtle Night glint around the island while the AI rewrite runs
    public BlurredBackgroundDrawable blurredBackgroundDrawable;
    private BlurredBackgroundDrawable underKeyboardBackgroundDrawable;
    private BlurredBackgroundDrawable composerLeftDrawable, composerRightDrawable, composerPreviewDrawable;
    private final Rect composerPreviewBounds = new Rect();
    private Boolean composerGlassEnabled;
    private int composerStyleRevision = Integer.MIN_VALUE;
    private final Rect composerFieldBounds = new Rect(), composerLeftBounds = new Rect(), composerRightBounds = new Rect();

    public void setSplitComposerDrawables(BlurredBackgroundDrawable left, BlurredBackgroundDrawable right,
                                          BlurredBackgroundDrawable preview) {
        composerLeftDrawable = left;
        composerRightDrawable = right;
        composerPreviewDrawable = preview;
        for (BlurredBackgroundDrawable drawable : new BlurredBackgroundDrawable[]{left, right, preview}) {
            app.freezgram.ChatComposerGlass.refresh(drawable);
            drawable.setPadding(dp(7));
            drawable.setRadius(dp(INPUT_BUBBLE_RADIUS));
        }
    }

    protected boolean useSplitComposer() {
        return false;
    }

    protected boolean hasInlineComposerSend() {
        return false;
    }

    protected int getSplitComposerButtonExtraDp() {
        return 0;
    }

    protected View getSplitComposerAttachmentButton() {
        return null;
    }

    protected float getComposerPreviewHeight() {
        return 0f;
    }

    public void setInputIslandBubbleDrawable(BlurredBackgroundDrawable drawable) {
        blurredBackgroundDrawable = drawable;
        blurredBackgroundDrawable.setPadding(dp(7));
        blurredBackgroundDrawable.setRadius(dp(INPUT_BUBBLE_RADIUS));
    }

    public void setUnderKeyboardBackgroundDrawable(BlurredBackgroundDrawable drawable) {
        underKeyboardBackgroundDrawable = drawable;
        underKeyboardBackgroundDrawable.enableInAppKeyboardOptimization();
        underKeyboardBackgroundDrawable.setRadius(dp(INPUT_KEYBOARD_RADIUS), dp(INPUT_KEYBOARD_RADIUS), 0, 0);
        underKeyboardBackgroundDrawable.setThickness(dp(32));
        underKeyboardBackgroundDrawable.setIntensity(0.4f);
    }

    /** also called on every theme update (Theme.Colorable) */
    @Override
    public void updateColors() {
        if (blurredBackgroundDrawable != null) {
            blurredBackgroundDrawable.updateColors();
        }
        if (underKeyboardBackgroundDrawable != null) {
            underKeyboardBackgroundDrawable.updateColors();
        }
        if (composerLeftDrawable != null) composerLeftDrawable.updateColors();
        if (composerRightDrawable != null) composerRightDrawable.updateColors();
        if (composerPreviewDrawable != null) composerPreviewDrawable.updateColors();
        invalidate();
    }


    @NonNull
    public FrameLayout getInputIslandBubbleContainer() {
        return inputIslandBubbleContainer;
    }

    @NonNull
    public FrameLayout getInAppKeyboardBubbleContainer() {
        return inAppKeyboardBubbleContainer;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        checkViewsPositions();
        checkInAppKeyboardChild();
    }



    private void checkInAppKeyboardViewHeight() {
        LayoutParams lp = (LayoutParams) inAppKeyboardBubbleContainer.getLayoutParams();

        final int oldHeight = lp.height;
        final int newHeight = windowInsetsProvider.getInAppKeyboardRecommendedViewHeight();

        if (oldHeight != newHeight) {
            lp.height = newHeight;
            requestLayout();
        }
    }

    private final Path underKeyboardPath = new Path();

    private int currentBlurredHeight;
    private void checkBlurredHeight(boolean force) {
        checkViewsPositions();

        final int blurredHeight = inputBubbleHeightRound + dp(INPUT_BUBBLE_BOTTOM) + Math.round(maxBottomInset) + getInputLiftPx();
        if (currentBlurredHeight != blurredHeight || force) {
            currentBlurredHeight = blurredHeight;

            final int r = dp(INPUT_KEYBOARD_RADIUS);
            tmpRectF.set(0, getMeasuredHeight() - imeBottomInset, getMeasuredWidth(), getMeasuredHeight());
            underKeyboardPath.rewind();
            underKeyboardPath.addRoundRect(tmpRectF, new float[] {r, r, r, r, 0, 0, 0, 0}, Path.Direction.CW);
            underKeyboardPath.close();
            invalidate();
        }
    }

    private float maxBottomInset;
    private float imeBottomInset;
    private boolean needDrawInAppKeyboard;

    public void checkInsets() {
        maxBottomInset = windowInsetsProvider.getAnimatedMaxBottomInset();
        imeBottomInset = windowInsetsProvider.getAnimatedImeBottomInset();

        needDrawInAppKeyboard = windowInsetsProvider.inAppViewIsVisible();

        if ((inAppKeyboardBubbleContainer.getVisibility() == VISIBLE) != needDrawInAppKeyboard) {
            inAppKeyboardBubbleContainer.setVisibility(needDrawInAppKeyboard ? VISIBLE : GONE);
        }

        checkInAppKeyboardViewHeight();
        checkBlurredHeight(false);
        checkInAppKeyboardChild();

        if (underKeyboardBackgroundDrawable != null) {
            int leftBottomRadius = 0;
            int rightBottomRadius = 0;
            if (Build.VERSION.SDK_INT >= 31) {
                final WindowInsets insets = getRootWindowInsets();
                if (insets != null) {
                    final RoundedCorner bottomLeft = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT);
                    final RoundedCorner bottomRight = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT);
                    leftBottomRadius = bottomLeft == null ? 0 : bottomLeft.getRadius();
                    rightBottomRadius = bottomRight == null ? 0 : bottomRight.getRadius();
                }
            }
            underKeyboardBackgroundDrawable.setRadius(dp(INPUT_KEYBOARD_RADIUS), dp(INPUT_KEYBOARD_RADIUS), rightBottomRadius, leftBottomRadius, true);
        }
    }

    private int inputSideInset;

    /** Shared by the preliminary chat measurement and this container's final measurement. */
    public int getInputSideInsetForWidth(int width) {
        int requested = app.exteraless.appearance.AppearanceConfig.chatComposerStyle() == 1
                ? dp(app.exteraless.appearance.AppearanceConfig.composerSideInset()) : 0;
        return Math.min(requested, Math.max(0, (width - dp(240)) / 2));
    }

    private void applyInputSideInsets(int width) {
        inputSideInset = getInputSideInsetForWidth(width);
        LayoutParams params = (LayoutParams) inputIslandBubbleContainer.getLayoutParams();
        if (params.leftMargin != inputSideInset || params.rightMargin != inputSideInset) {
            params.leftMargin = params.rightMargin = inputSideInset;
            inputIslandBubbleContainer.setLayoutParams(params);
        }
    }

    public int getInputLiftPx() {
        return app.exteraless.appearance.AppearanceConfig.chatComposerStyle() == 1
                ? dp(app.exteraless.appearance.AppearanceConfig.composerBottomLift()) : 0;
    }

    public float getInputBubbleOccupiedHeight() {
        return inputBubbleHeight + getInputLiftPx();
    }

    private void checkViewsPositions() {
        inputIslandBubbleContainer.setTranslationY(-maxBottomInset - dp(INPUT_BUBBLE_BOTTOM) - getInputLiftPx());
        inAppKeyboardBubbleContainer.setTranslationY(inAppKeyboardBubbleContainer.getMeasuredHeight() - imeBottomInset);
    }


    private void checkInAppKeyboardChild() {
        final int navbarHeight = windowInsetsProvider.getCurrentNavigationBarInset();
        final float keyboardHeight = windowInsetsProvider.getAnimatedImeBottomInset();

        for (int a = 0, N = inAppKeyboardBubbleContainer.getChildCount(); a < N; a++) {
            final View child = inAppKeyboardBubbleContainer.getChildAt(a);
            if (child instanceof InAppKeyboardInsetView) {
                InAppKeyboardInsetView insetView = (InAppKeyboardInsetView) child;
                insetView.applyNavigationBarHeight(navbarHeight);
                insetView.applyInAppKeyboardAnimatedHeight(keyboardHeight);
            }
        }
    }



    /* */

    private float inputBubbleOffsetLeft;
    private float inputBubbleOffsetRight;

    private float inputBubbleHeight;
    private int inputBubbleHeightRound;
    public void setInputBubbleHeight(float height) {
        inputBubbleHeight = height;
        inputBubbleHeightRound = Math.round(inputBubbleHeight);
        checkBlurredHeight(false);
    }

    public void setInputBubbleOffsets(float left, float right) {
        inputBubbleOffsetLeft = left;
        inputBubbleOffsetRight = right;
        invalidate();
    }

    public float getInputBubbleHeight() {
        return inputBubbleHeight;
    }

    public float getInputBubbleTop() {
        return getInputBubbleBottom() - getInputBubbleHeight();
    }

    public float getInputBubbleBottom() {
        return getMeasuredHeight() - maxBottomInset - dp(INPUT_BUBBLE_BOTTOM) - getInputLiftPx();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        applyInputSideInsets(MeasureSpec.getSize(widthMeasureSpec));
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        checkBlurredHeight(true);
        checkDrawableBounds();
        checkViewsPositions();
        checkInAppKeyboardChild();
    }

    /* Render */

    private final Rect tmpRect = new Rect();
    private final RectF tmpRectF = new RectF();
    private final RectF composerAttachmentBounds = new RectF();

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        underKeyboardBackgroundDrawable.setBounds(
            0,
            getMeasuredHeight() - (int) imeBottomInset,
            getMeasuredWidth(),
            Math.max(getMeasuredHeight(), getMeasuredHeight() - (int) imeBottomInset + dp(INPUT_KEYBOARD_RADIUS * 2))
        );

        final int blurTop = getMeasuredHeight() - currentBlurredHeight;

        tmpRect.set(
            Math.round(inputBubbleOffsetLeft) + inputSideInset,
            0,
            getMeasuredWidth() - Math.round(inputBubbleOffsetRight) - inputSideInset,
            inputBubbleHeightRound
        );
        tmpRect.inset(0, -dp(7));
        tmpRect.offset(0, blurTop + (int) bubbleInputTranlationY);

        final boolean customComposer = app.freezgram.ChatComposerGlass.isRequested();
        final boolean split = hasSplitComposerBackground();
        final int previewHeight = split && composerPreviewDrawable != null ? Math.round(getComposerPreviewHeight()) : 0;
        if (previewHeight > 0) {
            // The drawable has 7dp of transparent padding at BOTH edges. The old
            // +5dp painted only 39dp of a 48dp reply row; its second line ends
            // at 42dp. Cover the row in iOS mode, leaving 2dp before the field.
            final int previewBleed = app.exteraless.appearance.AppearanceConfig.iosMode()
                    ? 2 * dp(7) - dp(2) : dp(5);
            composerPreviewBounds.set(tmpRect.left, tmpRect.top, tmpRect.right, tmpRect.top + previewHeight + previewBleed);
            composerPreviewDrawable.setBounds(composerPreviewBounds);
            composerPreviewDrawable.setAlpha(Math.round(inputBubbleBaseAlpha * Math.min(1f, previewHeight / (float) dp(20))));
            tmpRect.top += previewHeight;
        }
        final int buttonExtra = split ? getSplitComposerButtonExtraDp() : 0;
        final boolean inlineSend = split && hasInlineComposerSend();
        app.freezgram.ChatComposerGlass.surfaceBounds(tmpRect, composerFieldBounds, composerLeftBounds, composerRightBounds, split, inlineSend, buttonExtra);
        final View attachment = split ? getSplitComposerAttachmentButton() : null;
        if (attachment != null && attachment.getWidth() > 0
                && ViewPositionWatcher.computeRectInParent(attachment, this, composerAttachmentBounds)) {
            composerLeftBounds.offset(
                    Math.round(composerAttachmentBounds.centerX() - composerLeftBounds.exactCenterX()),
                    Math.round(composerAttachmentBounds.centerY() - composerLeftBounds.exactCenterY()));
        }
        blurredBackgroundDrawable.setBounds(composerFieldBounds);
        if (composerLeftDrawable != null) {
            final float radius = dp((44 + buttonExtra) / 2f);
            composerLeftDrawable.setRadius(radius);
            composerRightDrawable.setRadius(radius);
            composerLeftDrawable.setBounds(composerLeftBounds);
            composerRightDrawable.setBounds(composerRightBounds);
        }
        if (customComposer) {
            boolean enabled = app.freezgram.ChatComposerGlass.isEnabled();
            if (composerGlassEnabled == null || composerGlassEnabled != enabled
                    || composerStyleRevision != app.freezgram.LiquidGlassStyle.revision()) {
                composerStyleRevision = app.freezgram.LiquidGlassStyle.revision();
                composerGlassEnabled = enabled;
                for (BlurredBackgroundDrawable drawable : new BlurredBackgroundDrawable[]{
                        blurredBackgroundDrawable, composerLeftDrawable, composerRightDrawable, composerPreviewDrawable}) {
                    if (drawable == null) continue;
                    app.freezgram.ChatComposerGlass.refresh(drawable);
                    drawable.updateColors();
                }
            }
        }
        if (drawInputBackground) {
            if (previewHeight > dp(9)) {
                composerPreviewDrawable.draw(canvas);
            }
            blurredBackgroundDrawable.draw(canvas);
            if (split) {
                composerLeftDrawable.draw(canvas);
                if (!inlineSend) composerRightDrawable.draw(canvas);
            }
        }
        if (dictationDrawer != null && drawInputBackground) { // [DICTATION] glow above the island's glass, under its content
            dictationDrawer.draw(canvas, blurredBackgroundDrawable.getPaddedBounds());
        }
        if (voiceRimDrawer != null && drawInputBackground) { // [VOICE-RIM-WAVES] the same slot: above the glass, under the content
            voiceRimDrawer.draw(canvas, blurredBackgroundDrawable.getPaddedBounds());
        }
        if (aiGlowDrawer != null && drawInputBackground) { // [AI-ALWAYS]
            aiGlowDrawer.draw(canvas, blurredBackgroundDrawable.getPaddedBounds());
        }

        if (needDrawInAppKeyboard) {
            underKeyboardBackgroundDrawable.draw(canvas);
        }

        super.dispatchDraw(canvas);
    }

    public boolean hasSplitComposerBackground() {
        return drawInputBackground && composerLeftDrawable != null
                && app.exteraless.appearance.AppearanceConfig.chatComposerStyle() == 1 && useSplitComposer();
    }

    @Override
    protected boolean drawChild(@NonNull Canvas canvas, View child, long drawingTime) {
        final boolean needClip = child == inAppKeyboardBubbleContainer;
        if (needClip) {
            canvas.save();
            canvas.clipPath(underKeyboardBackgroundDrawable.getPath());
        }

        final boolean result = super.drawChild(canvas, child, drawingTime);
        if (needClip) {
            canvas.restore();
        }

        return result;
    }





    private BlurredBackgroundWithFadeDrawable backgroundWithFadeDrawable;

    public void setBackgroundWithFadeDrawable(BlurredBackgroundWithFadeDrawable backgroundWithFadeDrawable) {
        this.backgroundWithFadeDrawable = backgroundWithFadeDrawable;
    }

    private float blurredBottomHeight;
    public void setBlurredBottomHeight(float height) {
        if (blurredBottomHeight != height) {
            blurredBottomHeight = height;
            checkDrawableBounds();
        }
    }

    private float bubbleInputTranlationY;
    public void setInputBubbleTranslationY(float translationY) {
        this.bubbleInputTranlationY = translationY;
        invalidate();
    }

    private int inputBubbleBaseAlpha = 255;
    private float inputBubbleExtraAlpha = 1f;

    /** Extra multiplier for the input island (New Voice preview splits it into separate islands). */
    public void setInputBubbleExtraAlpha(float extraAlpha) {
        if (inputBubbleExtraAlpha != extraAlpha) {
            inputBubbleExtraAlpha = extraAlpha;
            if (blurredBackgroundDrawable != null) {
                blurredBackgroundDrawable.setAlpha((int) (inputBubbleBaseAlpha * inputBubbleExtraAlpha));
            }
            invalidate();
        }
    }

    public void setInputBubbleAlpha(int alpha) {
        inputBubbleBaseAlpha = alpha;
        if (blurredBackgroundDrawable != null) {
            blurredBackgroundDrawable.setAlpha((int) (alpha * inputBubbleExtraAlpha));
        }
        if (composerLeftDrawable != null) composerLeftDrawable.setAlpha(alpha);
        if (composerRightDrawable != null) composerRightDrawable.setAlpha(alpha);

    }

    private void checkDrawableBounds() {
        if (backgroundWithFadeDrawable == null) {
            return;
        }

        final int oldBound = backgroundWithFadeDrawable.getBounds().top;
        final int newBound = getMeasuredHeight() - Math.round(blurredBottomHeight);

        if (oldBound != newBound) {
            backgroundWithFadeDrawable.setBounds(0, newBound, getMeasuredWidth(), getMeasuredHeight());
            fadeView.invalidate(0, Math.max(0, Math.min(oldBound, newBound)), getMeasuredWidth(), getMeasuredHeight());
            invalidate(0, Math.max(0, Math.min(oldBound, newBound)), getMeasuredWidth(), getMeasuredHeight());
        }
    }


    private boolean captured;

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final int action = event.getAction();

        if (action == MotionEvent.ACTION_DOWN) {
            final int x = (int) event.getX();
            final int y = (int) event.getY();

            captured = blurredBackgroundDrawable != null && blurredBackgroundDrawable.getAlpha() == 255 && blurredBackgroundDrawable.getBounds().contains(x, y)
                || underKeyboardBackgroundDrawable != null && underKeyboardBackgroundDrawable.getBounds().contains(x, y);

        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            captured = false;
        }

        return captured;
    }
}
