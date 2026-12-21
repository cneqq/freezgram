package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Layout;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RawRes;
import androidx.annotation.StringRes;
import androidx.core.graphics.ColorUtils;
import androidx.core.math.MathUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.exteraless.appearance.AppearanceConfig;
import tw.nekomimi.nekogram.NekoConfig;

@SuppressLint("ViewConstructor")
public class ProfileActionsView extends View {

    private final List<Action> actions = new ArrayList<>();
    private final Paint paint = new Paint();
    private final Paint shaderPaint = new Paint();
    private float parentExpanded;

    public boolean isAnimatingCallAction = false;
    public boolean isOpeningLayout = true;
    public float clipHeight = -1;

    /** The buttons' glass, one drawable per drawn button in order; without it they are filled with their color. */
    @Nullable
    private BlurredBackgroundDrawableViewFactory glassFactory;
    private final ArrayList<BlurredBackgroundDrawable> glass = new ArrayList<>();
    private int glassUsed;

    private int activeCount = 0;
    private final int targetHeight;
    private float currentHeight = 0;

    private OnActionClickListener onActionClickListener = null;

    private final Set<Integer> allAvailableActions = new HashSet<>();

    public int mode = MODE_MY_PROFILE;
    public static final int MODE_USER = 0;
    public static final int MODE_CHANNEL = 1;
    public static final int MODE_BOT = 2;
    public static final int MODE_GROUP = 3;
    public static final int MODE_FORUM = 4;
    public static final int MODE_TOPIC = 5;
    public static final int MODE_MY_PROFILE = 6;

    public static final int KEY_MESSAGE = 0;
    public static final int KEY_NOTIFICATION = 1;
    public static final int KEY_DISCUSS = 2;
    public static final int KEY_GIFT = 3;
    public static final int KEY_SHARE = 4;
    public static final int KEY_CALL = 5;
    public static final int KEY_VIDEO = 6;
    public static final int KEY_JOIN = 7;
    public static final int KEY_REPORT = 8;
    public static final int KEY_LEAVE = 9;
    public static final int KEY_VOICE_CHAT = 10;
    public static final int KEY_STREAM = 11;
    public static final int KEY_STORY = 12;
    public static final int KEY_STOP = 13;
    public static final int KEY_SET_PHOTO = 14;
    public static final int KEY_EDIT_USERNAME = 15;
    public static final int KEY_EDIT_INFO = 16;
    public static final int KEY_SETTINGS = 17;
    public static final int KEY_MORE = 18;
    public static final int KEY_SEARCH = 19;

    private static final String IOS_ACTION_SLOT_PREFIX = "FreezgramIosProfileActionSlot_";
    private static final int[] CONFIGURABLE_ACTIONS = {
            KEY_MESSAGE, KEY_CALL, KEY_VIDEO, KEY_NOTIFICATION, KEY_SEARCH, KEY_GIFT, KEY_SHARE, KEY_MORE
    };

    public final boolean iosLayout;
    private final boolean compactIosActions;
    private Utilities.Callback<AlertDialog> actionPickerHost;
    private Theme.ResourcesProvider actionPickerResources;
    private Runnable onMorePlacementChanged;

    private boolean isApplying;
    private boolean isNotificationsEnabled;

    private Action callAction = null;
    private Action firstAction, lastAction;
    final float xpadding;
    final float ypadding;
    final float top;
    final float textPadding;

    private int color = 0;
    private int iosCoverColor;
    private int iosActionTint;
    private int iosActionIconColor = Color.WHITE;
    private boolean iosDarkTheme;
    private final Paint iosActionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ProfileButtonsGlass.IosRim iosActionRim = new ProfileButtonsGlass.IosRim();
    private final RectF iosActionBounds = new RectF();
    private boolean hasColorById;
    private RadialGradient radialGradient;
    private final Matrix matrix = new Matrix();

    public boolean myProfile;

    public ProfileActionsView(Context context, int targetHeight, boolean iosLayout, boolean ownProfile) {
        super(context);
        this.iosLayout = iosLayout;
        compactIosActions = iosLayout && ownProfile;

        paint.setColor(Color.BLACK);
        paint.setAlpha(40);

        xpadding = dpf2(iosLayout ? 16 : 14);
        ypadding = dpf2(iosLayout && !compactIosActions ? 4 : iosLayout ? 16 : 12);
        top = dpf2(iosLayout ? 18 : 8);
        textPadding = dpf2(4);

        this.targetHeight = (int) (targetHeight - ypadding - top);

        setBackgroundColor(0);

        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    /** The buttons on glass, see {@link ProfileButtonsGlass#actionsFactory}. */
    public void setGlassFactory(@Nullable BlurredBackgroundDrawableViewFactory factory) {
        glassFactory = factory;
        glass.clear();
        glassUsed = 0;
        invalidate();
    }

    private void drawGlass(Canvas canvas, RectF rect, float radius, float alpha) {
        if (glassUsed == glass.size()) {
            glass.add(glassFactory.create(this, ProfileButtonsGlass.NO_COLORS)
                    .setRadius(radius));
        }
        final BlurredBackgroundDrawable drawable = glass.get(glassUsed++);
        drawable.setContinuousCorners(iosLayout && !usesRoundIosActions());
        drawable.setRadius(radius);
        if (usesRoundIosActions()) {
            final int diameter = Math.round(rect.width());
            final int left = Math.round(rect.centerX() - diameter / 2f);
            final int top = Math.round(rect.centerY() - diameter / 2f);
            drawable.setBounds(left, top, left + diameter, top + diameter);
        } else {
            drawable.setBounds((int) rect.left, (int) rect.top, (int) Math.ceil(rect.right), (int) Math.ceil(rect.bottom));
        }
        drawable.setAlpha((int) (0xFF * alpha));
        drawable.draw(canvas);
    }

    /** The glass of the buttons that are not drawn any more is out of the capture. */
    private void hideUnusedGlass() {
        for (int i = glassUsed; i < glass.size(); i++) {
            final BlurredBackgroundDrawable drawable = glass.get(i);
            if (!drawable.getBounds().isEmpty()) {
                drawable.setBounds(0, 0, 0, 0);
            }
        }
    }

    public void setOnActionClickListener(OnActionClickListener onActionClickListener) {
        this.onActionClickListener = onActionClickListener;
    }

    public void setParentExpanded(float expanded) {
        if (parentExpanded != expanded) {
            parentExpanded = expanded;
            checkPaints();
            invalidate();
        }
    }

    public void setActionsColor(int color, boolean hasColorById) {
        if (radialGradient == null || this.color != color || this.hasColorById != hasColorById) {
            this.color = color;
            this.hasColorById = hasColorById;
            createColorShader();
            checkPaints();
        }
    }

    public void setIosCoverColor(int color, int iconColor) {
        if (!usesRoundIosActions()) {
            return;
        }
        final int cover = color | 0xff000000;
        final boolean dark = Theme.isCurrentThemeDark();
        if (iosCoverColor == cover && iosDarkTheme == dark && iosActionIconColor == iconColor) {
            return;
        }
        iosCoverColor = cover;
        iosDarkTheme = dark;
        iosActionIconColor = iconColor;
        iosActionTint = usesIosChatActions() ? (dark ? 0x24ffffff : 0x18000000) : ProfileButtonsGlass.iosSurfaceTint(dark);
        invalidate();
    }

    private boolean isButtonColorLight() {
        return AndroidUtilities.computePerceivedBrightness(color) > 0.72f;
    }

    private void checkPaints() {

    }

    private void createColorShader() {
        if (color == 0) return;
        if (!hasColorById) {
            paint.setColor(color);
//            paint.setAlpha(40);
            return;
        }
        int w = getMeasuredWidth();
        if (w <= 0) return;

        float betweenPadding = xpadding / 2f;
        float width = (w - betweenPadding * Math.max(0, activeCount - 1) - xpadding * 2f) / Math.max(1, activeCount);

        this.radialGradient = new RadialGradient(
                width / 2f,
                targetHeight / 2f,
                hasColorById ? width * 0.65f : 1f,
                Theme.multAlpha(color, 0.8f),
                color,
                Shader.TileMode.CLAMP
        );
        shaderPaint.setShader(radialGradient);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), Math.round(targetHeight + top + ypadding));
    }

    public void updatePosition(float y, float newHeight) {
        currentHeight = newHeight;
        setTranslationY(y);
        invalidate();
    }

    private float getItemWidth() {
        return (getMeasuredWidth() - getItemGap() * (activeCount - 1) - getItemInset() * 2f) / activeCount;
    }

    private float getItemLeft(int index, float width) {
        float distance = getItemInset() + index * (width + getItemGap());
        return iosLayout && org.telegram.messenger.LocaleController.isRTL ? getMeasuredWidth() - distance - width : distance;
    }

    private float getItemInset() {
        if (usesIosChatActions() && activeCount == 3) {
            return Math.min(dpf2(64), getMeasuredWidth() * .15f);
        }
        return usesRoundIosActions() ? Math.min(dpf2(36), getMeasuredWidth() * .09f) : xpadding;
    }

    private float getItemGap() {
        return usesRoundIosActions() ? dpf2(8) : xpadding / 2f;
    }

    private boolean usesRoundIosActions() {
        return iosLayout && !compactIosActions && (mode == MODE_USER || mode == MODE_BOT || usesIosChatActions());
    }

    public boolean usesIosChatActions() {
        return iosLayout && (mode == MODE_CHANNEL || mode == MODE_GROUP || mode == MODE_FORUM);
    }

    private final RectF giftLightBounds = new RectF();

    public void drawGiftLights(Canvas canvas, org.telegram.ui.Stars.ProfileGiftsView gifts) {
        if (!usesRoundIosActions() || getVisibility() != VISIBLE || getAlpha() <= 0f) return;
        final float reveal = Utilities.clamp01((Math.max(0f, currentHeight - ypadding - top) / targetHeight - .2f) / .8f);
        if (reveal <= 0f) return;
        for (Action action : actions) {
            if (action.isDeleted || action.rect.isEmpty()) continue;
            getActionBackgroundBounds(action.rect, giftLightBounds);
            final float inset = giftLightBounds.width() * (1f - action.getScale()) * .5f;
            giftLightBounds.inset(inset, inset);
            giftLightBounds.offset(getX(), getY());
            if (!giftLightBounds.isEmpty() && (clipHeight < 0f || giftLightBounds.bottom <= clipHeight)) {
                gifts.drawActionGlint(canvas, giftLightBounds, reveal * action.getAlpha() * getAlpha());
            }
        }
    }

    private void getActionBackgroundBounds(RectF row, RectF bounds) {
        bounds.set(row);
        if (usesRoundIosActions()) {
            final float diameter = Math.max(0, Math.min(dp(56), Math.min(row.width(), row.height() - dp(20))));
            final float left = row.centerX() - diameter / 2f;
            bounds.set(left, row.top, left + diameter, row.top + diameter);
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        glassUsed = 0;
        if (clipHeight >= 0f) {
            final float bottom = clipHeight - getY();
            if (bottom <= 0) {
                hideUnusedGlass();
                return;
            }
            canvas.clipRect(0f, 0f, getMeasuredWidth(), bottom);
        }

        float height = Math.max(0f, currentHeight - ypadding - top);

        if (height <= 0f) {
            hideUnusedGlass();
            return;
        }

        final float width = getItemWidth();
        int visibleIndex = 0;
        float r = getRoundRadius();

        Action newFirstAction = null, newLastAction = null;
        int c = actions.size();
        for (int i = 0; i < c; i++) {
            Action action = actions.get(i);
            if (action.isDeleted) continue;

            if (!action.isDeleting) {
                float left = getItemLeft(visibleIndex++, width);
                action.rect.set(left, top, left + width, top + height);

                if (newFirstAction == null) {
                    newFirstAction = action;
                }
                newLastAction = action;
            }

            action.updatePosition();
        }
        firstAction = newFirstAction;
        lastAction = newLastAction;

        float fraction = Utilities.clamp01(height / targetHeight);
        float alphaFraction1 = Utilities.clamp01((fraction - 0.2f) / 0.8f);
        if (alphaFraction1 <= 0f) {
            hideUnusedGlass();
            return;
        }

        final boolean roundIosActions = usesRoundIosActions();
        final boolean useIosGlass = roundIosActions && glassFactory != null
                && app.freezgram.LiquidGlassStyle.canDrawGlass() && canvas.isHardwareAccelerated();
        final int roundIosTint = !roundIosActions || useIosGlass ? iosActionTint : solidIosActionColor();
        for (int i = 0; i < c; i++) {
            Action action = actions.get(i);
            if (action.isDeleted) {
                continue;
            }
            getActionBackgroundBounds(action.rect, AndroidUtilities.rectTmp);
            AndroidUtilities.rectTmp.inset(
                AndroidUtilities.rectTmp.width() / 2.0f * (1.0f - action.getScale()),
                AndroidUtilities.rectTmp.height() / 2.0f * (1.0f - action.getScale())
            );
            if (AndroidUtilities.rectTmp.isEmpty()) {
                continue;
            }
            final float halfEdge = Math.min(AndroidUtilities.rectTmp.width(), AndroidUtilities.rectTmp.height()) / 2f;
            final float radius = roundIosActions ? halfEdge : iosLayout ? Math.min(r, halfEdge) : r;
            final float alpha = action.getAlpha() * alphaFraction1;
            if (roundIosActions && iosActionTint != 0) {
                iosActionBounds.set(AndroidUtilities.rectTmp);
                if (useIosGlass) {
                    drawGlass(canvas, iosActionBounds, radius, alpha);
                }
                iosActionPaint.setColor(Theme.multAlpha(roundIosTint, alpha));
                canvas.drawCircle(iosActionBounds.centerX(), iosActionBounds.centerY(), radius, iosActionPaint);
                if (useIosGlass) {
                    iosActionRim.draw(canvas, iosActionBounds, radius, iosCoverColor, alpha);
                } else {
                    final float rimStrokeWidth = AndroidUtilities.dpf2(.7f);
                    iosActionPaint.setStyle(Paint.Style.STROKE);
                    iosActionPaint.setStrokeWidth(rimStrokeWidth);
                    iosActionPaint.setColor(Theme.multAlpha(iosActionIconColor, .18f * alpha));
                    canvas.drawCircle(iosActionBounds.centerX(), iosActionBounds.centerY(),
                            Math.max(0, radius - rimStrokeWidth / 2f), iosActionPaint);
                    iosActionPaint.setStyle(Paint.Style.FILL);
                }
                continue;
            }
            if (glassFactory != null) {
                drawGlass(canvas, AndroidUtilities.rectTmp, radius, alpha);
                continue;
            }
            int wasAlpha = paint.getAlpha();
            int newAlpha = (int) (action.getAlpha() * alphaFraction1 * wasAlpha);
            paint.setAlpha((int) (newAlpha * (radialGradient != null ? 0.1f : 1f)));
            paint.setShadowLayer(0, 0, 0, 0);

            canvas.drawRoundRect(AndroidUtilities.rectTmp, radius, radius, paint);
            if (radialGradient != null) {
                int wasAlpha2 = shaderPaint.getAlpha();
                shaderPaint.setAlpha((int) (action.getAlpha() * alphaFraction1 * wasAlpha2));
                matrix.setTranslate(AndroidUtilities.rectTmp.left, AndroidUtilities.rectTmp.top);
                radialGradient.setLocalMatrix(matrix);
                canvas.drawRoundRect(AndroidUtilities.rectTmp, radius, radius, shaderPaint);
                shaderPaint.setAlpha(wasAlpha2);
            }
            paint.setAlpha(wasAlpha);
        }
        hideUnusedGlass();

        float alphaFraction2 = Utilities.clamp01((fraction - 0.4f) / 0.6f);
        if (alphaFraction2 > 0f) {
            for (int i = 0; i < c; i++) {
                drawAction(canvas, actions.get(i), fraction, alphaFraction2);
            }
        }
    }

    private int solidIosActionColor() {
        return app.freezgram.LiquidGlassStyle.iosMatteColor(ProfileButtonsGlass.iosSolidTint(iosCoverColor), iosDarkTheme);
    }

    public void stopLoading(int key) {
        stopLoading(find(key));
    }

    private void stopLoading(Action a) {
        if (a != null && a.isLoading) {
            a.isLoading = false;
            invalidate();
        }
    }

    private void updateBounds(Action action) {
        final float cx = action.rect.centerX();
        final float cy = action.rect.centerY();

        if (compactIosActions) {
            final int iconSize = dp(20);
            final int gap = dp(6);
            action.text.setMaxWidth(Math.max(dp(8), action.rect.width() - iconSize - gap - dp(12)));
            action.textScale = action.text.getLineCount() > 1 ? 0.85f : 1f;
            final float textWidth = action.text.getWidth() * action.textScale;
            final float rowStart = cx - (iconSize + gap + textWidth) / 2f;
            final int iconLeft = Math.round(rowStart + (org.telegram.messenger.LocaleController.isRTL ? textWidth + gap : 0f));
            final int iconTop = Math.round(cy - iconSize / 2f);
            action.setBounds(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize);
            return;
        }

        final int drawableSize = dp(usesRoundIosActions() ? 27 : 24);
        final float drawableR = drawableSize * 0.5f;

        action.text.setMaxWidth(action.rect.width() - dp(2));
        action.textScale = action.text.getLineCount() >= 3 ? 0.75f : action.text.getLineCount() >= 2 ? 0.85f : 1.0f;
        final float drawableTop;
        if (usesRoundIosActions()) {
            getActionBackgroundBounds(action.rect, AndroidUtilities.rectTmp);
            drawableTop = AndroidUtilities.rectTmp.centerY() - drawableR;
        } else {
            drawableTop = iosLayout ? action.rect.top + dp(8)
                    : Math.max(0, (targetHeight - action.text.getHeight() * action.textScale) / 3f + dpf2(1.33f));
        }
        final int left = usesRoundIosActions() ? Math.round(cx - drawableR) : (int) (cx - drawableR);
        final int top = usesRoundIosActions() ? Math.round(drawableTop) : (int) drawableTop;
        action.setBounds(left, top, left + drawableSize, top + drawableSize);
    }

    private int lastColorFilterColor;
    private ColorFilter lastColorFilter;

    private void drawAction(Canvas canvas, Action action, float fraction, float alpha) {
        if (action == null || action.isDeleted) {
            return;
        }

        final boolean isButtonColorLight = isButtonColorLight();
        // over the photo the buttons are the dimmed photo on every Android (see ProfileButtonsGlass): white icons there
        final boolean iosCircle = usesRoundIosActions();
        final float originalWhite = !isButtonColorLight ? 1 : MathUtils.clamp((parentExpanded - 0.75f) / 0.25f, 0, 1);
        final float filledIcon = iosCircle ? 1f : originalWhite;

        final int iconColor = iosCircle ? (parentExpanded >= .75f ? Color.WHITE : iosActionIconColor)
                : ColorUtils.blendARGB(Color.BLACK, Color.WHITE, originalWhite);
        final int textColor = usesIosChatActions() ? iconColor : ColorUtils.blendARGB(Color.BLACK, Color.WHITE, originalWhite);
        if (lastColorFilter == null || lastColorFilterColor != iconColor) {
            lastColorFilterColor = iconColor;
            lastColorFilter = new PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN);
        }

        canvas.save();
        alpha *= action.getAlpha();
        final float cx = action.rect.centerX();
        final float cy = action.rect.centerY();
        fraction *= action.getScale();
        canvas.scale(fraction, fraction, cx, cy);
        canvas.clipRect(action.rect);

        updateBounds(action);

        final float textCenterX;
        final float textY;
        if (compactIosActions) {
            final float textWidth = action.text.getWidth() * action.textScale;
            textCenterX = org.telegram.messenger.LocaleController.isRTL
                    ? action.bounds.left - dp(6) - textWidth / 2f
                    : action.bounds.right + dp(6) + textWidth / 2f;
            textY = cy - action.text.getHeight() / 2f;
        } else {
            textCenterX = cx;
            if (usesRoundIosActions()) {
                getActionBackgroundBounds(action.rect, AndroidUtilities.rectTmp);
                textY = AndroidUtilities.rectTmp.bottom + dp(8) + action.text.getHeight() / 2f;
            } else {
                textY = iosLayout ? action.rect.bottom - dp(9) - action.text.getHeight()
                        : action.bounds.bottom + action.bounds.top - action.text.getHeight() * action.textScale / 2.0f - dp(4.66f);
            }
        }
        canvas.save();
        final float textPivotY = compactIosActions || usesRoundIosActions() ? textY
                : textY + action.text.getHeight() * action.textScale / 2f;
        canvas.scale(action.textScale, action.textScale, textCenterX, textPivotY);
        action.text.draw(canvas, textCenterX - action.text.getWidth() / 2f, textY, textColor, alpha);
        canvas.restore();

        if (action.iconTranslationY != 0) {
            canvas.translate(0, action.iconTranslationY);
        }

        if (action.iconScale != 1f) {
            canvas.scale(action.iconScale, action.iconScale, action.bounds.centerX(), action.bounds.centerY());
        }
        if (!isAnimatingCallAction || action.key != KEY_CALL) {
            final float outlineAlpha = (1f - filledIcon) * alpha;
            final float filledAlpha = filledIcon * alpha;
            if (action.drawableAnimated != null) {
                if (action.key == KEY_NOTIFICATION) {
                    drawActionDrawable(canvas, action.drawableOutline, outlineAlpha);
                    drawActionDrawable(canvas, action.drawableAnimated, filledAlpha);
                } else {
                    drawActionDrawable(canvas, action.drawableAnimated, alpha);
                }
            } else {
                drawActionDrawable(canvas, action.drawableOutline, outlineAlpha);
                drawActionDrawable(canvas, action.drawableFilled, filledAlpha);
            }
        }

        canvas.restore();
        drawLoading(canvas, action, alpha);
    }

    private void drawActionDrawable(Canvas canvas, Drawable drawable, float alpha) {
        if (drawable == null) {
            return;
        }

        final int a = (int) (alpha * 255);

        drawable.setColorFilter(lastColorFilter);
        drawable.setAlpha(a);
        drawable.draw(canvas);
    }

    private void drawLoading(Canvas canvas, Action action, float alpha) {
        if (action.stopDelay > 0 && System.currentTimeMillis() > action.stopDelay + action.startTime) {
            action.isLoading = false;
        }

        if (action.isLoading) {
            if (action.loadingDrawable == null) {
                action.loadingDrawable = new LoadingDrawable();
                action.loadingDrawable.setCallback(this);
                action.loadingDrawable.setColors(
                        Theme.multAlpha(Color.WHITE, .1f),
                        Theme.multAlpha(Color.WHITE, .3f),
                        Theme.multAlpha(Color.WHITE, .35f),
                        Theme.multAlpha(Color.WHITE, .8f)
                );
                action.loadingDrawable.setAppearByGradient(true);
                action.loadingDrawable.strokePaint.setStrokeWidth(dpf2(1.25f));
            } else if (action.loadingDrawable.isDisappeared() || action.loadingDrawable.isDisappearing()) {
                action.loadingDrawable.reset();
                action.loadingDrawable.resetDisappear();
            }
        } else if (action.loadingDrawable != null && !action.loadingDrawable.isDisappearing() && !action.loadingDrawable.isDisappeared()) {
            action.loadingDrawable.disappear();
        }

        if (action.loadingDrawable != null) {
            getActionBackgroundBounds(action.rect, AndroidUtilities.rectTmp);
            action.loadingDrawable.setBounds(AndroidUtilities.rectTmp);
            action.loadingDrawable.setRadii(usesRoundIosActions() ? AndroidUtilities.rectTmp.width() / 2f : getRoundRadius());
            action.loadingDrawable.setAlpha((int) (0xFF * alpha));
            action.loadingDrawable.draw(canvas);
        }
    }

    public float getRoundRadius() {
        return dp(compactIosActions ? 11 : 16);
    }

    public void setActionPicker(Theme.ResourcesProvider resourcesProvider, Utilities.Callback<AlertDialog> host,
                                Runnable onMorePlacementChanged) {
        actionPickerResources = resourcesProvider;
        actionPickerHost = host;
        this.onMorePlacementChanged = onMorePlacementChanged;
    }

    private boolean canConfigure(Action action) {
        return actionPickerHost != null && usesRoundIosActions() && action != null
                && !action.isDeleting && action.slotKey >= 0;
    }

    private CharSequence getPickerLabel(int key) {
        return getString(switch (key) {
            case KEY_MESSAGE -> R.string.FreezgramProfileChat;
            case KEY_CALL -> R.string.ProfileActionsCall;
            case KEY_VIDEO -> R.string.VideoCall;
            case KEY_NOTIFICATION -> R.string.Sound;
            case KEY_SEARCH -> R.string.Search;
            case KEY_GIFT -> R.string.Gift2Title;
            case KEY_SHARE -> R.string.ProfileActionsShare;
            default -> R.string.FreezgramProfileMore;
        });
    }

    private boolean openActionPicker(Action action) {
        if (!canConfigure(action)) return false;
        final ArrayList<Integer> options = new ArrayList<>();
        final ArrayList<CharSequence> labels = new ArrayList<>();
        for (int key : CONFIGURABLE_ACTIONS) {
            if (key != action.key && allAvailableActions.contains(key)) {
                options.add(key);
                labels.add(getPickerLabel(key));
            }
        }
        labels.add(getString(R.string.FreezgramResetProfileActions));
        final int slot = action.slotKey;
        final AlertDialog dialog = new AlertDialog.Builder(getContext(), actionPickerResources)
                .setTitle(getString(R.string.FreezgramChangeProfileAction))
                .setItems(labels.toArray(new CharSequence[0]), (d, which) -> {
                    if (which < options.size()) {
                        replaceIosAction(slot, options.get(which));
                    } else {
                        final SharedPreferences.Editor edit = AppearanceConfig.getPreferences().edit();
                        for (int key : CONFIGURABLE_ACTIONS) {
                            edit.remove(IOS_ACTION_SLOT_PREFIX + key);
                        }
                        edit.apply();
                        applyVisibleActions();
                    }
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .create();
        actionPickerHost.run(dialog);
        return true;
    }

    private void replaceIosAction(int slot, int key) {
        if (!usesRoundIosActions() || !allAvailableActions.contains(key)) return;
        Action previous = null;
        for (Action action : actions) {
            if (!action.isDeleting && action.slotKey == slot) {
                previous = action;
                break;
            }
        }
        if (previous == null || previous.key == key) return;
        final SharedPreferences.Editor edit = AppearanceConfig.getPreferences().edit();
        final Action existing = find(key);
        if (existing != null && existing.slotKey >= 0) {
            edit.putInt(IOS_ACTION_SLOT_PREFIX + existing.slotKey, previous.key);
        }
        edit.putInt(IOS_ACTION_SLOT_PREFIX + slot, key).apply();
        applyVisibleActions();
    }

    private Action hit = null;
    private float downX, downY;
    private long downTime;
    private boolean actionLongPressed;
    private final Runnable actionLongPress = () -> {
        if (!canConfigure(hit) || currentHeight < dp(8) || !isShown()) return;
        hit.bounce.setPressed(false);
        actionLongPressed = true;
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        if (!NekoConfig.disableVibration.Bool()) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        openActionPicker(hit);
    };

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (usesRoundIosActions()) applyVisibleActions();
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(actionLongPress);
        if (hit != null) {
            hit.bounce.setPressed(false);
            hit = null;
        }
        actionLongPressed = false;
        super.onDetachedFromWindow();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (currentHeight < dp(8)) {
            return false;
        }

        float x = event.getX();
        float y = event.getY();
        int eventAction = event.getAction();

        if (eventAction == MotionEvent.ACTION_DOWN) {
            hit = null;
            actionLongPressed = false;
            int c = actions.size();
            for (int i = 0; i < c; i++) {
                Action a = actions.get(i);
                if (!a.isDeleting && a.rect.contains(x, y)) {
                    hit = a;
                    downX = x;
                    downY = y;
                    downTime = System.currentTimeMillis();
                    hit.bounce.setPressed(true);
                    if (canConfigure(hit)) {
                        postDelayed(actionLongPress, ViewConfiguration.getLongPressTimeout());
                    }
//                    try {
//                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
//                    } catch (Exception ignore) {}
                    break;
                }
            }
        } else if (event.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) {
            removeCallbacks(actionLongPress);
            if (usesRoundIosActions() && hit != null) {
                hit.bounce.setPressed(false);
                hit = null;
                return true;
            }
        } else if (eventAction == MotionEvent.ACTION_MOVE) {
            if (hit != null) {
                final int slop = usesRoundIosActions() ? ViewConfiguration.get(getContext()).getScaledTouchSlop() : 20;
                if (Math.abs(x - downX) > slop || Math.abs(y - downY) > slop) {
                    removeCallbacks(actionLongPress);
                    hit.bounce.setPressed(false);
                    hit = null;
                }
            }
        } else if (eventAction == MotionEvent.ACTION_UP || eventAction == MotionEvent.ACTION_CANCEL) {
            removeCallbacks(actionLongPress);
            if (hit != null) {
                hit.bounce.setPressed(false);
                if (eventAction == MotionEvent.ACTION_UP && !actionLongPressed && !hit.isDeleting && hit.rect.contains(x, y)) {
                    if (System.currentTimeMillis() - downTime > 250) {
                        try {
                            if (!NekoConfig.disableVibration.Bool()) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
                        } catch (Exception ignore) {
                        }
                    }
                    if (hit.supportsLoading && !hit.isLoading) {
                        hit.isLoading = true;
                        invalidate();
                    }
                    if (hit.supportsAnimate != 0) {
                        hit.updateDrawable(true, hit.supportsAnimate);
                    }
                    hit.startTime = System.currentTimeMillis();
                    final Action finalHit = hit;
                    if (onActionClickListener != null) {
                        if (finalHit.callDelay == 0) {
                            onActionClickListener.onClick(hit.key, hit.rect.left, hit.rect.top);
                        } else {
                            postDelayed(() -> {
                                onActionClickListener.onClick(finalHit.key, finalHit.rect.left, finalHit.rect.top);
                            }, finalHit.callDelay);
                        }
                    }
                }
                hit = null;
                return true;
            }
        }
        return hit != null || actionLongPressed;
    }

    @Override
    protected boolean verifyDrawable(@NonNull Drawable who) {
        return super.verifyDrawable(who) || who instanceof LoadingDrawable;
    }

    public void beginApplyingActions() {
        isApplying = true;
    }

    public void commitActions() {
        if (isApplying) {
            isApplying = false;
            applyVisibleActions();
        }
    }

    public void set(int key, boolean enabled) {
        boolean changed;
        if (enabled) {
            changed = allAvailableActions.add(key);
        } else {
            changed = allAvailableActions.remove(key);
        }
        if (changed) {
            applyVisibleActions();
        }
    }

    public boolean hasIosMoreButton() {
        return usesRoundIosActions() && find(KEY_MORE) != null;
    }

    public boolean hasIosMoreInHeader() {
        return usesRoundIosActions() && allAvailableActions.contains(KEY_MORE) && !hasIosMoreButton();
    }

    public void setNotifications(boolean enabled) {
        final boolean animated = isNotificationsEnabled != enabled;
        isNotificationsEnabled = enabled;
        Action notificationAction = find(KEY_NOTIFICATION);
        if (notificationAction != null) {
            updateNotification(notificationAction, animated);
            invalidate();
        } else {
            allAvailableActions.add(KEY_NOTIFICATION);
            applyVisibleActions();
        }
    }

    public void addCameraAction() {
        Action action = new Action(ActionButton.SET_PHOTO);
        action.key = KEY_SET_PHOTO;
        actions.add(action);
    }

    public void addEditInfo() {
        final Action action = new Action(ActionButton.EDIT_INFO);
        action.key = KEY_EDIT_INFO;
        actions.add(action);
    }

    public void addSettings() {
        final Action action = new Action(ActionButton.SETTINGS);
        action.key = KEY_SETTINGS;
        actions.add(action);
    }

    public void startAnimatedActions() {
        if (mode == MODE_MY_PROFILE) {
            int c = actions.size();
            for (int i = 0; i < c; i++) {
                Action a = actions.get(i);
                if (a.drawableAnimated != null) {
                    if (a.key == KEY_EDIT_USERNAME) {
                        a.drawableAnimated.setCurrentFrame(14);
                    } else {
                        a.drawableAnimated.setCurrentFrame(0);
                    }
                    a.drawableAnimated.start();
                }
            }
        }
    }

    public boolean supportsEditInfo() {
        return mode == MODE_MY_PROFILE;
    }

    public void startCameraAnimation() {
        Action camera = find(KEY_SET_PHOTO);
        if (camera != null && camera.drawableAnimated != null) {
            camera.drawableAnimated.start();
        }
    }

    public boolean canHaveJoinAction() {
        return mode == MODE_CHANNEL || mode == MODE_GROUP;
    }

    private void updateNotification(Action notificationAction, boolean animated) {
        if (animated) {
            if (isNotificationsEnabled) {
                notificationAction.setText(getString(ActionButton.NOTIFICATION_MUTE.title));
                notificationAction.updateDrawable(
                    R.raw.profile_unmuting,
                    ActionButton.NOTIFICATION_MUTE.filledIcon,
                    ActionButton.NOTIFICATION_MUTE.outlineIcon
                );
            } else {
                notificationAction.setText(getString(ActionButton.NOTIFICATION_UNMUTE.title));
                notificationAction.updateDrawable(
                    R.raw.profile_muting,
                    ActionButton.NOTIFICATION_UNMUTE.filledIcon,
                    ActionButton.NOTIFICATION_UNMUTE.outlineIcon
                );
            }
        } else {
            notificationAction.update(isNotificationsEnabled ? ActionButton.NOTIFICATION_MUTE : ActionButton.NOTIFICATION_UNMUTE);
        }
        if (usesIosChatActions()) {
            notificationAction.setText(getString(R.string.Sound));
        }
    }

    private void applyVisibleActions() {
        if (isApplying) return;
        if (mode == MODE_MY_PROFILE) {
            activeCount = actions.size();
            invalidate();
            return;
        }

        List<Action> out = new ArrayList<>();
        boolean join = hasJoin();

        switch (mode) {
            case MODE_USER:
                if (iosLayout) {
                    applyIosUserActions(out);
                    break;
                }
                insertIfAvailable(out, KEY_MESSAGE);
                insertIfAvailable(out, KEY_NOTIFICATION);
                insertIfAvailable(out, KEY_CALL);
                insertIfAvailable(out, KEY_VIDEO);
                insertIfNotAvailable(out, KEY_GIFT, KEY_VIDEO);
                break;
            case MODE_TOPIC:
                insertIfAvailable(out, KEY_MESSAGE);
                insertIfAvailable(out, KEY_NOTIFICATION);
                break;
            case MODE_CHANNEL:
                if (usesIosChatActions()) {
                    applyIosChatActions(out, join);
                    break;
                }
                if (join) {
                    insertIfAvailable(out, KEY_JOIN);
                } else {
                    insertIfAvailable(out, KEY_VOICE_CHAT);
                    insertIfNotAvailable(out, KEY_STREAM, KEY_VOICE_CHAT);
                }
                if (join && allAvailableActions.contains(KEY_DISCUSS)) {
                    insertIfAvailable(out, KEY_DISCUSS);
                } else {
                    insertIfAvailable(out, KEY_NOTIFICATION);
                }
                if (!join) {
                    insertIfAvailable(out, KEY_DISCUSS);
                    insertIfNotAvailable2(out, KEY_GIFT, KEY_DISCUSS, KEY_STORY);
                }
                insertIfNotAvailable(out, KEY_SHARE, KEY_STORY);
                if (join) {
                    out.add(getOrCreate(KEY_REPORT));
                } else {
                    insertIfAvailable(out, KEY_STORY);
                    insertIfNotAvailable(out, KEY_LEAVE, KEY_STORY);
                }
                break;
            case MODE_GROUP:
            case MODE_FORUM:
                if (usesIosChatActions()) {
                    applyIosChatActions(out, join);
                    break;
                }
                if (join) {
                    insertIfAvailable(out, KEY_JOIN);
                } else {
                    insertIfAvailable(out, KEY_MESSAGE);
                }
                insertIfAvailable(out, KEY_NOTIFICATION);
                if (join) {
                    out.add(getOrCreate(KEY_REPORT));
                } else {
                    insertIfAvailable(out, KEY_VOICE_CHAT);
                    insertIfNotAvailable(out, KEY_STREAM, KEY_VOICE_CHAT);
                    insertIfAvailable(out, KEY_STORY);
                    insertIfAvailable(out, KEY_LEAVE);
                }
                break;
            case MODE_BOT:
                insertIfAvailable(out, KEY_MESSAGE);
                insertIfAvailable(out, KEY_NOTIFICATION);
                insertIfAvailable(out, KEY_SHARE);
                out.add(getOrCreate(KEY_STOP));
                break;
        }

        AndroidUtilities.runOnUIThread(() -> {
            final boolean hadMore = hasIosMoreButton();
            int oldCount = activeCount;
            activeCount = out.size();

            if (oldCount != activeCount && radialGradient != null) {
                createColorShader();
            }

            int c = actions.size();
            for (int i = 0; i < c; i++) {
                Action a = actions.get(i);
                if (a.isDeleting && !a.isDeleted) {
                    out.add(a);
                } else if (find(out, a.key) == null) {
                    a.delete();
                    out.add(a);
                }
            }

            actions.clear();
            actions.addAll(out);
            if (onMorePlacementChanged != null && hadMore != hasIosMoreButton()) {
                onMorePlacementChanged.run();
            }
            invalidate();
        });
    }

    private void applyIosChatActions(List<Action> out, boolean join) {
        insertIfAvailable(out, join ? KEY_JOIN : KEY_MESSAGE);
        insertIfAvailable(out, KEY_NOTIFICATION);
        insertIfAvailable(out, KEY_SEARCH);
        insertIfAvailable(out, KEY_MORE);
    }

    private void applyIosUserActions(List<Action> out) {
        final int call = allAvailableActions.contains(KEY_CALL) ? KEY_CALL : KEY_VIDEO;
        final int[] slots = allAvailableActions.contains(KEY_SEARCH)
                ? new int[]{call, KEY_NOTIFICATION, KEY_SEARCH, KEY_MORE}
                : new int[]{KEY_MESSAGE, call, KEY_NOTIFICATION, KEY_MORE};
        final SharedPreferences prefs = AppearanceConfig.getPreferences();
        final int[] selected = {-1, -1, -1, -1};
        final Set<Integer> assigned = new HashSet<>();
        for (int index = 0; index < slots.length; index++) {
            final int slot = slots[index];
            if (!allAvailableActions.contains(slot)) continue;
            final int preferred = prefs.getInt(IOS_ACTION_SLOT_PREFIX + slot, -1);
            if (allAvailableActions.contains(preferred) && assigned.add(preferred)) {
                selected[index] = preferred;
            }
        }
        for (int i = 0; i < slots.length; i++) {
            if (selected[i] == -1 && allAvailableActions.contains(slots[i]) && assigned.add(slots[i])) {
                selected[i] = slots[i];
            }
        }
        for (int i = 0; i < slots.length; i++) {
            if (!allAvailableActions.contains(slots[i])) continue;
            if (selected[i] == -1) {
                for (int slot : slots) {
                    if (allAvailableActions.contains(slot) && assigned.add(slot)) {
                        selected[i] = slot;
                        break;
                    }
                }
            }
            final Action action = getOrCreate(selected[i]);
            action.slotKey = slots[i];
            out.add(action);
        }
    }

    private void insertIfAvailable(List<Action> list, int key) {
        if (allAvailableActions.contains(key)) {
            list.add(getOrCreate(key));
        }
    }

    private void insertIfNotAvailable(List<Action> list, int key, int notAvailable) {
        if (allAvailableActions.contains(key) &&
                !allAvailableActions.contains(notAvailable)) {
            list.add(getOrCreate(key));
        }
    }

    private void insertIfNotAvailable2(List<Action> list, int key, int notAvailable1, int notAvailable2) {
        if (allAvailableActions.contains(key) &&
                !allAvailableActions.contains(notAvailable1) &&
                !allAvailableActions.contains(notAvailable2)) {
            list.add(getOrCreate(key));
        }
    }

    private boolean hasJoin() {
        return allAvailableActions.contains(KEY_JOIN) &&
                !allAvailableActions.contains(KEY_LEAVE);
    }

    private Action getOrCreate(int key) {
        Action newAction = find(key);
        if (newAction != null) {
            if (key == KEY_NOTIFICATION) {
                updateNotification(newAction, false);
            }
            return newAction;
        }

        switch (key) {
            case KEY_MESSAGE:
                newAction = new Action(ActionButton.MESSAGE);
                if (usesRoundIosActions()) {
                    newAction.setText(getString(R.string.FreezgramProfileChat));
                }
                break;
            case KEY_DISCUSS:
                newAction = new Action(ActionButton.DISCUSS);
                break;
            case KEY_GIFT:
                newAction = new Action(ActionButton.GIFT);
                newAction.supportsLoading = true;
                newAction.stopDelay = 200;
                break;
            case KEY_SHARE:
                newAction = new Action(ActionButton.SHARE);
                break;
            case KEY_CALL:
                newAction = new Action(ActionButton.CALL);
                callAction = newAction;
                newAction.supportsLoading = true;
                newAction.stopDelay = 500;
                break;
            case KEY_VIDEO:
                newAction = new Action(ActionButton.VIDEO);
                newAction.supportsLoading = true;
                newAction.stopDelay = 500;
                break;
            case KEY_JOIN:
                newAction = new Action(ActionButton.JOIN);
                newAction.supportsLoading = true;
                newAction.callDelay = 300;
                break;
            case KEY_REPORT:
                newAction = new Action(ActionButton.REPORT);
                newAction.supportsLoading = true;
                newAction.stopDelay = 500;
                break;
            case KEY_LEAVE:
                newAction = new Action(ActionButton.LEAVE);
                newAction.supportsLoading = true;
                newAction.supportsAnimate = R.raw.profile_leave;
                newAction.stopDelay = 300;
                break;
            case KEY_VOICE_CHAT:
                newAction = new Action(ActionButton.VOICE_CHAT);
                newAction.supportsLoading = true;
                newAction.supportsAnimate = R.raw.profile_voicechat;
                newAction.stopDelay = 500;
                break;
            case KEY_STREAM:
                newAction = new Action(ActionButton.STREAM);
                newAction.supportsLoading = true;
                newAction.supportsAnimate = R.raw.profile_voicechat;
                newAction.stopDelay = 500;
                break;
            case KEY_STORY:
                newAction = new Action(ActionButton.STORY);
                break;
            case KEY_STOP:
                newAction = new Action(ActionButton.STOP);
                newAction.supportsLoading = true;
                newAction.stopDelay = 300;
                break;
            case KEY_MORE:
                newAction = new Action(ActionButton.MORE);
                break;
            case KEY_SEARCH:
                newAction = new Action(ActionButton.SEARCH);
                if (iosLayout) {
                    newAction.updateDrawable(0, R.drawable.freezgram_ios_search, R.drawable.freezgram_ios_search);
                }
                break;
            case KEY_NOTIFICATION:
                newAction = new Action();
                updateNotification(newAction, false);
                break;
        }

        if (newAction != null) {
            newAction.key = key;
        }
        return newAction;
    }

    private Action find(int key) {
        return find(actions, key);
    }

    private Action find(List<Action> actions, int key) {
        int c = actions.size();
        for (int i = 0; i < c; i++) {
            Action a = actions.get(i);
            if (!a.isDeleting && a.key == key) {
                return a;
            }
        }
        return null;
    }

    public boolean hasCall() {
        return allAvailableActions.contains(KEY_CALL) && callAction != null && (!usesRoundIosActions() || find(KEY_CALL) != null);
    }

    private boolean callAnimationStateLoaded = false;
    private float callBackwardAnimateFromX = -1;
    private float callBackwardAnimateFromY = -1;

    public void applyCallTransition(
            View callView,
            boolean isOpen,
            float maxBottom,
            float fraction
    ) {
        if (callView == null || getMeasuredWidth() <= 0f) {
            return;
        }

        float callAnimateFromX = callView.getLeft();
        float callAnimateFromY = callView.getTop();
        if (isOpen) {
            int c = actions.size();
            final float width = getItemWidth();
            int visibleIndex = 0;

            for (int i = 0; i < c; i++) {
                Action action = actions.get(i);
                if (action.isDeleted) continue;
                if (action.key == KEY_CALL) {
                    float left = getItemLeft(visibleIndex, width);
                    callAction.rect.set(left, top, left + width, top + targetHeight);
                    break;
                }
                visibleIndex++;
            }

            updateBounds(callAction);

            float callAnimateEndY = maxBottom - targetHeight - ypadding - top
                    + callAction.bounds.centerY()
                    - callView.getMeasuredHeight() / 2f
                    - callAnimateFromY;
            float callAnimateEndX = callAction.bounds.centerX()
                    - callView.getMeasuredWidth() / 2f
                    - callAnimateFromX;

            callView.setTranslationX(AndroidUtilities.lerp(0f, callAnimateEndX, fraction));
            callView.setTranslationY(AndroidUtilities.lerp(0f, callAnimateEndY, fraction));
        } else {
            if (!callAnimationStateLoaded) {
                callAnimationStateLoaded = true;
                callBackwardAnimateFromY = getTranslationY()
                        + callAction.bounds.centerY()
                        - callView.getMeasuredHeight() / 2f
                        - callAnimateFromY;

                callBackwardAnimateFromX = callAction.bounds.centerX()
                        - callView.getMeasuredWidth() / 2f
                        - callAnimateFromX;
            }

            callView.setTranslationX(AndroidUtilities.lerp(0f, callBackwardAnimateFromX, fraction));
            callView.setTranslationY(AndroidUtilities.lerp(0f, callBackwardAnimateFromY, fraction));
        }

        if (callView.getVisibility() != View.VISIBLE) {
            callView.setVisibility(View.VISIBLE);
        }
    }

    public interface OnActionClickListener {
        void onClick(int key, float x, float y);
    }

    private class Action {
        int key;
        int slotKey = -1;

        private final ButtonBounce bounce = new ButtonBounce(ProfileActionsView.this);
        final RectF prevRect = new RectF();
        final RectF rect = new RectF();

        private final AnimatedFloat positionFraction = new AnimatedFloat(ProfileActionsView.this, 0, 250, CubicBezierInterpolator.DEFAULT);
        private final RectF to = new RectF();
        private final RectF from = new RectF();

        private final Rect bounds = new Rect();
        private Drawable drawableFilled;
        private Drawable drawableOutline;
        private RLottieDrawable drawableAnimated;
        private Text text;
        private float textScale = 1.0f;

        public void setBounds(int l, int t, int r, int b) {
            bounds.set(l, t, r, b);
            checkBounds();
        }

        private void checkBounds() {
            if (drawableAnimated != null) {
                drawableAnimated.setBounds(bounds);
            }
            if (drawableFilled != null) {
                drawableFilled.setBounds(bounds);
            }
            if (drawableOutline != null) {
                drawableOutline.setBounds(bounds);
            }
        }

        public void setText(CharSequence cs) {
            if (usesRoundIosActions()) {
                cs = cs.toString().toLowerCase(org.telegram.messenger.LocaleController.getInstance().getCurrentLocale());
            }
            this.text = new Text(cs, compactIosActions ? 14 : 11,
                    iosLayout && !compactIosActions ? app.freezgram.IosTypography.Profile.REGULAR : AndroidUtilities.bold())
                .multiline(usesRoundIosActions() ? 1 : 3)
                .align(Layout.Alignment.ALIGN_CENTER);
        }

        boolean isOpening = false;
        boolean isDeleting = false;
        boolean isDeleted = false;

        int iconTranslationY = 0;
        float iconScale = 1f;

        LoadingDrawable loadingDrawable;
        boolean isLoading;
        boolean supportsLoading;
        int supportsAnimate;
        int callDelay = 0;
        long startTime;
        int stopDelay;

        @Deprecated
        public Action() {
        }

        public Action(ActionButton button) {
            update(button);
        }

        public float getAlpha() {
            if (isDeleting) {
                return 1f - positionFraction.set(1f);
            } else if (isOpening) {
                return positionFraction.set(1f);
            } else {
                return 1f;
            }
        }

        public void delete() {
            if (loadingDrawable != null) {
                loadingDrawable.disappear();
                supportsLoading = false;
                isLoading = false;
            }
            isDeleting = true;

            boolean isFirstItem = prevRect.left - 1 <= xpadding;
            boolean isLastItem = prevRect.right + 1 >= getMeasuredWidth() - xpadding;

            if (isFirstItem && isLastItem) {
                isFirstItem = isLastItem = false;
            }
            from.set(prevRect);
            to.set(prevRect);

            if (isFirstItem) {
                to.right = to.left;
            } else if (isLastItem) {
                to.left = to.right;
            } else if ((key == KEY_GIFT || key == KEY_DISCUSS) && mode == MODE_CHANNEL) {
                to.left = to.right;
            } else {
                to.left = to.right = to.centerX();
            }
            positionFraction.set(0f, true);
        }

        @Deprecated
        public void updateDrawable(boolean animated, int drawableRes) {
            if (animated) {
                updateDrawable(drawableRes, 0, 0);
            } else {
                updateDrawable(0, drawableRes, drawableRes);
            }
        }

        @Deprecated
        public void update(boolean animated, int drawableRes, int textRes) {
            updateDrawable(animated, drawableRes);
            setText(getString(textRes));
        }

        public void updatePosition() {
            if (isDeleting) {
                animatePosition();
                return;
            }

            if (isOpeningLayout) {
                isOpening = false;
                prevRect.set(rect);
                from.set(rect);
                to.set(rect);
                positionFraction.set(1f, true);
                return;
            }

            if (to.isEmpty()) {
                isOpening = true;
                to.set(rect);
                from.set(rect);

                boolean fromRight = rect.left - 1 <= xpadding;
                boolean fromLeft = rect.right + 1 >= getMeasuredWidth() - xpadding;

                if ((fromRight && fromLeft) ||
                        (firstAction != null && firstAction.key == key) ||
                        (lastAction != null && lastAction.key == key)) {
                    fromRight = fromLeft = false;
                }

                if ((key == KEY_CALL || key == KEY_VIDEO) && mode == MODE_USER) {
                    fromLeft = false;
                    fromRight = true;
                } else if ((key == KEY_GIFT || key == KEY_DISCUSS) && mode == MODE_CHANNEL) {
                    fromLeft = false;
                    fromRight = true;
                } else if (fromRight && firstAction != null && !firstAction.isDeleting) {
                    fromLeft = true;
                    fromRight = false;
                } else if (fromLeft && lastAction != null && !lastAction.isDeleting) {
                    fromLeft = false;
                    fromRight = true;
                }

                if (fromRight) {
                    from.left = from.right;
                } else if (fromLeft) {
                    from.right = from.left;
                } else {
                    from.left = from.right = to.centerX();
                }

                positionFraction.set(0f, true);
            }

            if (!rect.equals(to)) {
                from.set(prevRect);
                to.set(rect);
                positionFraction.set(0f, true);
            }

            animatePosition();
            prevRect.set(rect);
        }

        private void animatePosition() {
            float fraction = positionFraction.set(1f);
            if (fraction != 1f) {
                rect.left = AndroidUtilities.lerp(from.left, to.left, fraction);
                rect.right = AndroidUtilities.lerp(from.right, to.right, fraction);
            } else {
                isOpening = false;
                if (isDeleting) {
                    isDeleted = true;
                }
            }
        }

        public float getScale() {
            return bounce.getScale(0.04f);
        }

        public void update(ActionButton button) {
            updateDrawable(0, button.filledIcon, button.outlineIcon);
            setText(getString(button.title));
        }

        @SuppressLint("UseCompatLoadingForDrawables")
        public void updateDrawable(@RawRes int animatedRes, @DrawableRes int filledRes, @DrawableRes int outlineRes) {
            if (animatedRes != 0) {
                RLottieDrawable drawable = new RLottieDrawable(animatedRes, dp(56), dp(56), false, null);
                drawable.setMasterParent(ProfileActionsView.this);
                drawable.start();
                drawableAnimated = drawable;
            } else {
                drawableAnimated = null;
            }
            drawableFilled = filledRes != 0 ? getResources().getDrawable(filledRes).mutate() : null;
            drawableOutline = outlineRes != 0 ? getResources().getDrawable(outlineRes).mutate() : null;

            checkBounds();
        }
    }

    public enum ActionButton {
        MESSAGE(R.string.ProfileActionsMessage, R.drawable.filled_profile_message_24, R.drawable.outline_profile_message_24),
        NOTIFICATION_MUTE(R.string.ProfileButtonMute, R.drawable.filled_profile_mute_24, R.drawable.outline_profile_mute_24),
        NOTIFICATION_UNMUTE(R.string.ProfileButtonUnmute, R.drawable.filled_profile_unmute_24, R.drawable.outline_profile_unmute_24),
        DISCUSS(R.string.ProfileActionsDiscuss, R.drawable.filled_profile_message_24, R.drawable.outline_profile_message_24),
        GIFT(R.string.ProfileActionsGift, R.drawable.gift, R.drawable.input_gift_s),
        SHARE(R.string.ProfileActionsShare, R.drawable.action_share, R.drawable.msg_share),
        CALL(R.string.ProfileActionsCall, R.drawable.filled_profile_call_24, R.drawable.outline_profile_call_24),
        VIDEO(R.string.ProfileActionsVideo, R.drawable.filled_profile_video_24, R.drawable.outline_profile_video_24),
        JOIN(R.string.ProfileActionsJoin, R.drawable.filled_profile_member_24, R.drawable.outline_profile_member_24),
        REPORT(R.string.ProfileActionsReport, R.drawable.report, R.drawable.msg_report),
        LEAVE(R.string.ProfileActionsLeave, R.drawable.leave, R.drawable.leave),
        VOICE_CHAT(R.string.ProfileActionsVoiceChat, R.drawable.live_stream, R.drawable.live_stream),
        STREAM(R.string.ProfileActionsLiveStream, R.drawable.live_stream, R.drawable.live_stream),
        STORY(R.string.ProfileActionsAddStory, R.drawable.filled_profile_story, R.drawable.outline_profile_story),
        STOP(R.string.ProfileActionsStop, R.drawable.filled_profile_stop_24, R.drawable.outline_profile_stop_24),
        SET_PHOTO(R.string.ProfileActionsEditPhoto2, R.drawable.filled_profile_photo, R.drawable.outline_profile_photo),
        EDIT_USERNAME(R.string.ProfileActionsEditUsername, R.drawable.filled_profile_edit_24, R.drawable.outline_profile_edit_24),
        EDIT_INFO(R.string.ProfileActionsEditInfo, R.drawable.filled_profile_edit_24, R.drawable.outline_profile_edit_24),
        SETTINGS(R.string.Settings, R.drawable.filled_profile_settings, R.drawable.outline_profile_settings),
        MORE(R.string.FreezgramProfileMore, R.drawable.baseline_more_horiz_24, R.drawable.baseline_more_horiz_24),
        SEARCH(R.string.Search, R.drawable.msg_search, R.drawable.msg_search),;

        final @StringRes int title;
        final @DrawableRes int filledIcon;
        final @DrawableRes int outlineIcon;

        ActionButton(@StringRes int title, @DrawableRes int filledIcon, @DrawableRes int outlineIcon) {
            this.title = title;
            this.filledIcon = filledIcon;
            this.outlineIcon = outlineIcon;
        }
    }

    private AccessibilityNodeProvider accessibilityNodeProvider;
    @Override
    public AccessibilityNodeProvider getAccessibilityNodeProvider() {
        if (accessibilityNodeProvider == null) {
            accessibilityNodeProvider = new AccessibilityNodeProvider() {
                @Override
                public AccessibilityNodeInfo createAccessibilityNodeInfo(int virtualViewId) {
                    int[] pos = {0, 0};
                    getLocationOnScreen(pos);
                    if (virtualViewId == HOST_VIEW_ID) {
                        AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain(ProfileActionsView.this);
                        onInitializeAccessibilityNodeInfo(info);
                        info.setEnabled(true);

                        for (int i = 0; i < actions.size(); ++i) {
                            final Action action = actions.get(i);
                            if (!action.isDeleting) info.addChild(ProfileActionsView.this, action.key);
                        }

                        return info;
                    } else {
                        final Action action = find(virtualViewId);
                        if (action == null) return null;
                        if (action.rect.isEmpty()) return null;

                        AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain();
                        info.setSource(ProfileActionsView.this, virtualViewId);
                        info.setParent(ProfileActionsView.this);
                        info.setPackageName(getContext().getPackageName());

                        info.addAction(AccessibilityNodeInfo.ACTION_CLICK);
                        if (canConfigure(action)) {
                            info.setLongClickable(true);
                            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                                    AccessibilityNodeInfo.ACTION_LONG_CLICK, getString(R.string.FreezgramChangeProfileAction)));
                        }
                        info.addAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
                        info.setClickable(true);
                        info.setFocusable(true);
                        info.setEnabled(true);
                        info.setVisibleToUser(true);
                        info.setClassName(android.widget.Button.class.getName());

                        info.setText(action.text.getText());

                        Rect parentBounds = new Rect(
                                (int) action.rect.left,
                                (int) action.rect.top,
                                (int) action.rect.right,
                                (int) action.rect.bottom
                        );
                        info.setBoundsInParent(parentBounds);
                        parentBounds.offset(pos[0], pos[1]);
                        info.setBoundsInScreen(parentBounds);

                        return info;
                    }
                }

                @Override
                public boolean performAction(int virtualViewId, int action, @Nullable Bundle arguments) {
                    if (virtualViewId == HOST_VIEW_ID) {
                        return performAccessibilityAction(action, arguments);
                    }

                    final Action button = find(virtualViewId);
                    if (button == null) return false;

                    if (action == AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) {
                        sendAccessibilityEventForVirtualView(virtualViewId, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED);
                        return true;
                    } else if (action == AccessibilityNodeInfo.ACTION_CLICK) {
                        if (onActionClickListener != null) {
                            onActionClickListener.onClick(virtualViewId, button.rect.left, button.rect.top);
                        }
                        return true;
                    } else if (action == AccessibilityNodeInfo.ACTION_LONG_CLICK) {
                        return openActionPicker(button);
                    }

                    return false;
                }

                private void sendAccessibilityEventForVirtualView(int viewId, int eventType) {
                    sendAccessibilityEventForVirtualView(viewId, eventType, null);
                }

                private void sendAccessibilityEventForVirtualView(int viewId, int eventType, String text) {
                    AccessibilityManager am = (AccessibilityManager) getContext().getSystemService(Context.ACCESSIBILITY_SERVICE);
                    if (am.isTouchExplorationEnabled()) {
                        AccessibilityEvent event = AccessibilityEvent.obtain(eventType);
                        event.setPackageName(getContext().getPackageName());
                        event.setSource(ProfileActionsView.this, viewId);
                        if (text != null) {
                            event.getText().add(text);
                        }
                        if (getParent() != null) {
                            getParent().requestSendAccessibilityEvent(ProfileActionsView.this, event);
                        }
                    }
                }
            };
        }
        return accessibilityNodeProvider;
    }
}
