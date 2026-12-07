package app.freezgram;

import android.graphics.Color;

import androidx.core.graphics.ColorUtils;

import org.telegram.ui.ActionBar.Theme;

public final class IosChatListColors {
    private IosChatListColors() {
    }

    public static int background(Theme.ResourcesProvider provider) {
        return isDark(provider) ? Color.BLACK : Theme.getColor(Theme.key_windowBackgroundWhite, provider);
    }

    public static int pinnedBackground(Theme.ResourcesProvider provider) {
        int text = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, provider);
        return ColorUtils.blendARGB(background(provider), text, isDark(provider) ? .11f : .032f);
    }

    public static int separator(Theme.ResourcesProvider provider, boolean pinned) {
        final int surface = pinned ? pinnedBackground(provider) : background(provider);
        return isDark(provider) ? ColorUtils.compositeColors(0x8c545458, surface) : 0xffc8c7cc;
    }

    public static int text(Theme.ResourcesProvider provider) {
        return isDark(provider) ? Color.WHITE : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, provider);
    }

    public static int selectedFolderBackground(Theme.ResourcesProvider provider) {
        return isDark(provider) ? 0xff121212 : 0xffe5e5ea;
    }

    public static int secondaryText(Theme.ResourcesProvider provider) {
        return isDark(provider) ? 0xff8d8e93 : 0xff8e8e93;
    }

    public static int unreadBackground(Theme.ResourcesProvider provider, boolean muted) {
        if (isDark(provider)) {
            return muted ? 0xff666666 : Color.WHITE;
        }
        return muted ? 0xffb6b6bb : Theme.getColor(Theme.key_chats_unreadCounter, provider);
    }

    public static int unreadText(Theme.ResourcesProvider provider, boolean muted) {
        if (isDark(provider)) {
            return Color.BLACK;
        }
        return muted ? Color.WHITE : Theme.getColor(Theme.key_chats_unreadCounterText, provider);
    }

    private static boolean isDark(Theme.ResourcesProvider provider) {
        return provider != null ? provider.isDark() : Theme.isCurrentThemeDark();
    }
}
