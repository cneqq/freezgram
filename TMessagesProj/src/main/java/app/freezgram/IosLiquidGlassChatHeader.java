package app.freezgram;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.os.Build;

import app.exteraless.appearance.AppearanceConfig;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProvider;

/** Header eligibility; optical parameters come from LiquidGlassStyle. */
public final class IosLiquidGlassChatHeader {
    public static final int PILL_HEIGHT_DP = 44;
    public static final int SIDE_INSET_DP = 8;
    public static final int BACK_INSET_DP = 16;
    private static final int BACK_BADGE_END_PADDING_DP = 11;
    private static final int BACK_TITLE_GAP_DP = 10;
    public static final int TITLE_PADDING_DP = 16;
    private static final int MIN_TITLE_CONTENT_WIDTH_DP = 158;

    private IosLiquidGlassChatHeader() {}

    public static int controlsExtraDp() {
        return Math.min(8, Math.max(0, SharedConfig.chatFontSizeDelta()) * 2 / 3);
    }

    public static int pillHeight(int rowHeight) {
        final int delta = Math.max(-4, Math.min(8, SharedConfig.chatFontSizeDelta()));
        final int baseHeight = AppearanceConfig.iosMode() ? PILL_HEIGHT_DP : 48;
        return Math.min(rowHeight, dp(baseHeight + delta));
    }

    public static float getBackBadgeLeft(int diameter) {
        return diameter / 2f + dpf2(8);
    }

    public static int getBackPillWidth(int diameter, int badgeWidth) {
        return badgeWidth == 0 ? diameter
                : Math.max(diameter, Math.round(getBackBadgeLeft(diameter) + badgeWidth + dpf2(BACK_BADGE_END_PADDING_DP)));
    }

    public static int getTitlePillMaxWidth(int viewportWidth, int menuWidth, int sideDiameter, int backPillWidth) {
        final int leading = backPillWidth == 0 ? 0 : backPillWidth + dp(BACK_INSET_DP + BACK_TITLE_GAP_DP);
        final int trailing = sideDiameter + menuWidth + dp(SIDE_INSET_DP * 2);
        return Math.max(0, viewportWidth - 2 * Math.max(leading, trailing));
    }

    public static int getTitlePillWidth(int viewportWidth, int contentWidth, int menuWidth, int sideDiameter, int backPillWidth) {
        final int width = Math.max(dp(MIN_TITLE_CONTENT_WIDTH_DP), contentWidth) + 2 * dp(TITLE_PADDING_DP);
        return Math.min(width, getTitlePillMaxWidth(viewportWidth, menuWidth, sideDiameter, backPillWidth));
    }

    public static int opacityPercent(boolean dark) {
        final int opacity = AppearanceConfig.iosChatHeaderOpacity();
        return opacity < 0 ? Math.round(100f * LiquidGlassStyle.overlayAlpha(dark, true)) : opacity;
    }

    public static boolean isRequested() {
        return AppearanceConfig.iosMode() || AppearanceConfig.iosChatHeader();
    }

    public static boolean isEnabled() {
        return isRequested() && Build.VERSION.SDK_INT >= 33
                && SharedConfig.chatBlurEnabled() && !LiteMode.isGlassPowerSaverApplied();
    }

    public static BlurredBackgroundProvider colors(Theme.ResourcesProvider resourcesProvider) {
        return LiquidGlassStyle.headerColors(resourcesProvider, () -> isEnabled());
    }

    public static void refresh(BlurredBackgroundDrawable drawable) {
        if (drawable == null) return;
        LiquidGlassStyle.configureIosSurface(drawable);
        if (Build.VERSION.SDK_INT >= 33 && drawable != null) {
            ((BlurredBackgroundDrawable) drawable).setLiquidGlassEffectAllowed(isEnabled());
        }
    }
}
