package app.freezgram;

import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import android.os.Build;
import android.view.View;
import androidx.core.graphics.ColorUtils;
import app.exteraless.appearance.AppearanceConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.utils.RenderNodeEffects;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProvider;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProviderBuilder;
import org.telegram.utils.glass.source.GlassSourceRenderNode;

/** Shared optical parameters, retaining the existing preference keys. */
public final class LiquidGlassStyle {
    private LiquidGlassStyle() {}
    public static float overlayAlpha(boolean dark) {
        return overlayAlpha(dark, AppearanceConfig.iosMode());
    }

    public static float overlayAlpha(boolean dark, boolean ios) {
        int transparency = ios ? AppearanceConfig.iosGlassTransparency() : AppearanceConfig.navigationGlassTransparency();
        if (ios && transparency < 0) return dark ? .17f : .24f;
        return transparency < 0 ? (dark ? .10f : .07f) : (100 - transparency) / 100f;
    }

    public static int blurRadiusDp() {
        return AppearanceConfig.iosMode() ? AppearanceConfig.iosGlassBlur() : AppearanceConfig.navigationGlassBlur();
    }
    public static int refraction() {
        return AppearanceConfig.iosMode() ? AppearanceConfig.iosGlassIntensity() : AppearanceConfig.navigationGlassIntensity();
    }
    private static int refractionMode() {
        final int mode = AppearanceConfig.glassRefractionMode();
        return mode >= 1 && mode <= 2 ? mode : 0;
    }

    public static boolean enhanceColors() {
        return AppearanceConfig.iosMode() ? AppearanceConfig.iosGlassEnhanceColors() : AppearanceConfig.glassEnhanceColors();
    }
    public static boolean wallpaperDim() {
        return AppearanceConfig.iosMode() ? AppearanceConfig.iosGlassWallpaperDim() : AppearanceConfig.glassWallpaperDim();
    }

    @androidx.annotation.RequiresApi(31)
    public static void applyBackdropBlur(GlassSourceRenderNode source) {
        source.setBlur(AndroidUtilities.dpf2(blurRadiusDp()),
                enhanceColors() ? RenderNodeEffects.getSaturationX3RenderEffect() : null);
    }
    public static int revision() {
        boolean ios = AppearanceConfig.iosMode();
        int transparency = ios ? AppearanceConfig.iosGlassTransparency() : AppearanceConfig.navigationGlassTransparency();
        int thickness = ios ? AppearanceConfig.iosGlassEdge() : 12;
        int optics = ((blurRadiusDp() * 101 + refraction()) * 102 + transparency + 1) * 21 + thickness;
        int flags = (ios ? 1 : 0) | (enhanceColors() ? 2 : 0) | (wallpaperDim() ? 4 : 0)
                | (!ios && AppearanceConfig.chatHeaderGlassDim() ? 8 : 0);
        return (optics * 16 + flags) * 3 + refractionMode();
    }
    public static void configure(BlurredBackgroundDrawable drawable) {
        configure(drawable, false);
    }

    public static void configureIosSurface(BlurredBackgroundDrawable drawable) {
        configure(drawable, true);
    }

    private static void configure(BlurredBackgroundDrawable drawable, boolean iosSurface) {
        boolean iosMode = AppearanceConfig.iosMode();
        drawable.setFreezgramGlass(!iosMode);
        drawable.setIosGlass(iosMode && iosSurface);
        if (iosMode && !iosSurface) {
            drawable.setRefractionMode(0);
            return;
        }
        drawable.setRefractionMode(refractionMode());
        drawable.setThickness(AndroidUtilities.dp(iosMode ? AppearanceConfig.iosGlassEdge() : 12));
        drawable.setIntensity(refraction() / 100f);
    }

    public static boolean isSupported() {
        return Build.VERSION.SDK_INT >= 33;
    }

    public static boolean canDrawGlass() {
        return isSupported() && SharedConfig.chatBlurEnabled() && !LiteMode.isGlassPowerSaverApplied();
    }

    public static int iosMatteColor(int base, boolean dark) {
        return ColorUtils.blendARGB(base | 0xff000000, dark ? 0xff666b77 : 0xffe4e8ef, dark ? .27f : .48f);
    }

    public static BlurredBackgroundDrawable createSurface(BlurredBackgroundDrawableViewFactory factory,
                                                           View owner, Theme.ResourcesProvider provider) {
        BlurredBackgroundDrawable drawable = factory.create(owner,
                surfaceColors(provider, LiquidGlassStyle::canDrawGlass, false));
        configure(drawable);
        if (Build.VERSION.SDK_INT >= 33) {
            drawable.setLiquidGlassEffectAllowed(true);
        }
        return drawable;
    }
    public static BlurredBackgroundProvider colors(Theme.ResourcesProvider resourcesProvider, BooleanSupplier enabled) {
        return colors(resourcesProvider, enabled, false);
    }

    public static BlurredBackgroundProvider navigationColors(Theme.ResourcesProvider resourcesProvider,
                                                              BooleanSupplier enabled, IntSupplier solidColor) {
        return colors(resourcesProvider, enabled, false, false, true, solidColor);
    }

    /** Popups need a visible surface behind labels even at 100% panel transparency. */
    public static BlurredBackgroundProvider surfaceColors(Theme.ResourcesProvider resourcesProvider, BooleanSupplier enabled) {
        return colors(resourcesProvider, enabled, true);
    }

    public static int iosChatServiceColor(boolean lightText, boolean dark, int bubbleColor, float position) {
        final int start = lightText ? 0xff30232d : 0xfff4e9ef;
        final int end = lightText ? 0xff202131 : 0xffe9e8f5;
        final int tint = ColorUtils.blendARGB(start, end, position);
        return ColorUtils.blendARGB(tint, bubbleColor | 0xff000000, dark == lightText ? .18f : 0f);
    }

    public static int iosChatServiceColor(Theme.ResourcesProvider provider, float position) {
        final boolean lightText = ColorUtils.calculateLuminance(Theme.getColor(Theme.key_chat_serviceText, provider)) > .5;
        final boolean dark = provider != null ? provider.isDark() : Theme.isCurrentThemeDark();
        return iosChatServiceColor(lightText, dark, Theme.getColor(Theme.key_chat_inBubble, provider), position);
    }

    public static BlurredBackgroundProvider chatServiceColors(Theme.ResourcesProvider provider) {
        if (!AppearanceConfig.iosMode() || Theme.isCompactMode(provider)) {
            return surfaceColors(provider, SmallElementsGlass::areServiceBubblesEnabled);
        }
        return new BlurredBackgroundProviderBuilder(provider)
                .setBackgroundColor((r, dark) -> Theme.multAlpha(iosChatServiceColor(r, .5f),
                        SmallElementsGlass.areServiceBubblesEnabled() ? .90f : 1f))
                .build();
    }

    public static BlurredBackgroundProvider surfaceColors(Theme.ResourcesProvider resourcesProvider, BooleanSupplier enabled, boolean drawStroke) {
        return colors(resourcesProvider, enabled, true, false, drawStroke);
    }

    public static BlurredBackgroundProvider headerColors(Theme.ResourcesProvider resourcesProvider, BooleanSupplier enabled) {
        return colors(resourcesProvider, enabled, false, true);
    }

    private static BlurredBackgroundProvider colors(Theme.ResourcesProvider resourcesProvider, BooleanSupplier enabled, boolean surface) {
        return colors(resourcesProvider, enabled, surface, false);
    }

    private static BlurredBackgroundProvider colors(Theme.ResourcesProvider resourcesProvider, BooleanSupplier enabled, boolean surface, boolean header) {
        return colors(resourcesProvider, enabled, surface, header, true);
    }

    private static BlurredBackgroundProvider colors(Theme.ResourcesProvider resourcesProvider, BooleanSupplier enabled, boolean surface, boolean header, boolean drawStroke) {
        return colors(resourcesProvider, enabled, surface, header, drawStroke, null);
    }

    private static BlurredBackgroundProvider colors(Theme.ResourcesProvider resourcesProvider, BooleanSupplier enabled,
                                                     boolean surface, boolean header, boolean drawStroke, IntSupplier solidColor) {
        if (AppearanceConfig.iosMode()) {
            return new BlurredBackgroundProviderBuilder(resourcesProvider)
                    .setBackgroundColor((r, dark) -> {
                        int base = Theme.getColor(Theme.key_windowBackgroundWhite, r);
                        if (!enabled.getAsBoolean()) {
                            return iosMatteColor(solidColor != null ? solidColor.getAsInt() : base, dark);
                        }
                        final float opacity = header ? IosLiquidGlassChatHeader.opacityPercent(dark) / 100f : overlayAlpha(dark, true);
                        return Theme.multAlpha(base, Math.max(surface ? .12f : 0f, opacity));
                    })
                    .setStrokeColorTop((r, dark) -> !drawStroke ? 0 : enabled.getAsBoolean()
                            ? (dark ? 0x66ffffff : 0x33ffffff) : (dark ? 0x3dffffff : 0x24ffffff))
                    .setStrokeColorBottom((r, dark) -> !drawStroke ? 0 : enabled.getAsBoolean()
                            ? (dark ? 0x22000000 : 0x33000000) : (dark ? 0x26ffffff : 0x1a000000))
                    .setStrokeWidth(AndroidUtilities.dpf2(.8f), AndroidUtilities.dpf2(.6f))
                    .setShadowColor(drawStroke ? 0x17000000 : 0, drawStroke ? 0x22000000 : 0)
                    .setShadowLayer(AndroidUtilities.dpf2(5), 0, AndroidUtilities.dpf2(2)).build();
        }
        return new BlurredBackgroundProviderBuilder(resourcesProvider)
                .setBackgroundColor((r, dark) -> header && AppearanceConfig.chatHeaderGlassDim() && enabled.getAsBoolean()
                        ? Theme.multAlpha(0xff000000, Math.max(.40f, overlayAlpha(dark, false))) : Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhite, r),
                        enabled.getAsBoolean() ? (surface ? Math.max(overlayAlpha(dark, false), dark ? .24f : .18f) : overlayAlpha(dark, false))
                                : org.telegram.messenger.LiteMode.isGlassPowerSaverApplied() ? 1f : .82f))
                .setStrokeColorTop(!drawStroke ? 0 : surface ? 0x99ffffff : 0x66ffffff, !drawStroke ? 0 : surface ? 0x99ffffff : 0x4dffffff)
                .setStrokeColorBottom(!drawStroke ? 0 : surface ? 0x40000000 : 0x24000000, !drawStroke ? 0 : surface ? 0x55ffffff : 0x26ffffff)
                .setStrokeWidth(AndroidUtilities.dpf2(surface ? 1.2f : .9f), AndroidUtilities.dpf2(surface ? .8f : .5f))
                .setShadowColor(drawStroke ? 0x24000000 : 0, drawStroke ? 0x33000000 : 0)
                .setShadowLayer(AndroidUtilities.dpf2(6), 0, AndroidUtilities.dpf2(2)).build();
    }
}
