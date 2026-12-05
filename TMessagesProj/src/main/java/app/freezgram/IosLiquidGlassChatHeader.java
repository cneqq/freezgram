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
    public static final int TITLE_PILL_MIN_HEIGHT_DP = 48;
    public static final int AVATAR_SIZE_DP = 38;
    public static final int SIDE_INSET_DP = 8;
    public static final int TITLE_PADDING_DP = 16;
    private static final int TITLE_PILL_WIDTH_DP = 190;

    private IosLiquidGlassChatHeader() {}

    public static int controlsExtraDp() {
        return Math.min(8, Math.max(0, SharedConfig.chatFontSizeDelta()) * 2 / 3);
    }

    public static int sidePillDiameterDp() {
        return PILL_HEIGHT_DP + controlsExtraDp();
    }

    public static int getTitlePillWidth(int viewportWidth, int menuWidth) {
        final int desired = dp(TITLE_PILL_WIDTH_DP + Math.min(20, Math.max(0, SharedConfig.chatFontSizeDelta()) * 2));
        final int occupiedSide = dp(sidePillDiameterDp() + SIDE_INSET_DP * 2) + menuWidth;
        return Math.min(desired, Math.max(0, viewportWidth - 2 * occupiedSide));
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
