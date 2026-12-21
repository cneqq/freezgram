package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.Components.Premium.LimitReachedBottomSheet.TYPE_ACCOUNTS;

import org.telegram.messenger.FileLog;
import android.animation.Animator;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ShapeDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.math.MathUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import app.exteraless.appearance.AppearanceConfig;
import app.exteraless.appearance.MainTabsUiHelper;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.EdgeToEdgeSupportMode;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.FolderDrawable;
import org.telegram.ui.Components.HintsController;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Premium.LimitReachedBottomSheet;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.BlurredBackgroundWithFadeDrawable;
import org.telegram.ui.Components.blur3.RenderNodeWithHash;
import org.telegram.ui.Components.blur3.capture.IBlur3Hash;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.GlassEngine;
import org.telegram.utils.glass.GlassSettings;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.utils.glass.source.GlassSourceRenderNode;
import org.telegram.ui.Components.chat.ViewPositionWatcher;
import org.telegram.ui.Components.glass.GlassTabView;
import org.telegram.ui.Stories.recorder.HintView2;
import org.telegram.ui.web.WebBrowserSettings;
import org.telegram.ui.Wallet.WalletActivity;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Collections;

import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;
import tw.nekomimi.nekogram.BackButtonMenuRecent;
import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.helpers.AppRestartHelper;
import tw.nekomimi.nekogram.helpers.MainTabsHelper;
import tw.nekomimi.nekogram.helpers.PasscodeHelper;
import tw.nekomimi.nekogram.settings.GhostModeActivity;
import tw.nekomimi.nekogram.ui.BookmarkManagerActivity;
import tw.nekomimi.nekogram.utils.BrowserUtils;
import xyz.nextalone.nagram.NaConfig;

public class MainTabsActivity extends ViewPagerActivity implements NotificationCenter.NotificationCenterDelegate, FactorAnimator.Target {

    public static final int TABS_COUNT = 4;
    private static final int INDEX_CHATS = 0;
    private static final int INDEX_CONTACTS = 1;
    private static final int INDEX_SETTINGS = 2;
    private static final int INDEX_CALLS = 3;
    private static final int INDEX_PROFILE = 4;
    private static final int INDEX_NEWS = 5;

    private int[] iosTabs;
    private boolean lastNewsTabShown;

    private int[] readIosTabs() {
        if (!AppearanceConfig.iosMode()) {
            return null;
        }
        final boolean calls = MainTabsHelper.isCallsTabShown(currentAccount);
        final boolean news = isNewsTabEnabled();
        final int[] order = new int[TABS_COUNT + 1];
        int count = 0;
        if (!news && !MainTabsHelper.isContactsTabHidden()) order[count++] = INDEX_CONTACTS;
        if (calls) order[count++] = INDEX_CALLS;
        if (news) order[count++] = INDEX_NEWS;
        order[count++] = INDEX_CHATS;
        order[count++] = INDEX_SETTINGS;
        if (!MainTabsHelper.isProfileTabHidden()) order[count++] = INDEX_PROFILE;
        return java.util.Arrays.copyOf(order, count);
    }

    private int indexToPosition(int index) {
        if (iosTabs != null) {
            for (int position = 0; position < iosTabs.length; position++) {
                if (iosTabs[position] == index) return position;
            }
            return -1;
        }
        if (index == INDEX_CHATS) {
            return getPositionChats();
        } else if (index == INDEX_CONTACTS) {
            return MainTabsHelper.isContactsTabHidden() || isNewsTabEnabled() ? -1 : getPositionContacts();
        } else if (index == INDEX_NEWS) {
            return isNewsTabEnabled() ? getPositionContacts() : -1;
        } else if (index == INDEX_PROFILE) {
            return getPositionProfile();
        } else {
            return getPositionCallsOrSettings();
        }
    }

    private boolean isNewsTabEnabled() {
        return MainTabsHelper.isNewsTabShown(currentAccount);
    }

    private int getPositionChats() {
        return iosTabs != null ? indexToPosition(INDEX_CHATS) : MainTabsHelper.getChatsPosition();
    }

    private int getPositionContacts() {
        return iosTabs != null ? Math.max(indexToPosition(INDEX_CONTACTS), indexToPosition(INDEX_NEWS))
                : MainTabsHelper.getContactsPosition();
    }

    private int getPositionCallsOrSettings() {
        return MainTabsHelper.getCallsOrSettingsPosition();
    }

    private int getPositionProfile() {
        return iosTabs != null ? indexToPosition(INDEX_PROFILE) : MainTabsHelper.getProfilePosition();
    }

    private int getTabsCount() {
        return iosTabs != null ? iosTabs.length : MainTabsHelper.getFragmentsCount();
    }

    private static final int ANIMATOR_ID_TABS_VISIBLE = 0;
    private final BoolAnimator animatorTabsVisible = new BoolAnimator(ANIMATOR_ID_TABS_VISIBLE,
        this, CubicBezierInterpolator.EASE_OUT_QUINT, 380, true);


    private IUpdateLayout updateLayout;
    private boolean dropCallsFragmentAfterPageScroll;

    private UpdateLayoutWrapper updateLayoutWrapper;
    private app.exteraless.player.PlayerMiniView miniPlayer;
    private FrameLayout tabsViewWrapper;
    private MainTabsLayout tabsView;
    private BlurredBackgroundDrawable tabsViewBackground;
    private final org.telegram.messenger.Utilities.Callback<Boolean> iosGlassPowerSaverListener = applied -> {
        if (app.freezgram.IosLiquidGlassNavigation.isRequested()) blur3_updateColors();
    };
    private View fadeView;
    private boolean lastHideContacts = NaConfig.INSTANCE.getMainTabsHideContacts().Bool();
    private boolean lastHideCalls = MainTabsHelper.isCallsTabHidden();
    private boolean lastHideProfile = MainTabsHelper.isProfileTabHidden();

    public MainTabsActivity() {
        super();
        lastNewsTabShown = isNewsTabEnabled();
        iosTabs = readIosTabs();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            iBlur3SourceTabGlass = createTabSource(false);
            iBlur3SourceTabFrosted = createTabSource(true);
            iBlur3SourceTabFreezgram = createTabSource(false, true);
        } else {
            iBlur3SourceTabGlass = null;
            iBlur3SourceTabFrosted = null;
            iBlur3SourceTabFreezgram = null;
        }

        iBlur3SourceColor = new GlassSourceColor();

        Bulletin.Delegate delegate = new Bulletin.Delegate() {
            @Override
            public int getBottomOffset(int tag) {
                // В M3 всегда 64
                return navigationBarHeight + (NaConfig.INSTANCE.getHideBottomNavigationBar().Bool() ? 0 : dp(MainTabsUiHelper.getTabsFabOffsetDp())) + (miniPlayer != null ? (int) miniPlayer.getVisibleOffset() : 0);
            }
        };

        Bulletin.addDelegate(this, delegate);
        Bulletin.addDelegate(contentView, delegate);
    }

    /** The pages under the tabs: an intermediate node over one or two of them, their glass or their frosted glass. */
    @RequiresApi(api = Build.VERSION_CODES.S)
    private GlassSourceRenderNode createTabSource(boolean frosted) {
        return createTabSource(frosted, false);
    }

    @RequiresApi(api = Build.VERSION_CODES.S)
    private GlassSourceRenderNode createTabSource(boolean frosted, boolean freezgram) {
        final GlassSourceRenderNode source = new GlassSourceRenderNode(null);
        source.setupRenderer(new RenderNodeWithHash.Renderer() {
            @Override
            public void renderNodeCalculateHash(IBlur3Hash hash) {
                hash.add(getThemedColor(Theme.key_windowBackgroundWhite));
                hash.add(SharedConfig.chatBlurEnabled());
                for (int i = 0; i < viewPager.getChildCount(); i++) {
                    final View page = viewPager.getChildAt(i);
                    final BaseFragment fragment = getTabBackdropFragment(page);
                    if (fragment == null || !getTabBackdropBounds(fragment.fragmentView)) continue;
                    if (getTabPageSource(fragment, (TabFragmentDelegate) fragment, frosted, freezgram) != null) {
                        hash.add(fragment.getClassGuid());
                        hash.addF(fragmentPosition.left);
                        hash.addF(fragmentPosition.top);
                        hash.addF(fragmentPosition.width());
                        hash.addF(fragmentPosition.height());
                        hash.addF(page.getAlpha());
                    }
                }
            }

            @Override
            public void renderNodeUpdateDisplayList(Canvas canvas) {
                final int width = fragmentView.getMeasuredWidth();
                final int height = fragmentView.getMeasuredHeight();
                canvas.drawColor(getThemedColor(Theme.key_windowBackgroundWhite));

                for (int i = 0; i < viewPager.getChildCount(); i++) {
                    final View page = viewPager.getChildAt(i);
                    final BaseFragment fragment = getTabBackdropFragment(page);
                    if (fragment == null || !getTabBackdropBounds(fragment.fragmentView)) continue;
                    final GlassSourceRenderNode pageSource = getTabPageSource(fragment, (TabFragmentDelegate) fragment, frosted, freezgram);
                    if (pageSource == null) continue;
                    final int save = canvas.save();
                    if (page.getAlpha() < 1f) {
                        canvas.saveLayerAlpha(0, tabsCapturePosition.top - dp(2), width, tabsCapturePosition.bottom + dp(2),
                                Math.round(page.getAlpha() * 255f));
                    }
                    canvas.translate(fragmentPosition.left, fragmentPosition.top);
                    canvas.scale(fragmentPosition.width() / fragment.fragmentView.getWidth(),
                            fragmentPosition.height() / fragment.fragmentView.getHeight());
                    pageSource.draw(canvas, 0, 0, width, height);
                    canvas.restoreToCount(save);
                }
            }
        });
        return source;
    }

    private BaseFragment getTabBackdropFragment(View page) {
        if (page.getVisibility() != View.VISIBLE || page.getAlpha() <= 0f) return null;
        for (int i = 0; i < fragmentsArr.size(); i++) {
            final BaseFragment fragment = fragmentsArr.valueAt(i).fragment;
            if (fragment instanceof TabFragmentDelegate && fragment.fragmentView != null
                    && fragment.fragmentView.getParent() == page) {
                return fragment;
            }
        }
        return null;
    }

    private boolean getTabBackdropBounds(View view) {
        if (view.getWidth() <= 0 || view.getHeight() <= 0
                || !ViewPositionWatcher.computeRectInParent(view, contentView, fragmentPosition)) {
            return false;
        }
        final View page = (View) view.getParent();
        final float left = fragmentPosition.left + (view.getX() - page.getScrollX() - page.getPivotX()) * (page.getScaleX() - 1f);
        final float top = fragmentPosition.top + (view.getY() - page.getScrollY() - page.getPivotY()) * (page.getScaleY() - 1f);
        fragmentPosition.set(left, top, left + view.getWidth() * page.getScaleX(), top + view.getHeight() * page.getScaleY());
        return fragmentPosition.right > 0 && fragmentPosition.left < contentView.getWidth();
    }

    private GlassSourceRenderNode getTabPageSource(BaseFragment fragment, TabFragmentDelegate delegate,
                                                   boolean frosted, boolean freezgram) {
        if (freezgram) {
            return fragment.getFreezgramNavigationSource();
        }
        return frosted ? delegate.getFrostedGlassSource() : delegate.getGlassSource();
    }

    @Override
    protected FrameLayout createContentView(Context context) {
        return new FrameLayout(context) {
            @Override
            protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                super.onLayout(changed, left, top, right, bottom);
                checkUi_tabsPosition();
                checkUi_fadeView();
                blur3_updateFragmentsGlass();
            }

            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                updateIosNavigationSolidColor();
                blur3_updateFadeColors();
                final int color = getEstBackgroundColor();
                if (insetLeft != 0) {
                    canvas.drawRect(0, 0, insetLeft, getHeight(), Theme.fillingPaint(color));
                }
                if (insetRight != 0) {
                    canvas.drawRect(getWidth() - insetRight, 0, getWidth(), getHeight(), Theme.fillingPaint(color));
                }

                blur3_invalidateBlur();
                super.dispatchDraw(canvas);
            }
        };
    }

    private int getEstBackgroundColor() {
        return ColorUtils.blendARGB(
                getThemedColor(Theme.key_windowBackgroundGray),
                getThemedColor(Theme.key_windowBackgroundWhite),
                viewPager != null ? viewPager.getPositionVisibility(0) : 1);
    }

    private boolean tabletLayout;
    public void updateLayout() {
//        if (tabletLayout == AndroidUtilities.isTablet()) return;
//        tabletLayout = AndroidUtilities.isTablet();
//
//        final boolean isUpdateLayoutVisible = updateLayoutWrapper.isUpdateLayoutVisible();
//        final int updateLayoutHeight = isUpdateLayoutVisible ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
//        int bottomMargin = isUpdateLayoutVisible ? (navigationBarHeight + updateLayoutHeight) : 0;
//        if (tabletLayout) {
//            bottomMargin = Math.max(bottomMargin, navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
//        }
//        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL);
//        if (tabletLayout) {
//            lp.leftMargin = dp(6);
//            lp.rightMargin = dp(6);
//            lp.topMargin = dp(6);
//        }
//        lp.bottomMargin = bottomMargin;
//
//        viewPager.setLayoutParams(lp);
//        viewPager.setTabletLayout(tabletLayout);
//        checkUi_fadeView();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateLayout();
    }

    @Override
    public void onResume() {
        super.onResume();
        if (miniPlayer != null) {
            miniPlayer.update(true);
        }
        blur3_updateColors();
        checkContactsTabBadge();
        checkUnreadCount(true);

        showAccountChangeHint();
    }

    private void checkContactsTabBadge() {
        if (tabsView != null && tabs[INDEX_CONTACTS] != null) {
            final boolean hasPermission = Build.VERSION.SDK_INT >= 23 && ContactsController.hasContactsPermission();
            if (hasPermission) {
                MessagesController.getGlobalNotificationsSettings().edit().putBoolean("askAboutContacts2", true).apply();
            }
            if (Build.VERSION.SDK_INT >= 23 && UserConfig.getInstance(currentAccount).syncContacts && !hasPermission && MessagesController.getGlobalNotificationsSettings().getBoolean("askAboutContacts2", true)) {
                tabs[INDEX_CONTACTS].setCounter("!", true, true);
            } else {
                tabs[INDEX_CONTACTS].setCounter(null, true, true);
            }
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (accountSwitchHint != null) {
            accountSwitchHint.hide();
        }
    }

    @Override
    public View createView(Context context) {
        super.createView(context);
        Bulletin.addDelegate(contentView, getBulletinDelegate());
        tabletLayout = false;

        final boolean compact = MainTabsHelper.isMainTabsHideTitleStyle();

        tabsView = new MainTabsLayout(context, resourceProvider, AppearanceConfig.iosMode());
        tabsView.setClipChildren(false);
        // В M3 панель без внутренних
        // отступов и без ограничения ширины
        MainTabsUiHelper.applyTabsLayoutStyle(tabsView, dp(328 + DialogsActivity.MAIN_TABS_MARGIN * 2));

        tabs = new GlassTabView[6];
        tabs[INDEX_CHATS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.CHATS, R.string.MainTabsChats);
        tabs[INDEX_CONTACTS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.CONTACTS, R.string.MainTabsContacts);
        tabs[INDEX_SETTINGS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.SETTINGS, R.string.Settings);
        tabs[INDEX_CALLS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.CALLS, R.string.MainTabsCalls);
        tabs[INDEX_PROFILE] = GlassTabView.createAvatar(context, resourceProvider, currentAccount, R.string.MainTabsProfile);
        tabs[INDEX_NEWS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.NEWS, R.string.NewsTitle);
        tabs[INDEX_CHATS].setOnLongClickListener(this::openFoldersSelector);
        tabs[INDEX_NEWS].setOnLongClickListener(this::openNewsSettings);
        tabs[INDEX_CONTACTS].setOnLongClickListener(this::openContactsSelector);
        tabs[INDEX_CALLS].setOnLongClickListener(this::openCallsSelector);
        tabs[INDEX_PROFILE].setOnLongClickListener(this::openAccountSelector);
        for (GlassTabView tab : tabs) {
            if (AppearanceConfig.iosMode()) {
                tab.applyIosMainNavigationStyle();
            }
            tab.setMainTabsCompact(compact);
        }

        tabsView.addTabToIgnoreClick(tabs[INDEX_CHATS]);
        tabsView.addTabToIgnoreClick(tabs[INDEX_CONTACTS]);
        tabsView.addTabToIgnoreClick(tabs[INDEX_SETTINGS]);
        tabsView.addTabToIgnoreClick(tabs[INDEX_PROFILE]);
        tabsView.addTabToIgnoreClick(tabs[INDEX_CALLS]);
        tabsView.addTabToIgnoreClick(tabs[INDEX_NEWS]);

        final int[] displayOrder = iosTabs != null
                ? new int[]{INDEX_CONTACTS, INDEX_CALLS, INDEX_NEWS, INDEX_CHATS, INDEX_SETTINGS, INDEX_PROFILE}
                : new int[]{INDEX_CHATS, INDEX_NEWS, INDEX_CONTACTS, INDEX_SETTINGS, INDEX_CALLS, INDEX_PROFILE};
        for (int index : displayOrder) {
            final GlassTabView view = tabs[index];
            final int tabIndex = index;
            tabs[index].setOnLongClickListener(v -> processLongClick(v, tabIndex));
            tabs[index].setOnClickListener(v -> {
                final boolean ios = AppearanceConfig.iosMode();
                if (viewPager.isTouch() || (!ios && viewPager.isManualScrolling())) {
                    return;
                }
                final int position = indexToPosition(tabIndex);
                if (position < 0) {
                    return;
                }

                if (ios && viewPager.isManualScrolling()) {
                    if (position == viewPager.getNextPosition()) return;
                    viewPager.finishManualScroll();
                }

                if (viewPager.getCurrentPosition() == position) {
                    final BaseFragment fragment = getCurrentVisibleFragment();
                    if (fragment instanceof MainTabsActivity.TabFragmentDelegate) {
                        ((MainTabsActivity.TabFragmentDelegate) fragment).onParentScrollToTop();
                    }
                    return;
                }

                final boolean animate = !ios || SharedConfig.animationsEnabled()
                        && (Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled());
                selectTab(position, animate);
                if (animate) {
                    viewPager.scrollToPosition(position);
                } else {
                    viewPager.setPosition(position);
                }
                updateIosNavigationSolidColor();
                invalidateTabsGlass();
            });

            tabsView.addView(tabs[index]);
            tabsView.setViewVisible(view, true, false);
        }
        checkUi_callTabVisible(MainTabsHelper.isCallsTabShown(currentAccount), false);
        checkUi_contactsOrNewsTabVisible(false);

        selectTab(viewPager.getCurrentPosition(), false);

        iBlur3SourceColor.setColor(getThemedColor(Theme.key_windowBackgroundWhite));

        final ViewPositionWatcher viewPositionWatcher = new ViewPositionWatcher(contentView);

        final GlassSourceRenderNode liquidSource = app.freezgram.IosLiquidGlassNavigation.isRequested()
                ? iBlur3SourceTabFreezgram : iBlur3SourceTabGlass;
        BlurredBackgroundDrawableViewFactory iBlur3FactoryGlass = new BlurredBackgroundDrawableViewFactory(
            liquidSource != null ? liquidSource : iBlur3SourceColor,
            iBlur3SourceTabFrosted != null ? iBlur3SourceTabFrosted : iBlur3SourceColor,
            iBlur3SourceColor);
        iBlur3FactoryGlass.setSourceRootView(viewPositionWatcher, contentView);
        iBlur3FactoryGlass.setLiquidGlassEffectAllowed(MainTabsUiHelper.isIosNavigationBar()
                ? app.freezgram.IosLiquidGlassNavigation.isEnabled()
                : true);

        tabsViewBackground = iBlur3FactoryGlass.create(tabsView,
                AppearanceConfig.iosMode() && app.freezgram.IosLiquidGlassNavigation.isRequested()
                        ? app.freezgram.LiquidGlassStyle.navigationColors(resourceProvider,
                                app.freezgram.IosLiquidGlassNavigation::isEnabled, this::getIosNavigationSolidColor)
                        : BlurredBackgroundProviderImpl.mainTabs(resourceProvider));
        tabsViewBackground.setRadius(MainTabsUiHelper.getBackgroundRadius());
        tabsViewBackground.setPadding(MainTabsUiHelper.getBackgroundInset());
        if (app.freezgram.IosLiquidGlassNavigation.isRequested()) {
            app.freezgram.IosLiquidGlassNavigation.configure(tabsViewBackground);
        }
        tabsView.setBackground(tabsViewBackground);

        BlurredBackgroundDrawableViewFactory iBlur3FactoryFade = new BlurredBackgroundDrawableViewFactory(iBlur3SourceColor);
        iBlur3FactoryFade.setSourceRootView(viewPositionWatcher, contentView);

        fadeView = new View(context);
        BlurredBackgroundWithFadeDrawable fadeDrawable = new BlurredBackgroundWithFadeDrawable(iBlur3FactoryFade.create(fadeView, null));
        fadeDrawable.setFadeHeight(dp(60), true);
        fadeView.setBackground(fadeDrawable);

        contentView.addView(fadeView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 0, Gravity.BOTTOM));

        miniPlayer = new app.exteraless.player.PlayerMiniView(context, this, resourceProvider);
        miniPlayer.setOffsetListener(this::onMiniPlayerOffsetChanged);
        contentView.addView(miniPlayer, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, app.exteraless.player.PlayerMiniView.HEIGHT_DP + 16, Gravity.BOTTOM));
        contentView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(@NonNull View v) {
                v.getViewTreeObserver().addOnPreDrawListener(miniPlayerAnchorListener);
            }

            @Override
            public void onViewDetachedFromWindow(@NonNull View v) {
                v.getViewTreeObserver().removeOnPreDrawListener(miniPlayerAnchorListener);
            }
        });

        tabsViewWrapper = new FrameLayout(context);
        tabsViewWrapper.setOnClickListener(v -> {});
        // В M3 панель во всю ширину,
        // высота досчитывается вместе с нижним системным отступом в applyTabsBottomInset
        tabsViewWrapper.addView(tabsView, LayoutHelper.createFrame(MainTabsUiHelper.getTabsViewWidth(), MainTabsUiHelper.getTabsViewHeightDp(), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        tabsViewWrapper.setClipToPadding(false);
        contentView.addView(tabsViewWrapper, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        updateLayoutWrapper = new UpdateLayoutWrapper(context);
        contentView.addView(updateLayoutWrapper, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        updateLayout = ApplicationLoader.applicationLoaderInstance.takeUpdateLayout(getParentActivity(), updateLayoutWrapper);
        if (updateLayout != null) {
            updateLayout.updateAppUpdateViews(currentAccount, false);
        }

        updateLayout();
        checkUnreadCount(false);
        return contentView;
    }

    private void checkUnreadCount(boolean animated) {
        if (tabsView == null) {
            return;
        }

        final int unreadCount = MessagesStorage.getInstance(currentAccount).getMainUnreadCount();
        final GlassTabView chats = tabs[INDEX_CHATS];
        final boolean ios = iosTabs != null;
        final String badge = unreadCount <= 0 ? null : ios
                ? LocaleController.formatShortNumber(unreadCount, null)
                : LocaleController.formatNumber(unreadCount, ',');
        chats.setCounter(badge, false, animated);
        if (ios) {
            ViewCompat.setStateDescription(chats, unreadCount > 0
                    ? LocaleController.formatPluralString("NewMessages", unreadCount) : null);
        }
        checkOtherAccountsUnreadCount(animated);
    }

    private void checkOtherAccountsUnreadCount(boolean animated) {
        if (tabsView == null) {
            return;
        }

        int unread = 0;
        if (AppearanceConfig.iosMode() && SharedConfig.showNotificationsForAllAccounts) {
            for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
                if (account != currentAccount && UserConfig.getInstance(account).isClientActivated()
                        && !PasscodeHelper.isAccountHidden(account)) {
                    unread += NotificationsController.getInstance(account).getTotalUnreadCount();
                }
            }
        }
        final GlassTabView accountTab = getAccountTab();
        accountTab.setCounter(unread > 0 ? LocaleController.formatShortNumber(unread, null) : null, false, animated);
        ViewCompat.setStateDescription(accountTab,
                unread > 0 ? LocaleController.formatPluralString("NewMessages", unread) : null);
    }

    private GlassTabView getAccountTab() {
        return tabs[iosTabs != null ? INDEX_SETTINGS : INDEX_PROFILE];
    }

    public boolean openContactsSelector(View anchor) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ItemOptions o = ItemOptions.makeOptions(this, anchor);
        o.add(R.drawable.msg_contact_add, getString(R.string.NewContact), () -> {
            new NewContactBottomSheet(this, getContext()).show();
        });
        o.add(R.drawable.msg_calls, getString(R.string.VoipChatRecentCalls), () -> {
            Bundle args = new Bundle();
            args.putBoolean("needFinishFragment", false);
            presentFragment(new CallLogActivity(args));
        });
        o.add(R.drawable.msg_archive_hide, getString(R.string.MainTabsHideContacts), () -> {
            NaConfig.INSTANCE.getMainTabsHideContacts().setConfigBool(true);
            AndroidUtilities.runOnUIThread(this::rebuildContactsSlot);
        });
        o.setBlur(true);
        o.translate(0, -dp(4));
        o.setGravity(Gravity.LEFT);
        final android.graphics.drawable.Drawable bg = MainTabsUiHelper.createMainTabsScrimBackground(resourceProvider, false);
        o.setScrimViewBackground(bg);
        o.show();
        return true;
    }

    private boolean openNewsSelector(View anchor) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ItemOptions o = ItemOptions.makeOptions(this, anchor);
        o.add(getString(R.string.NewsSettings), () -> openNewsSettings(anchor));
        o.add(R.drawable.msg_archive_hide, getString(R.string.FreezgramHideNewsTab), () -> {
            AppearanceConfig.hideNewsTab.setConfigBool(true);
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.feedTabVisibleToggled);
        });
        o.setBlur(true);
        o.translate(0, -dp(4));
        o.setGravity(Gravity.LEFT);
        final android.graphics.drawable.Drawable bg = MainTabsUiHelper.createMainTabsScrimBackground(resourceProvider, false);
        o.setScrimViewBackground(bg);
        o.show();
        return true;
    }

    /** [NEWS-SETTINGS] A long press on News opens its settings, through the feed when it is open (it follows a change). */
    private boolean openNewsSettings(View anchor) {
        if (getContext() == null || getParentActivity() == null || !isNewsTabEnabled()) return false;
        anchor.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS, android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        for (int a = 0, N = fragmentsArr.size(); a < N; a++) {
            final BaseFragment fragment = fragmentsArr.valueAt(a).fragment;
            if (fragment instanceof NewsActivity) {
                ((NewsActivity) fragment).openNewsSettings();
                return true;
            }
        }
        presentFragment(new NewsSettingsActivity(null));
        return true;
    }

    public boolean openCallsSelector(View anchor) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ItemOptions o = ItemOptions.makeOptions(this, anchor);
        o.add(R.drawable.menu_call_create, getString(R.string.GroupCallCreate2), () -> CallLogActivity.openCreateCall(this));
        if (getUserConfig().showCallsTab) {
            o.add(R.drawable.msg_archive_hide, getString(R.string.HideCallTab), () -> {
                getUserConfig().setShowCallsTab(false);
                checkUi_callTabVisible(false, true);
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.callTabsVisibleToggled);
            });
        } else {
            o.add(R.drawable.menu_add_tab_24, getString(R.string.GroupCallShowInMainTabs), () -> {
                getUserConfig().setShowCallsTab(true);
                checkUi_callTabVisible(MainTabsHelper.isCallsTabShown(currentAccount), true);
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.callTabsVisibleToggled);
            });
        }
        o.setBlur(true);
        o.translate(0, -dp(4));
        final android.graphics.drawable.Drawable bg = MainTabsUiHelper.createMainTabsScrimBackground(resourceProvider, false);
        o.setScrimViewBackground(bg);
        o.show();
        return true;
    }

    private Integer pendingFolderId;

    private boolean openFoldersSelector(View anchor) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ArrayList<MessagesController.DialogFilter> filters = getMessagesController().getDialogFilters();
        if (filters == null || filters.size() <= 1) return false;

        final ItemOptions o = ItemOptions.makeOptions(this, anchor);
        for (int i = 0; i < filters.size(); i++) {
            final MessagesController.DialogFilter folder = filters.get(i);
            final ActionBarMenuSubItem folderItem = new ActionBarMenuSubItem(getParentActivity(), 2, false, false, getResourceProvider());
            folderItem.setPadding(dp(18), 0, dp(18), 0);
            CharSequence title = folder.isDefault() ? getString(R.string.FilterAllChats) : folder.name;
            title = Emoji.replaceEmoji(title, folderItem.getTextView().getPaint().getFontMetricsInt(), false);
            if (!folder.isDefault()) {
                title = MessageObject.replaceAnimatedEmoji(title, folder.entities, folderItem.getTextView().getPaint().getFontMetricsInt());
            }
            final int unreadCount = folder.isDefault()
                    ? MessagesStorage.getInstance(currentAccount).getMainUnreadCount()
                    : folder.unreadCount;
            if (unreadCount > 0) {
                final SpannableStringBuilder titleWithCounter = new SpannableStringBuilder(title);
                final int counterStart = titleWithCounter.length();
                titleWithCounter.append(String.valueOf(unreadCount));
                titleWithCounter.setSpan(
                        new FolderCounterSpan(unreadCount, hasUnmutedUnreadDialogs(folder)),
                        counterStart,
                        titleWithCounter.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                );
                title = titleWithCounter;
                folderItem.setContentDescription(
                        TextUtils.concat(
                                folder.isDefault() ? getString(R.string.FilterAllChats) : folder.name,
                                "\n",
                                LocaleController.formatPluralString("AccDescrUnreadCount", unreadCount)
                        )
                );
            }
            folderItem.setEmojiCacheType(folder.title_noanimate ? AnimatedEmojiDrawable.CACHE_TYPE_NOANIMATE_FOLDER : AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES);
            final int color = getMessagesController().folderTags ? folder.color : -1;
            folderItem.setTextAndIcon(title, 0, new FolderDrawable(getContext(), R.drawable.msg_folders, color));
            folderItem.getTextView().setEmojiColor(getThemedColor(Theme.key_featuredStickers_addButton));
            folderItem.setMinimumWidth(160);
            folderItem.setOnClickListener(e -> {
                o.dismiss();
                openFolder(folder.id);
            });
            o.addView(folderItem, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        o.addGap();
        addChatsMenuItems(o, anchor);
//        o.setBlur(true);
        o.translate(-dp(8), -dp(4));
        o.setMaxHeight(Math.min(dp(560), Math.max(dp(320), AndroidUtilities.displaySize.y - dp(120))));
        final android.graphics.drawable.Drawable bg = MainTabsUiHelper.createMainTabsScrimBackground(resourceProvider, false);
        o.setScrimViewBackground(bg);
        o.setGravity(Gravity.LEFT);
        o.show();

        return true;
    }

    private boolean hasUnmutedUnreadDialogs(MessagesController.DialogFilter folder) {
        final MessagesController messagesController = getMessagesController();
        final ArrayList<TLRPC.Dialog> dialogs = folder.isDefault()
                ? messagesController.getDialogs(0)
                : messagesController.getAllDialogs();
        for (int i = 0; i < dialogs.size(); i++) {
            final TLRPC.Dialog dialog = dialogs.get(i);
            if (!folder.isDefault()) {
                long dialogId = dialog.id;
                if (DialogObject.isEncryptedDialog(dialogId)) {
                    final TLRPC.EncryptedChat encryptedChat = messagesController.getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
                    if (encryptedChat != null) {
                        dialogId = encryptedChat.user_id;
                    }
                }
                if (!folder.includesDialog(getAccountInstance(), dialogId, dialog)) {
                    continue;
                }
            }
            if ((messagesController.getDialogUnreadCount(dialog) > 0 || dialog.unread_mark)
                    && !messagesController.isDialogMuted(dialog.id, 0)) {
                return true;
            }
        }
        return false;
    }

    private class FolderCounterSpan extends ReplacementSpan {

        private static final float HEIGHT_DP = 17.333f;
        private final String count;
        private final boolean hasUnmutedUnreadDialogs;
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float counterWidth;

        FolderCounterSpan(int count, boolean hasUnmutedUnreadDialogs) {
            this.count = String.valueOf(count);
            this.hasUnmutedUnreadDialogs = hasUnmutedUnreadDialogs;
            textPaint.setTextSize(AndroidUtilities.dpf2(11));
            textPaint.setTypeface(AndroidUtilities.bold());
            counterWidth = Math.max(dp(HEIGHT_DP - 10), textPaint.measureText(this.count)) + dp(10);
        }

        @Override
        public int getSize(@NonNull Paint paint, CharSequence text, int start, int end, @Nullable Paint.FontMetricsInt fm) {
            return (int) Math.ceil(dp(5) + counterWidth);
        }

        @Override
        public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, @NonNull Paint paint) {
            final float left = x + dp(5);
            final float centerY = (top + bottom) / 2f + dp(1);
            final float halfHeight = dp(HEIGHT_DP) / 2f;
            backgroundPaint.setColor(getThemedColor(
                hasUnmutedUnreadDialogs ?
                    Theme.key_featuredStickers_addButton :
                    Theme.key_chats_tabUnreadUnactiveBackground
            ));
            textPaint.setColor(getThemedColor(Theme.key_actionBarDefault));
            AndroidUtilities.rectTmp.set(left, centerY - halfHeight, left + counterWidth, centerY + halfHeight);
            canvas.drawRoundRect(AndroidUtilities.rectTmp, halfHeight, halfHeight, backgroundPaint);
            final Paint.FontMetrics fontMetrics = textPaint.getFontMetrics();
            final float baseline = centerY - (fontMetrics.ascent + fontMetrics.descent) / 2f;
            canvas.drawText(count, left + (counterWidth - textPaint.measureText(count)) / 2f, baseline, textPaint);
        }
    }

    private void openFolder(int folderId) {
        if (viewPager.getCurrentPosition() == getPositionChats() && dialogsActivity != null) {
            dialogsActivity.scrollToFolder(folderId);
        } else {
            if (dialogsActivity == null) {
                prepareDialogsActivity(null);
            }
            pendingFolderId = folderId;
            selectTab(getPositionChats(), true);
            viewPager.scrollToPosition(getPositionChats());
        }
    }

    public boolean openAccountSelector(View button) {
        final ItemOptions o = ItemOptions.makeOptions(this, button);
        addAccountSelectorItems(o, button);
        setupPopupMenuStyle(o);
        o.show();
        HintsController.Hint.AccountSwitchHint.doNotShowAgain();
        return true;
    }

    private void addAccountSelectorItems(ItemOptions o, View button) {
        final ArrayList<Integer> accountNumbers = new ArrayList<>();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (PasscodeHelper.isAccountHidden(a)) continue;
            if (UserConfig.getInstance(a).isClientActivated()) {
                accountNumbers.add(a);
            }
        }
        Collections.sort(accountNumbers, (o1, o2) -> {
            long l1 = UserConfig.getInstance(o1).loginTime;
            long l2 = UserConfig.getInstance(o2).loginTime;
            if (l1 > l2) {
                return 1;
            } else if (l1 < l2) {
                return -1;
            }
            return 0;
        });

        if (UserConfig.getActivatedAccountsCount() < UserConfig.MAX_ACCOUNT_COUNT) {
            o.add(R.drawable.msg_addbot, getString(R.string.AddAccount), () -> {
                int freeAccounts = 0;
                Integer availableAccount = null;
                for (int a = UserConfig.MAX_ACCOUNT_COUNT - 1; a >= 0; a--) {
                    if (!UserConfig.getInstance(a).isClientActivated()) {
                        freeAccounts++;
                        if (availableAccount == null) {
                            availableAccount = a;
                        }
                    }
                }
                if (!UserConfig.hasPremiumOnAccounts()) {
                    freeAccounts -= (UserConfig.MAX_ACCOUNT_COUNT - UserConfig.MAX_ACCOUNT_DEFAULT_COUNT);
                }
                if (freeAccounts > 0 && availableAccount != null) {
                    presentFragment(new LoginActivity(availableAccount));
                } else if (!UserConfig.hasPremiumOnAccounts()) {
                    showDialog(new LimitReachedBottomSheet(this, getContext(), TYPE_ACCOUNTS, currentAccount, null));
                }
            });
        }

        if (BuildConfig.DEBUG) {
            o.add(R.drawable.menu_download_round, "Dump Canvas", () -> AndroidUtilities.runOnUIThread(this::dumpCanvas, 1000));
        }

        if (accountNumbers.size() > 0) {
            if (o.getItemsCount() > 0) o.addGap();
            for (int acc : accountNumbers) {
                final int account = acc;
                final View btn = accountView(acc, currentAccount == acc);
                btn.setOnClickListener(v -> {
                    final LaunchActivity activity = LaunchActivity.instance;
                    if (currentAccount == account || activity == null) return;
                    o.setOnDismiss(() -> button.postOnAnimation(() -> {
                        if (LaunchActivity.instance == activity && !activity.isFinishing()) {
                            activity.switchToAccount(account, true);
                        }
                    }));
                    o.dismiss();
                });
                o.addView(btn, LayoutHelper.createLinear(230, 48));
            }
        }
    }

    public LinearLayout accountView(int account, boolean selected) {
        final LinearLayout btn = new LinearLayout(getContext());
        btn.setOrientation(LinearLayout.HORIZONTAL);
        ThemeBind.selectorBackground(btn, Theme.createRadSelectorDrawable(getThemedColor(Theme.key_listSelector), 0, 0), null, ThemeBind.of(Theme.key_listSelector), getResourceProvider());

        final TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();

        final AvatarDrawable avatarDrawable = new AvatarDrawable();
        avatarDrawable.setInfo(user);

        final FrameLayout avatarContainer = new FrameLayout(getContext()) {
            private final Paint selectedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                if (selected) {
                    selectedPaint.setStyle(Paint.Style.STROKE);
                    selectedPaint.setStrokeWidth(dp(1.33f));
                    selectedPaint.setColor(getThemedColor(Theme.key_featuredStickers_addButton));
                    canvas.drawCircle(getWidth() / 2.0f, getHeight() / 2.0f, dp(16), selectedPaint);
                }
                super.dispatchDraw(canvas);
            }
        };
        btn.addView(avatarContainer, LayoutHelper.createLinear(34, 34, Gravity.CENTER_VERTICAL, 12, 0, 0, 0));

        final BackupImageView avatarView = new BackupImageView(getContext());
        if (selected) {
            avatarView.setScaleX(0.833f);
            avatarView.setScaleY(0.833f);
        }
        avatarView.setRoundRadius(dp(16));
        avatarView.getImageReceiver().setCurrentAccount(account);
        avatarView.setForUserOrChat(user, avatarDrawable);
        avatarContainer.addView(avatarView, LayoutHelper.createLinear(32, 32, Gravity.CENTER, 1, 1, 1, 1));

        final TextView textView = new TextView(getContext());
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        ThemeBind.textColor(textView, Theme.key_dialogTextBlack, getResourceProvider());
        textView.setText(UserObject.getUserName(user));
        textView.setMaxLines(2);
        textView.setEllipsize(TextUtils.TruncateAt.END);
        btn.addView(textView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 13, 0, 14, 0));

        return btn;
    }

    @Override
    protected void onViewPagerScrollEnd() {
        if (tabsView != null) {
            selectTab(viewPager.getCurrentPosition(), true);
            setGestureSelectedOverride(0, false);
        }
        blur3_invalidateBlur();

        if (viewPager != null) {
            final int currentPosition = viewPager.getCurrentPosition();
            if (getPositionCallsOrSettings() >= 0 && currentPosition != getPositionCallsOrSettings()
                    && dropCallsFragmentAfterPageScroll) {
                dropFragmentAtPosition(getPositionCallsOrSettings());
                dropCallsFragmentAfterPageScroll = false;
            }
            if (!AppearanceConfig.iosMode() && getPositionProfile() >= 0 && currentPosition != getPositionProfile()) {
                dropFragmentAtPosition(getPositionProfile());
            }
            if (pendingFolderId != null && currentPosition == getPositionChats() && dialogsActivity != null) {
                dialogsActivity.scrollToFolder(pendingFolderId);
                pendingFolderId = null;
            }
        }

    }

    @Override
    protected void onViewPagerTabAnimationUpdate(boolean manual) {
        final boolean isDragByGesture = !manual;

        if (tabsView != null) {
            final float position = viewPager.getPositionAnimated();
            setGestureSelectedOverride(position, isDragByGesture);
            if (isDragByGesture) {
                selectTab(Math.round(position), true);
            }
        }

        checkUi_fadeView();
        blur3_invalidateBlur();
        contentView.invalidate();
    }


    @Override
    protected int getFragmentsCount() {
        return getTabsCount();
    }

    @Override
    protected int getStartPosition() {
        return getPositionChats();
    }

    private DialogsActivity dialogsActivity;

    @Override
    public boolean onBackPressed(boolean invoked) {
        final boolean result = super.onBackPressed(invoked);
        if (result) {
            final int startPosition = getStartPosition();
            if (viewPager.getCurrentPosition() != startPosition) {
                if (invoked) {
                    viewPager.scrollToPosition(startPosition);
                }
                return false;
            }
        }
        return result;
    }

    public DialogsActivity prepareDialogsActivity(Bundle bundle) {
        if (bundle == null) {
            bundle = new Bundle();
        }

        bundle.putBoolean("hasMainTabs", true);
        dialogsActivity = prepareTabFragment(new DialogsActivity(bundle));
        dialogsActivity.setMainTabsActivityController(new MainTabsActivityControllerImpl());
        putFragmentAtPosition(getPositionChats(), dialogsActivity);
        return dialogsActivity;
    }

    @Override
    protected BaseFragment createBaseFragmentAt(int position) {
        if (isNewsTabEnabled() && position == getPositionContacts()) {
            return prepareTabFragment(new NewsActivity());
        } else if (!MainTabsHelper.isContactsTabHidden() && position == getPositionContacts()) {
            Bundle args = new Bundle();
            args.putBoolean("needPhonebook", true);
            args.putBoolean("needFinishFragment", false);
            args.putBoolean("hasMainTabs", true);
            return prepareTabFragment(new ContactsActivity(args));
        } else if (iosTabs != null
                ? position == indexToPosition(INDEX_CALLS) || position == indexToPosition(INDEX_SETTINGS)
                : position == getPositionCallsOrSettings()) {
            if (iosTabs != null ? position == indexToPosition(INDEX_CALLS) : MainTabsHelper.isCallsTabShown(currentAccount)) {
                Bundle args = new Bundle();
                args.putBoolean("needFinishFragment", false);
                args.putBoolean("hasMainTabs", true);
                return prepareTabFragment(new CallLogActivity(args));
            }
            Bundle args = new Bundle();
            args.putBoolean("hasMainTabs", true);
            return prepareTabFragment(new SettingsActivity(args));
        } else if (position == getPositionChats()) {
            Bundle args = new Bundle();
            args.putBoolean("hasMainTabs", true);
            dialogsActivity = new DialogsActivity(args);
            dialogsActivity.setMainTabsActivityController(new MainTabsActivityControllerImpl());
            return prepareTabFragment(dialogsActivity);
        } else if (position == getPositionProfile()) {
            Bundle args = new Bundle();
            args.putLong("user_id", UserConfig.getInstance(currentAccount).getClientUserId());
            args.putBoolean("my_profile", true);
            // args.putBoolean("expandPhoto", true);
            args.putBoolean("hasMainTabs", true);
            return prepareTabFragment(new ProfileActivity(args));
        }
        return null;
    }

    public DialogsActivity getDialogsActivity() {
        return dialogsActivity;
    }

    /* */

    @Override
    public void clearViews() {
        final boolean hideContacts = MainTabsHelper.isContactsTabHidden();
        final boolean hideCalls = MainTabsHelper.isCallsTabHidden();
        final boolean hideProfile = MainTabsHelper.isProfileTabHidden();
        final int[] updatedIosTabs = readIosTabs();
        if (!java.util.Arrays.equals(iosTabs, updatedIosTabs)) {
            updateIosTabPositions(updatedIosTabs);
            if (viewPager != null) {
                viewPager.currentPosition = getPositionChats();
            }
            lastHideContacts = hideContacts;
            lastHideCalls = hideCalls;
            lastHideProfile = hideProfile;
        } else if (iosTabs == null && (hideContacts != lastHideContacts || hideCalls != lastHideCalls
                || hideProfile != lastHideProfile)) {
            if (viewPager != null) {
                // Ensure ViewPagerFixed is not left with an out-of-range position on rebuild.
                viewPager.setPosition(getStartPosition());
            }

            // Fragment positions are cached. Drop non-chats fragments to avoid mismatches after layout changes.
            for (int pos = 1; pos <= 3; pos++) {
                dropFragmentAtPosition(pos);
            }

            dropCallsFragmentAfterPageScroll = false;
            lastHideContacts = hideContacts;
            lastHideCalls = hideCalls;
            lastHideProfile = hideProfile;
        }

        super.clearViews();
    }

    private void updateIosTabPositions(int[] updatedIosTabs) {
        final int oldChatsPosition = getPositionChats();
        final FragmentState chats = fragmentsArr.get(oldChatsPosition);
        fragmentsArr.remove(oldChatsPosition);
        while (fragmentsArr.size() > 0) {
            dropFragmentAtPosition(fragmentsArr.keyAt(fragmentsArr.size() - 1));
        }
        iosTabs = updatedIosTabs;
        if (chats != null) fragmentsArr.put(getPositionChats(), chats);
        dropCallsFragmentAfterPageScroll = false;
    }

    private void rebuildIosTabs() {
        final int[] updatedIosTabs = readIosTabs();
        if (java.util.Arrays.equals(iosTabs, updatedIosTabs)) return;
        updateIosTabPositions(updatedIosTabs);
        if (viewPager == null) return;
        final int position = getPositionChats();
        viewPager.currentPosition = position;
        viewPager.rebuild(false);
        checkUi_callTabVisible(MainTabsHelper.isCallsTabShown(currentAccount), true);
        checkUi_contactsOrNewsTabVisible(true);
        selectTab(position, false);
        checkUnreadCount(false);
    }

    public GlassTabView[] tabs;
    private int selectedNavigationPosition = -1;

    public void selectTab(int position, boolean animated) {
        selectedNavigationPosition = position;
        for (int a = 0; a < tabs.length; a++) {
            GlassTabView tab = tabs[a];
            tab.setSelected(indexToPosition(a) == position, animated);
        }
        tabsView.invalidate();
    }

    public void setGestureSelectedOverride(float animatedPosition, boolean allow) {
        for (int index = 0; index < tabs.length; index++) {
            final int position = indexToPosition(index);
            final float visibility = Math.max(0, 1f - Math.abs(position - animatedPosition));
            tabs[index].setGestureSelectedOverride(visibility, allow);
        }
        tabsView.setIosPagerSelecting(allow);
    }


    /* * */

    public interface TabFragmentDelegate {
        default void onParentTabAppear() {
        }

        default boolean canParentTabsSlide(MotionEvent ev, boolean forward) {
            return false;
        }

        default void onParentScrollToTop() {

        }

        default GlassSourceRenderNode getGlassSource() {
            return null;
        }

        default GlassSourceRenderNode getFrostedGlassSource() {
            return null;
        }

        default void onParentBecomeFullyVisible() {

        }

        default void setParentTabsGlassInvalidationCallback(Runnable callback) {

        }

        default void setMiniPlayerInset(float inset, int padding) {

        }

        default void setMiniPlayerTopPadding(int padding) {

        }

        default float getMiniPlayerTopAnchor() {
            return -1;
        }

        default float getMiniPlayerTopVisibility() {
            return 1f;
        }
    }

    private <T extends BaseFragment> T prepareTabFragment(T fragment) {
        if (fragment instanceof TabFragmentDelegate) {
            ((TabFragmentDelegate) fragment).setParentTabsGlassInvalidationCallback(this::invalidateTabsGlass);
            if (miniPlayer != null) {
                applyMiniPlayerInsets((TabFragmentDelegate) fragment, fragment instanceof DialogsActivity);
            }
        }
        return fragment;
    }

    @Override
    public void onBecomeFullyVisible() {
        super.onBecomeFullyVisible();
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment instanceof TabFragmentDelegate) {
            ((TabFragmentDelegate) fragment).onParentBecomeFullyVisible();
        }
    }

    @Override
    protected boolean canScrollForward(MotionEvent ev) {
        return canScrollInternal(ev, true);
    }

    @Override
    protected boolean canScrollBackward(MotionEvent ev) {
        return canScrollInternal(ev, false);
    }

    private boolean canScrollInternal(MotionEvent ev, boolean forward) {
        if (NaConfig.INSTANCE.getHideBottomNavigationBar().Bool()) {
            return false;
        }
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment instanceof TabFragmentDelegate) {
            final TabFragmentDelegate delegate = (TabFragmentDelegate) fragment;
            return delegate.canParentTabsSlide(ev, forward);

        }

        return false;
    }


    /* * */

    private int navigationBarHeight;
    private int insetLeft;
    private int insetRight;

    @NonNull
    @Override
    protected WindowInsetsCompat onApplyWindowInsets(@NonNull View v, @NonNull WindowInsetsCompat insets) {
        final Insets systemInsets = AndroidUtilities.getDefaultWindowInsets(insets, false);

        insetLeft = systemInsets.left;
        insetRight = systemInsets.right;

        navigationBarHeight = systemInsets.bottom;
        final boolean isUpdateLayoutVisible = updateLayoutWrapper.isUpdateLayoutVisible();
        final int updateLayoutHeight = isUpdateLayoutVisible ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        updateLayoutWrapper.setPadding(0, 0, 0, navigationBarHeight);

        ViewGroup.MarginLayoutParams lp;
        {
            final int height = navigationBarHeight + updateLayoutHeight + (NaConfig.INSTANCE.getHideBottomNavigationBar().Bool() ? 0 : dp(MainTabsUiHelper.getTabsBottomOccupiedHeightDp()));
            lp = (ViewGroup.MarginLayoutParams) fadeView.getLayoutParams();
            if (lp.height != height) {
                lp.height = height;
                fadeView.setLayoutParams(lp);
            }
        }
        {
            int bottomMargin = isUpdateLayoutVisible ? (navigationBarHeight + updateLayoutHeight) : 0;
            if (tabletLayout) {
                bottomMargin = Math.max(bottomMargin, navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
            }
            lp = (ViewGroup.MarginLayoutParams) viewPager.getLayoutParams();
            if (lp.bottomMargin != bottomMargin || lp.leftMargin != systemInsets.left || lp.rightMargin != systemInsets.right) {
                lp.leftMargin = systemInsets.left;
                lp.rightMargin = systemInsets.right;
                lp.bottomMargin = bottomMargin;
                viewPager.setLayoutParams(lp);
            }
        }

        // В M3 системный отступ
        // уходит внутрь панели, а обёртка его не держит
        MainTabsUiHelper.applyTabsBottomInset(tabsView, tabsViewWrapper, navigationBarHeight, systemInsets.left, systemInsets.right);

        final WindowInsetsCompat consumed = isUpdateLayoutVisible ?
            insets.inset(0, 0, 0, navigationBarHeight) : insets;

        checkUi_tabsPosition();
        checkUi_fadeView();

        return super.onApplyWindowInsets(v, consumed);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.notificationsCountUpdated || id == NotificationCenter.updateInterfaces) {
            checkUnreadCount(fragmentView != null && fragmentView.isAttachedToWindow());
        } else if (id == NotificationCenter.appUpdateLoading) {
            if (updateLayout != null) {
                updateLayout.updateFileProgress(null);
                updateLayout.updateAppUpdateViews(currentAccount, true);
            }
        } else if (id == NotificationCenter.fileLoaded) {
            String path = (String) args[0];
            if (SharedConfig.isAppUpdateAvailable()) {
                String name = FileLoader.getAttachFileName(SharedConfig.pendingAppUpdate.document);
                if (name.equals(path) && updateLayout != null) {
                    updateLayout.updateAppUpdateViews(currentAccount, true);
                }
            }
        } else if (id == NotificationCenter.fileLoadFailed) {
            String path = (String) args[0];
            if (SharedConfig.isAppUpdateAvailable()) {
                String name = FileLoader.getAttachFileName(SharedConfig.pendingAppUpdate.document);
                if (name.equals(path) && updateLayout != null) {
                    updateLayout.updateAppUpdateViews(currentAccount, true);
                }
            }
        } else if (id == NotificationCenter.fileLoadProgressChanged) {
            if (updateLayout != null) {
                updateLayout.updateFileProgress(args);
            }
        } else if (id == NotificationCenter.appUpdateAvailable) {
            if (updateLayout != null && LaunchActivity.instance != null) {
                updateLayout.updateAppUpdateViews(currentAccount, LaunchActivity.instance.getMainFragmentsStackSize() == 1);
            }
        } else if (id == NotificationCenter.needSetDayNightTheme) {
            clearAllHiddenFragments();
        } else if (id == NotificationCenter.callTabsVisibleToggled) {
            if (iosTabs != null) {
                rebuildIosTabs();
                return;
            }
            final boolean callTabsVisible = MainTabsHelper.isCallsTabShown(currentAccount);
            checkUi_callTabVisible(callTabsVisible, true);
            if (viewPager != null && viewPager.getCurrentPosition() == getPositionCallsOrSettings()) {
                viewPager.scrollToPosition(getPositionChats());
                selectTab(getPositionChats(), true);
                dropCallsFragmentAfterPageScroll = true;
            } else if (getPositionCallsOrSettings() >= 0) {
                dropFragmentAtPosition(getPositionCallsOrSettings());
            }
        } else if (id == NotificationCenter.mainUserInfoChanged) {
            if (tabs != null && tabs[INDEX_PROFILE] != null) {
                tabs[INDEX_PROFILE].updateUserAvatar(currentAccount);
            }
        } else if (id == NotificationCenter.feedTabVisibleToggled
                || id == NotificationCenter.appConfigUpdated
                || id == NotificationCenter.currentUserPremiumStatusChanged) {
            checkNewsTabVisibility();
        } else if (id == NotificationCenter.contactsPermissionBadgeCheck) {
            checkContactsTabBadge();
        }
    }

    private NotificationCenter.ObserversGroup observersGroup;

    @Override
    public boolean onFragmentCreate() {
        observersGroup = NotificationCenter.getInstance(currentAccount)
            .createObserversGroup(this)
            .add(NotificationCenter.fileLoaded)
            .add(NotificationCenter.fileLoadProgressChanged)
            .add(NotificationCenter.fileLoadFailed)
            .addGlobal(NotificationCenter.notificationsCountUpdated)
            .add(NotificationCenter.updateInterfaces)
            .add(NotificationCenter.callTabsVisibleToggled)
            .add(NotificationCenter.feedTabVisibleToggled)
            .add(NotificationCenter.appConfigUpdated)
            .add(NotificationCenter.currentUserPremiumStatusChanged)
            .add(NotificationCenter.mainUserInfoChanged)
            .add(NotificationCenter.contactsPermissionBadgeCheck)
            .addGlobal(NotificationCenter.appUpdateAvailable)
            .addGlobal(NotificationCenter.appUpdateLoading)
            .addGlobal(NotificationCenter.needSetDayNightTheme);

        LiteMode.addGlassPowerSaverListener(iosGlassPowerSaverListener);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        LiteMode.removeGlassPowerSaverListener(iosGlassPowerSaverListener);
        Bulletin.removeDelegate(this);
        Bulletin.removeDelegate(contentView);

        if (observersGroup != null) {
            observersGroup.removeAllObservers();
            observersGroup = null;
        }

        super.onFragmentDestroy();
    }

    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        if (id == ANIMATOR_ID_TABS_VISIBLE) {
            checkUi_tabsPosition();
            checkUi_fadeView();
        }
    }

    private void checkUi_fadeView() {
        if (viewPager == null || fadeView == null || NaConfig.INSTANCE.getHideBottomNavigationBar().Bool()) {
            return;
        }

        final float animatedPosition = viewPager.getPositionAnimated();
        final float isProfile = 1f - MathUtils.clamp(Math.abs(getPositionProfile() - animatedPosition), 0, 1);
        final float hide = 1f - AndroidUtilities.getNavigationBarThirdButtonsFactor(0, 1f, navigationBarHeight);
        float alpha = (1f - isProfile * hide) * animatorTabsVisible.getFloatValue();
        if (tabletLayout || app.freezgram.IosLiquidGlassNavigation.isEnabled()) {
            alpha = 0.0f;
        }

        fadeView.setAlpha(alpha);
        fadeView.setTranslationY(isProfile * dp(48));
        fadeView.setVisibility(alpha > 0 ? View.VISIBLE : View.GONE);
    }

    private void checkUi_miniPlayer() {
        if (miniPlayer == null || updateLayoutWrapper == null) {
            return;
        }
        final boolean hidden = NaConfig.INSTANCE.getHideBottomNavigationBar().Bool();
        final int updateLayoutHeight = updateLayoutWrapper.isUpdateLayoutVisible() ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        final int tabsHeight = hidden ? 0 : dp(MainTabsUiHelper.getTabsBottomOccupiedHeightDp());
        final int gap = hidden || MainTabsUiHelper.isMaterial3NavigationBar() ? dp(12) : dp(4);
        final float factor = hidden ? 1f : animatorTabsVisible.getFloatValue();
        miniPlayer.setHostPosition(-(navigationBarHeight + updateLayoutHeight + tabsHeight + gap - dp(12)), factor);
        updateMiniPlayerTopAnchor();
        onMiniPlayerOffsetChanged();
    }

    private final ViewTreeObserver.OnPreDrawListener miniPlayerAnchorListener = () -> {
        updateMiniPlayerTopAnchor();
        return true;
    };

    private void updateMiniPlayerTopAnchor() {
        if (miniPlayer == null || viewPager == null) {
            return;
        }
        final FragmentState state = fragmentsArr.get(getPositionChats());
        final BaseFragment chats = state != null ? state.fragment : null;
        final View view = chats != null ? chats.getFragmentView() : null;
        final View page = view != null && view.getParent() instanceof View ? (View) view.getParent() : null;
        float shift = 0f;
        float zone = 0f;
        if (page != null && page.getParent() == viewPager && page.getVisibility() == View.VISIBLE && viewPager.getMeasuredWidth() > 0) {
            shift = page.getTranslationX();
            zone = MathUtils.clamp(1f - Math.abs(shift) / viewPager.getMeasuredWidth(), 0f, 1f);
        }
        float anchor = -1;
        float visibility = 1f;
        if (chats instanceof TabFragmentDelegate) {
            anchor = ((TabFragmentDelegate) chats).getMiniPlayerTopAnchor();
            visibility = ((TabFragmentDelegate) chats).getMiniPlayerTopVisibility();
        }
        if (anchor < 0) {
            anchor = AndroidUtilities.statusBarHeight + ActionBar.getCurrentActionBarHeight();
        }
        miniPlayer.setTopState(anchor, zone, shift, visibility);
    }

    private void applyMiniPlayerInsets(TabFragmentDelegate delegate, boolean chats) {
        delegate.setMiniPlayerInset(miniPlayer.getVisibleOffset(chats), miniPlayer.getTargetOffset(chats));
        delegate.setMiniPlayerTopPadding(miniPlayer.getTargetTopOffset(chats));
    }

    private void onMiniPlayerOffsetChanged() {
        if (miniPlayer == null) {
            return;
        }
        for (int a = 0, N = fragmentsArr.size(); a < N; a++) {
            final BaseFragment fragment = fragmentsArr.valueAt(a).fragment;
            if (fragment instanceof TabFragmentDelegate) {
                applyMiniPlayerInsets((TabFragmentDelegate) fragment, fragment instanceof DialogsActivity);
            }
        }
    }

    private void checkUi_tabsPosition() {
        checkUi_miniPlayer();
        if (tabsView == null) return;
        if (NaConfig.INSTANCE.getHideBottomNavigationBar().Bool()) {
            tabsView.setVisibility(View.GONE);
            return;
        }
        final boolean isUpdateLayoutVisible = updateLayoutWrapper.isUpdateLayoutVisible();
        final int updateLayoutHeight = isUpdateLayoutVisible ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        final int normalY = -(updateLayoutHeight);
        final int hiddenY = normalY + dp(MainTabsHelper.isMainTabsHideTitleStyle() ? 30 : 40);

        final float factor = animatorTabsVisible.getFloatValue();
        final float scale = lerp(0.85f, 1f, factor);

        tabsViewWrapper.setTranslationY(lerp(hiddenY, normalY, factor));
        tabsView.setClickable(factor > 1);
        tabsView.setEnabled(factor > 1);
        tabsView.setAlpha(factor);
        tabsView.setVisibility(factor > 0 ? View.VISIBLE : View.GONE);
    }

    private void checkUi_callTabVisible(boolean callTabsVisible, boolean animated) {
        if (tabsView != null) {
            tabsView.setViewVisible(tabs[INDEX_SETTINGS], iosTabs != null || !callTabsVisible, animated);
            tabsView.setViewVisible(tabs[INDEX_CALLS], callTabsVisible, animated);
            tabsView.setViewVisible(tabs[INDEX_PROFILE], !MainTabsHelper.isProfileTabHidden(), animated);
        }
    }

    private void checkUi_contactsOrNewsTabVisible(boolean animated) {
        if (tabsView != null) {
            final boolean newsTabVisible = isNewsTabEnabled();
            tabsView.setViewVisible(tabs[INDEX_NEWS], newsTabVisible, animated);
            tabsView.setViewVisible(tabs[INDEX_CONTACTS], !newsTabVisible && !MainTabsHelper.isContactsTabHidden(), animated);
        }
    }

    private void checkNewsTabVisibility() {
        final boolean shown = isNewsTabEnabled();
        if (shown == lastNewsTabShown) return;
        lastNewsTabShown = shown;
        if (iosTabs != null) {
            rebuildIosTabs();
            return;
        }
        checkUi_contactsOrNewsTabVisible(true);
        if (tabsView != null) {
            final ViewGroup.LayoutParams params = tabsView.getLayoutParams();
            params.width = MainTabsUiHelper.getTabsViewWidth();
            tabsView.setLayoutParams(params);
        }
        if (viewPager == null) return;
        clearAllHiddenFragments();
        for (int position = 1; position < TABS_COUNT; position++) {
            dropFragmentAtPosition(position);
        }
        final int position = getPositionChats();
        viewPager.currentPosition = position;
        viewPager.rebuild(false);
        selectTab(position, false);
    }

    private void rebuildContactsSlot() {
        if (iosTabs != null) {
            rebuildIosTabs();
            return;
        }
        checkUi_contactsOrNewsTabVisible(true);
        checkUnreadCount(false);
        if (viewPager == null) {
            return;
        }
        int currentPosition = viewPager.getCurrentPosition();
        if (MainTabsHelper.isContactsTabHidden()) {
            final int contactsPosition = getPositionContacts();
            if (isNewsTabEnabled()) {
                if (currentPosition >= contactsPosition) {
                    currentPosition++;
                }
            } else if (currentPosition == contactsPosition) {
                currentPosition = getPositionChats();
            } else if (currentPosition > contactsPosition) {
                currentPosition--;
            }
        }
        clearAllHiddenFragments();
        for (int position = 0; position < getTabsCount() + 1; position++) {
            dropFragmentAtPosition(position);
        }
        viewPager.currentPosition = currentPosition;
        viewPager.rebuild(false);
        selectTab(currentPosition, false);
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        ArrayList<ThemeDescription> themeDescriptions = super.getThemeDescriptions();

        ThemeDescription.ThemeDescriptionDelegate cellDelegate = this::blur3_updateColors;

        return themeDescriptions;
    }

    /* * */

    public void setTabsVisibleByTab(boolean visible) {
        animatorTabsVisible.setValue(visible, true);
    }

    private class MainTabsActivityControllerImpl implements MainTabsActivityController {
        @Override
        public void setTabsVisible(boolean visible) {
            setTabsVisibleByTab(visible);
        }
    }


    /* Slide */

    @Override
    public boolean canBeginSlide() {
        final BaseFragment fragment = getCurrentVisibleFragment();
        return fragment != null && fragment.canBeginSlide();
    }

    @Override
    public void onBeginSlide() {
        super.onBeginSlide();
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.onBeginSlide();
        }
    }

    @Override
    public void onSlideProgress(boolean isOpen, float progress) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.onSlideProgress(isOpen, progress);
        }
    }

    @Override
    public Animator getCustomSlideTransition(boolean topFragment, boolean backAnimation, float distanceToMove) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        return fragment != null ? fragment.getCustomSlideTransition(topFragment, backAnimation, distanceToMove) : null;
    }

    @Override
    public void prepareFragmentToSlide(boolean topFragment, boolean beginSlide) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.prepareFragmentToSlide(topFragment, beginSlide);
        }
    }


    private HintView2 accountSwitchHint;
    private boolean accountSwitchHintShown;

    private void showAccountChangeHint() {
        if (accountSwitchHintShown || NaConfig.INSTANCE.getHideBottomNavigationBar().Bool()) return;

        if (accountSwitchHint == null && HintsController.Hint.AccountSwitchHint.show()) {
            AndroidUtilities.runOnUIThread(() -> {
                if (getContext() == null || tabs == null) return;

                final View v = getAccountTab();
                final float translate = (contentView.getWidth() - ((tabsView.getX() + v.getX()) + v.getWidth()) + v.getWidth() / 2f) / AndroidUtilities.density;

                accountSwitchHint = new HintView2(getContext(), HintView2.DIRECTION_BOTTOM);
                accountSwitchHint.setTranslationY(-navigationBarHeight + dp(4));
                accountSwitchHint.setPadding(dp(7.33f), 0, dp(7.33f), 0);
                accountSwitchHint.setMultilineText(false);
                accountSwitchHint.setCloseButton(true);
                accountSwitchHint.setText(getString(R.string.SwitchAccountHint));
                accountSwitchHint.setJoint(1, -translate + 7.33f);
                contentView.addView(accountSwitchHint, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 100, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL, 0, 0, 0, DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
                accountSwitchHint.setOnHiddenListener(() -> AndroidUtilities.removeFromParent(accountSwitchHint));
                accountSwitchHint.setDuration(8000);
                accountSwitchHint.show();

                HintsController.Hint.AccountSwitchHint.increment();
            }, 1500);
        }

        accountSwitchHintShown = true;
    }


    /* * */

    private final @NonNull GlassSourceColor iBlur3SourceColor;
    private final @Nullable GlassSourceRenderNode iBlur3SourceTabGlass;
    private final @Nullable GlassSourceRenderNode iBlur3SourceTabFrosted;
    private final @Nullable GlassSourceRenderNode iBlur3SourceTabFreezgram;
    private int freezgramTabBlur = -1;
    private boolean freezgramTabEnhanceColors;

    /** The one the tabs draw now; null with the blur off, they are on the color then. */
    @Nullable
    private GlassSourceRenderNode getActiveTabSource() {
        final GlassSettings settings = GlassEngine.getCurrentGlassSettings();
        if (!settings.isBlurEnabled) {
            return null;
        }
        if (MainTabsUiHelper.isIosNavigationBar()) {
            return app.freezgram.IosLiquidGlassNavigation.isEnabled() ? iBlur3SourceTabFreezgram : iBlur3SourceTabFrosted;
        }
        final boolean liquid = settings.isLiquidGlassEnabled && Build.VERSION.SDK_INT >= 33;
        return liquid ? iBlur3SourceTabGlass : iBlur3SourceTabFrosted;
    }

    private final RectF fragmentPosition = new RectF();

    private void invalidateTabsGlass() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || iBlur3SourceTabGlass == null) {
            return;
        }
        iBlur3SourceTabGlass.invalidateDisplayListForDrawables();
        iBlur3SourceTabFrosted.invalidateDisplayListForDrawables();
        iBlur3SourceTabFreezgram.invalidateDisplayListForDrawables();
        blur3_invalidateBlur();
        if (tabsView != null) {
            tabsView.invalidate();
        }
        if (tabsViewWrapper != null) {
            tabsViewWrapper.invalidate();
        }
    }

    private final RectF tabsCapturePosition = new RectF();
    private boolean tabsCaptureAttached;
    private final Runnable onFragmentGlassCaptured = this::blur3_onFragmentGlassCaptured;

    private void blur3_onFragmentGlassCaptured() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && iBlur3SourceTabGlass != null) {
            iBlur3SourceTabGlass.invalidateRenderer();
            iBlur3SourceTabFrosted.invalidateRenderer();
            iBlur3SourceTabFreezgram.invalidateRenderer();
            blur3_invalidateBlur();
        }
    }

    /** The tabs go to the capture of the page under them: the full width, the place of the shown tabs whatever they do. */
    private void blur3_updateFragmentsGlass() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || iBlur3SourceTabGlass == null || contentView == null) {
            return;
        }
        if (getActiveTabSource() == null) {
            if (tabsCaptureAttached) {
                tabsCaptureAttached = false;
                for (int i = 0; i < fragmentsArr.size(); i++) {
                    final BaseFragment fragment = fragmentsArr.valueAt(i).fragment;
                    if (fragment instanceof TabFragmentDelegate) fragment.setParentGlass(null, null);
                }
            }
            return;
        }
        tabsCaptureAttached = true;

        final int updateLayoutHeight = updateLayoutWrapper != null && updateLayoutWrapper.isUpdateLayoutVisible() ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        MainTabsUiHelper.setBlurBounds(tabsCapturePosition, contentView, navigationBarHeight + updateLayoutHeight);
        final int bottom = (int) tabsCapturePosition.bottom;
        final int top = (int) tabsCapturePosition.top;

        for (int a = 0, N = fragmentsArr.size(); a < N; a++) {
            final BaseFragment fragment = fragmentsArr.valueAt(a).fragment;
            final View view = fragment.fragmentView;
            if (view == null || view.getWidth() <= 0 || !(fragment instanceof TabFragmentDelegate)) {
                continue;
            }
            if (top >= view.getHeight()) {
                fragment.setParentGlass(null, null);
            } else {
                tabsCapturePosition.set(0, top - dp(1), view.getWidth(), bottom + dp(1));
                fragment.setParentGlass(tabsCapturePosition, onFragmentGlassCaptured);
            }
        }
    }

    private void blur3_invalidateBlur() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || iBlur3SourceTabGlass == null || fragmentView == null) {
            return;
        }

        final int width = fragmentView.getMeasuredWidth();
        final int height = fragmentView.getMeasuredHeight();

        blur3_updateFragmentsGlass();
        final GlassSourceRenderNode source = getActiveTabSource();
        if (source != null) {
            if (source == iBlur3SourceTabFreezgram) {
                final int blur = app.freezgram.LiquidGlassStyle.blurRadiusDp();
                final boolean enhanceColors = app.freezgram.LiquidGlassStyle.enhanceColors();
                if (freezgramTabBlur != blur || freezgramTabEnhanceColors != enhanceColors) {
                    freezgramTabBlur = blur;
                    freezgramTabEnhanceColors = enhanceColors;
                    app.freezgram.LiquidGlassStyle.applyBackdropBlur(source);
                }
            }
            source.setSize(width, height);
            source.updateDisplayListIfNeeded();
        }
    }

    private int lastIosNavigationSolidColor;

    private int getIosNavigationSolidColor() {
        // The highlight changes on tap. The pager's current fragment changes only after the slide.
        final FragmentState state = fragmentsArr.get(selectedNavigationPosition);
        final BaseFragment fragment = state == null ? null : state.fragment;
        return fragment instanceof ProfileActivity profile ? profile.getIosNavigationSolidColor()
                : getThemedColor(Theme.key_windowBackgroundWhite);
    }

    private void updateIosNavigationSolidColor() {
        if (tabsViewBackground != null && AppearanceConfig.iosMode() && !app.freezgram.IosLiquidGlassNavigation.isEnabled()) {
            final int color = getIosNavigationSolidColor();
            if (lastIosNavigationSolidColor != color) {
                lastIosNavigationSolidColor = color;
                tabsViewBackground.updateColors();
            }
        }
    }

    private void blur3_updateFadeColors() {
        iBlur3SourceColor.setColor(getEstBackgroundColor());
        if (fadeView != null) {
            fadeView.invalidate();
        }
    }

    private void blur3_updateColors() {
        blur3_updateFadeColors();
        updateIosNavigationSolidColor();
        if (tabsViewBackground != null) {
            app.freezgram.IosLiquidGlassNavigation.refresh(tabsViewBackground);
            tabsViewBackground.updateColors();
        }
        blur3_invalidateBlur();
        if (fadeView != null) {
            fadeView.invalidate();
        }
        if (tabsView != null) {
            tabsView.invalidate();
        }
        if (tabs != null) {
            for (GlassTabView tabView : tabs) {
                tabView.updateColorsLottie();
            }
        }
    }

    @Override
    public EdgeToEdgeSupportMode getEdgeToEdgeSupportMode() {
        return EdgeToEdgeSupportMode.FULL;
    }

    private boolean processLongClick(View button, int index) {
        tabsView.cancelIosTabDragStart();
        if (index == INDEX_PROFILE) {
            openAccountSelector(button);
            return true;
        }
        if (index == INDEX_CONTACTS) {
            return openContactsSelector(button);
        }
        if (index == INDEX_NEWS) {
            return openNewsSelector(button);
        }
        if (index == INDEX_CALLS) {
            return openCallsSelector(button);
        }
        if (index == INDEX_SETTINGS) {
            ItemOptions o = ItemOptions.makeOptions(this, button);
            if (iosTabs != null) {
                addAccountSelectorItems(o, button);
                if (o.getItemsCount() > 0) o.addGap();
                HintsController.Hint.AccountSwitchHint.doNotShowAgain();
            }
            if (AppearanceConfig.hideNewsTab() && getMessagesController().newsFeedAvailable()) {
                o.add(R.drawable.tabs_news_24, getString(R.string.FreezgramShowNewsTab), () -> {
                    AppearanceConfig.hideNewsTab.setConfigBool(false);
                    NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.feedTabVisibleToggled);
                });
                o.addGap();
            }
            if (NekoConfig.showGhostInDrawer.Bool()) {
                final String msg = NekoConfig.isGhostModeActive()
                    ? getString(R.string.DisableGhostMode)
                    : getString(R.string.EnableGhostMode);
                o.add(R.drawable.ayu_ghost, msg, () -> presentFragment(new GhostModeActivity()), () -> {
                    final String toggleMsg = NekoConfig.isGhostModeActive()
                        ? getString(R.string.GhostModeDisabled)
                        : getString(R.string.GhostModeEnabled);
                    NekoConfig.toggleGhostMode();
                    BulletinFactory.of(contentView, resourceProvider).createSuccessBulletin(toggleMsg).show();
                    NotificationCenter.getInstance(UserConfig.selectedAccount).postNotificationName(NotificationCenter.mainUserInfoChanged);
                });
                o.addGap();
            }
            o.add(R.drawable.web_browser, getString(R.string.InappBrowser), () -> presentFragment(new WebBrowserSettings(null)), () -> BrowserUtils.openBrowserHome(currentAccount, null, true));
            o.addGap();
            o.add(R.drawable.msg_retry_solar, getString(R.string.RestartApp), () ->
                AppRestartHelper.triggerRebirth(
                    ApplicationLoader.applicationContext,
                    new Intent(ApplicationLoader.applicationContext, LaunchActivity.class)
                )
            );
            setupPopupMenuStyle(o);
            o.show();
            return true;
        }
        if (index != INDEX_CHATS) {
            return false;
        }
        if (openFoldersSelector(button)) {
            return true;
        }

        ItemOptions o = ItemOptions.makeOptions(this, button);
        addChatsMenuItems(o, button);
        setupPopupMenuStyle(o);
        o.show();
        return true;
    }

    private void addChatsMenuItems(ItemOptions o, View button) {
        o.add(R.drawable.menu_recent, getString(R.string.RecentChats), () -> {
            o.dismiss();
            BackButtonMenuRecent.show(currentAccount, this, button);
        });
        o.addGap();
        o.add(R.drawable.msg_archive, getString(R.string.ArchivedChats), () -> {
            Bundle args = new Bundle();
            args.putInt("folderId", 1);
            presentFragment(new DialogsActivity(args));
        });
        o.add(R.drawable.msg_saved, getString(R.string.SavedMessages), () -> {
            Bundle args = new Bundle();
            args.putLong("user_id", UserConfig.getInstance(currentAccount).getClientUserId());
            presentFragment(new ChatActivity(args));
        });
        if (NaConfig.INSTANCE.getShowAddToBookmark().Bool()) {
            o.add(R.drawable.msg_fave, getString(R.string.BookmarksManager), () -> presentFragment(new BookmarkManagerActivity()));
        }
    }

    private void setupPopupMenuStyle(ItemOptions options) {
        options.setBlur(true);
        options.translate(0, -dp(4));
        final android.graphics.drawable.Drawable bg = MainTabsUiHelper.createMainTabsScrimBackground(resourceProvider, false);
        options.setScrimViewBackground(bg);
    }

    @Override
    public void onThemeColorsChanged() {
        try {
            super.onThemeColorsChanged();
            blur3_updateColors();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** theme editor: colors this page shows (former ThemeDescription keys) */
    @Override
    public void addThemeColorKeys(HashSet<Integer> keys) {
        super.addThemeColorKeys(keys);
        keys.add(Theme.key_dialogBackground);
        keys.add(Theme.key_windowBackgroundWhite);
    }
}
