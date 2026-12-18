package app.freezgram;

import android.graphics.Rect;
import android.os.Build;
import app.exteraless.appearance.AppearanceConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProvider;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProviderBuilder;

/** Composer eligibility and geometry; optics are shared with other glass panels. */
public final class ChatComposerGlass {
    private ChatComposerGlass() {}

    public static boolean isRequested() {
        return AppearanceConfig.iosMode() || AppearanceConfig.composerLiquidGlass();
    }

    /** Old 1/2 styles included glass; an explicit switch now overrides either layout. */
    public static boolean resolveGlassPreference(int legacyStyle, boolean hasExplicit, boolean explicit) {
        return hasExplicit ? explicit : legacyStyle != 0;
    }

    public static boolean isEnabled() {
        return isRequested() && Build.VERSION.SDK_INT >= 33
                && SharedConfig.chatBlurEnabled() && !LiteMode.isGlassPowerSaverApplied();
    }

    public static boolean useIosLayout(boolean complexState, int widthDp) {
        return AppearanceConfig.chatComposerStyle() == 1 && !complexState && widthDp >= 240;
    }

    /** Keep recording controls transparent in iOS style even when extra group controls require the whole layout. */
    public static boolean shouldDrawRecordButtonBackground(boolean forbidden, boolean menuState) {
        return !forbidden && !menuState && AppearanceConfig.chatComposerStyle() != 1;
    }

    public static int textSizeDp() {
        final int delta = SharedConfig.chatFontSizeDelta();
        return AppearanceConfig.iosMode() ? Math.max(14, 17 + delta) : 18 + delta;
    }

    public static int iosHintColor(Theme.ResourcesProvider provider) {
        final boolean dark = provider != null ? provider.isDark() : Theme.isCurrentThemeDark();
        return dark ? 0x7affffff : 0x66000000;
    }

    /** The field starts at 57dp. Add the text inset inside its visible edge. */
    public static int textLeftInsetDp() {
        return 57 + (AppearanceConfig.iosMode() ? 14 : AppearanceConfig.composerContentInset());
    }
    public static int emojiRightInsetDp() {
        return AppearanceConfig.iosMode() ? 7 : AppearanceConfig.composerContentInset();
    }
    public static int textRightInsetDp(int emojiWidthDp) {
        return emojiWidthDp + emojiRightInsetDp() + 8;
    }

    public static int buttonExtraDp(int widthPx) {
        if (!AppearanceConfig.iosMode()) return 0;
        final int widthDp = (int) (widthPx / AndroidUtilities.density);
        return Math.min(IosLiquidGlassChatHeader.controlsExtraDp(), Math.max(0, (widthDp - 240) / 8));
    }

    /** Drawable bounds include the existing 7dp transparent padding on each side. */
    public static void surfaceBounds(Rect whole, Rect field, Rect left, Rect right, boolean split, int buttonExtraDp) {
        surfaceBounds(whole, field, left, right, split, false, buttonExtraDp);
    }

    public static void surfaceBounds(Rect whole, Rect field, Rect left, Rect right, boolean split, boolean inlineSend, int buttonExtraDp) {
        field.set(whole);
        left.setEmpty();
        right.setEmpty();
        if (!split) return;
        int button = AndroidUtilities.dp(58 + buttonExtraDp);
        int inset = AndroidUtilities.dp(50 + buttonExtraDp);
        left.set(whole.left, whole.bottom - button, whole.left + button, whole.bottom);
        field.left += inset;
        if (!inlineSend) {
            right.set(whole.right - button, whole.bottom - button, whole.right, whole.bottom);
            field.right -= inset;
        }
    }

    public static BlurredBackgroundProvider colors(Theme.ResourcesProvider resourcesProvider) {
        if (!isRequested()) {
            return new BlurredBackgroundProviderBuilder(resourcesProvider)
                    .setBackgroundColor((r, dark) -> Theme.getColor(Theme.key_windowBackgroundWhite, r))
                    .build();
        }
        return LiquidGlassStyle.colors(resourcesProvider, () -> isEnabled());
    }

    public static void refresh(BlurredBackgroundDrawable drawable) {
        if (drawable == null) return;
        LiquidGlassStyle.configureIosSurface(drawable);
        if (Build.VERSION.SDK_INT >= 33 && drawable != null) {
            ((BlurredBackgroundDrawable) drawable).setLiquidGlassEffectAllowed(isEnabled());
        }
    }
}
