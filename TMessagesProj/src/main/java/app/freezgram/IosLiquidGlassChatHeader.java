package app.freezgram;

import static org.telegram.messenger.AndroidUtilities.dp;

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

    public static int getTitlePillMaxWidth(int viewportWidth, int menuWidth, int sideDiameter, int backPillWidth) {
        final int occupiedSide = Math.max(sideDiameter + menuWidth, backPillWidth) + dp(SIDE_INSET_DP * 2);
        return Math.max(0, viewportWidth - 2 * occupiedSide);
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
