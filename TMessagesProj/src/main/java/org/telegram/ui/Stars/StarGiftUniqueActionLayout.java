package org.telegram.ui.Stars;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatPluralStringComma;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.Stars.StarsController.findAttribute;
import static org.telegram.ui.Stars.StarsIntroActivity.setGiftImage;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.MotionEvent;
import android.view.View;

import org.telegram.messenger.SharedConfig;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.Messages.ActionCardLayout;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ButtonBounce;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.Text;
import org.telegram.ui.Gifts.GiftMessageDrawable;
import org.telegram.ui.Gifts.GiftSheet;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;

import me.vkryl.android.animator.FactorAnimator;

public class StarGiftUniqueActionLayout implements ActionCardLayout {

    private final int currentAccount;
    private final View view;
    private final Theme.ResourcesProvider resourcesProvider;
    public final ImageReceiver imageReceiver;
    private final AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable emoji;

    private boolean glassBackground;
    public void setGlassBackground(boolean enabled) { glassBackground = enabled; }
    public boolean hasColoredBackdrop() { return backdrop != null; }

    private final Paint glassHighlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF glassEdgeRect = new RectF();
    private final Paint glassEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float glassHighlightHeight = -1;

    private final app.freezgram.GiftGlassStyle.SoftCard softGiftBackground = new app.freezgram.GiftGlassStyle.SoftCard();
    private int artworkSize() {
        final int base = dp(app.exteraless.appearance.AppearanceConfig.iosMode() ? 124 : 110);
        if (chatWidth <= 0) {
            return base;
        }
        return Math.min(Math.round(base * SharedConfig.chatGiftSizeScale()), Math.round(width * .65f));
    }

    private int artworkTop() {
        return app.exteraless.appearance.AppearanceConfig.iosMode() ? 14 : 10;
    }

    public float cardRadius() {
        return dp(app.exteraless.appearance.AppearanceConfig.iosMode() ? 23 : 14);
    }

    private void drawGiftBackground(Canvas canvas) {
        if (glassBackground && app.freezgram.GiftGlassStyle.style() == app.freezgram.GiftGlassStyle.SOFT) {
            if (hasColoredBackdrop()) canvas.drawPaint(backgroundPaint);
            softGiftBackground.draw(canvas, backgroundRect, cardRadius(), resourcesProvider, 1f, hasColoredBackdrop());
            return;
        }
        // Collectible backdrops are part of the gift: never replace them with wallpaper.
        if (!glassBackground || hasColoredBackdrop()) {
            if (!glassBackground && app.freezgram.GiftGlassStyle.style() == app.freezgram.GiftGlassStyle.ORDINARY
                    && app.freezgram.GiftGlassStyle.customOrdinary()) {
                app.freezgram.GiftGlassStyle.drawOrdinary(canvas, backgroundRect, cardRadius(), backgroundPaint, null);
            } else canvas.drawPaint(backgroundPaint);
        }
        if (!glassBackground || !hasColoredBackdrop()) return;
        if (glassHighlightHeight != backgroundRect.height()) {
            glassHighlightHeight = backgroundRect.height();
            glassHighlightPaint.setShader(new LinearGradient(0, 0, 0, glassHighlightHeight,
                    new int[] { 0x30FFFFFF, 0x00FFFFFF, 0x12000000 },
                    new float[] { 0, .38f, 1 }, Shader.TileMode.CLAMP));
        }
        glassHighlightPaint.setAlpha((int) (255 * app.exteraless.appearance.AppearanceConfig.giftGlassIntensity() / 100f));
        glassHighlightPaint.setStyle(Paint.Style.FILL);
        canvas.drawPaint(glassHighlightPaint);
        glassEdgeRect.set(backgroundRect);
        glassEdgeRect.inset(dp(.5f), dp(.5f));
        glassEdgePaint.setStyle(Paint.Style.STROKE);
        glassEdgePaint.setStrokeWidth(dp(1));
        glassEdgePaint.setColor(0x60FFFFFF);
        glassEdgePaint.setAlpha((int) (96 * app.exteraless.appearance.AppearanceConfig.giftGlassIntensity() / 100f));
        final float radius = cardRadius() - dp(.5f);
        canvas.drawRoundRect(glassEdgeRect, radius, radius, glassEdgePaint);
    }

    private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int gradientRadius;
    private RadialGradient gradient;
    private final Matrix matrix = new Matrix();

    private final GiftSheet.RibbonDrawable ribbon;

    private TLGen_StarGiftAttribute_starGiftAttributeBackdrop backdrop;
    private TLGen_StarGiftAttribute_starGiftAttributePattern pattern;
    private TLGen_StarGiftAttribute_starGiftAttributeModel model;

    private final RectF backgroundRect = new RectF();
    private final Path backgroundPath = new Path();

    public boolean repost;

    private float titleY;
    private Text title;

    private float subtitleY;
    private Text subtitle;

    private float nameWidth, valueWidth;
    private final ArrayList<Row> table = new ArrayList<>();

    private float messageY;
    private final GiftMessageDrawable messageDrawable = new GiftMessageDrawable();
    private boolean hasGiftMessage;

    private float buttonY, buttonHeight;
    private Text buttonText;
    private final RectF buttonRect = new RectF();
    private final Path buttonPath = new Path();
    private final Paint buttonBackgroundPaint = new Paint();
    private final StarsReactionsSheet.Particles buttonParticles = new StarsReactionsSheet.Particles(StarsReactionsSheet.Particles.TYPE_RADIAL, 25);
    private final ButtonBounce buttonBounce;

    private final ButtonBounce bounce;
    private final ButtonBounce messageBounce;
    private final RectF messageRect = new RectF();

    private boolean burned;
    private int ribbonColorGeneration;
    private boolean widthExpanded;
    private int chatWidth;
    private int artworkRequestSize;

    public boolean setChatWidth(int width) {
        if (chatWidth == width) {
            return false;
        }
        chatWidth = width;
        return true;
    }

    private int chatCardWidth(int desiredWidth) {
        return Math.min(desiredWidth, Math.round(chatWidth * .78f));
    }

    private static final class Row {
        public final float y;
        public final Text name, value;
        public Row(float y, CharSequence name, CharSequence value) {
            this.name = new Text(name, 12 + SharedConfig.chatFontSizeDelta());
            this.value = new Text(value, 12 + SharedConfig.chatFontSizeDelta(), AndroidUtilities.bold());
            this.y = y + getHeight() / 2.0f;
        }
        public float getHeight() {
            return Math.max(name.getHeight(), value.getHeight());
        }
    }

    public StarGiftUniqueActionLayout(int currentAccount, View view, Theme.ResourcesProvider resourcesProvider) {
        this.currentAccount = currentAccount;
        this.view = view;
        this.resourcesProvider = resourcesProvider;

        ribbon = new GiftSheet.RibbonDrawable(view, 1.0f);
        buttonBounce = new ButtonBounce(view);
        bounce = new ButtonBounce(view);
        messageBounce = new ButtonBounce(view);
        imageReceiver = new ImageReceiver(view);
        emoji = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(view, dp(28));
        messageDrawable.setParentView(view);
    }

    public GiftMessageDrawable getMessageDrawable() {
        return messageDrawable;
    }

    int width, height;
    TLGen_MessageAction_messageActionStarGiftUnique action;
    MessageObject currentMessageObject;

    public void set(MessageObject messageObject, boolean animated) {
        widthExpanded = false;
        currentMessageObject = messageObject;

        TLGen_MessageAction_messageActionStarGiftUnique action = null;
        if (messageObject != null && messageObject.messageOwner != null && messageObject.messageOwner.action instanceof TLGen_MessageAction_messageActionStarGiftUnique) {
            action = ((TLGen_MessageAction_messageActionStarGiftUnique) messageObject.messageOwner.action);
        }

        if (action == null || action.refunded || !(action.gift instanceof TL_stars.TL_starGiftUnique)) {
            action = null;
        }
        if (attached && action != null && this.action == null) {
            imageReceiver.onAttachedToWindow();
            emoji.attach();
            messageDrawable.attach();
        }
        this.action = action;
        this.repost = messageObject != null && messageObject.isRepostPreview;
        if (action == null) {
            return;
        }

        final TL_stars.TL_starGiftUnique gift = (TL_stars.TL_starGiftUnique) action.gift;
        backdrop = findAttribute(gift.attributes, TLGen_StarGiftAttribute_starGiftAttributeBackdrop.class);
        pattern = findAttribute(gift.attributes, TLGen_StarGiftAttribute_starGiftAttributePattern.class);
        TLGen_StarGiftAttribute_starGiftAttributeModel prevModel = model;
        model = findAttribute(gift.attributes, TLGen_StarGiftAttribute_starGiftAttributeModel.class);

        backgroundPaint.setShader(gradient = null);
        if (pattern != null) {
            emoji.set(pattern.document, animated);
        } else {
            emoji.set((Drawable) null, animated);
        }
        if (burned = gift.burned) {
            ribbon.setColor(Theme.getColor(Theme.key_text_RedBold, resourcesProvider));
            ribbonColorGeneration = ThemeBind.generation();
            ribbon.setText(11, getString(R.string.Gift2UniqueRibbonBurned), true);
        } else {
            ribbon.setBackdrop(backdrop, true, false);
            ribbon.setText(11, getString(R.string.Gift2UniqueRibbon), true);
        }

        if (repost) {
            width = dp(200);
        } else {
            width = Math.min((int) (AndroidUtilities.isTablet() ?
                    AndroidUtilities.getMinTabletSide() * 0.6f :
                    AndroidUtilities.displaySize.x * 0.62f - dp(34)), AndroidUtilities.displaySize.y - ActionBar.getCurrentActionBarHeight() - AndroidUtilities.statusBarHeight - dp(64));
            if (!AndroidUtilities.isTablet()) {
                width = (int) (width * 1.2f);
            }
            width -= dp(8);
        }

        if (chatWidth > 0) {
            width = chatCardWidth(Math.round(width * SharedConfig.chatGiftSizeScale()));
        }
        setInternal(messageObject, action, gift, animated);
        checkAnimatedWidth(animated);

        final int requestedSize = Math.max(110, (int) Math.ceil(artworkSize() / AndroidUtilities.density));
        if (model != null && (prevModel == null || prevModel.document.id != model.document.id || artworkRequestSize != requestedSize)) {
            if (repost) {
                imageReceiver.setAllowStartLottieAnimation(true);
                imageReceiver.setAllowStartAnimation(true);
                imageReceiver.setAutoRepeat(1);
            } else {
                imageReceiver.setAutoRepeatCount(0);
                imageReceiver.clearDecorators();
                imageReceiver.setAutoRepeat(0);
            }
            artworkRequestSize = requestedSize;
            setGiftImage(imageReceiver, model.document, requestedSize);
        }
    }

    private void setInternal(MessageObject messageObject, TLGen_MessageAction_messageActionStarGiftUnique action, TL_stars.TL_starGiftUnique gift, boolean animated) {
        final float w = width;
        // Reserve room for both columns and the gap between them.
        final float columnWidth = Math.max(dp(1), (w - dp(24)) / 2f);
        float h = 0;

        boolean out = messageObject.isOutOwner();
        long from_id = (!action.upgrade == out) ? UserConfig.getInstance(currentAccount).getClientUserId() : messageObject.getDialogId();
        if (action.from_id != null) {
            from_id = DialogObject.getPeerDialogId(action.from_id);
        }
        final String fromName = DialogObject.getShortName(from_id);

        h += dp(artworkTop());
        h += artworkSize();
        h += dp(9.33f);
        if (repost) {
            title = new Text(gift.title, 14 + SharedConfig.chatFontSizeDelta(), AndroidUtilities.bold());
        } else if (action.peer != null || UserObject.isService(messageObject.getDialogId())) {
            title = new Text(LocaleController.getString(R.string.Gift2UniqueTitle2), 14 + SharedConfig.chatFontSizeDelta(), AndroidUtilities.bold());
        } else if (messageObject.getDialogId() == UserConfig.getInstance(currentAccount).getClientUserId()) {
            if (gift.crafted) {
                title = new Text(LocaleController.getString(R.string.Gift2ActionCraftedTitle), 14 + SharedConfig.chatFontSizeDelta(), AndroidUtilities.bold());
            } else if (action.resale_amount != null) {
                title = new Text(LocaleController.getString(R.string.Gift2ActionPurchasedTitle), 14 + SharedConfig.chatFontSizeDelta(), AndroidUtilities.bold());
            } else {
                title = new Text(LocaleController.getString(R.string.Gift2ActionUpgradedTitle), 14 + SharedConfig.chatFontSizeDelta(), AndroidUtilities.bold());
            }
        } else {
            title = new Text(LocaleController.formatString(R.string.Gift2UniqueTitle, fromName), 14 + SharedConfig.chatFontSizeDelta(), AndroidUtilities.bold());
        }
        titleY = h + title.getHeight() / 2.0f;
        h += title.getHeight();
        h += dp(3);
        if (repost) {
            subtitle = new Text(formatPluralStringComma("Gift2CollectionNumber", gift.num), 12 + SharedConfig.chatFontSizeDelta(), AndroidUtilities.bold());
        } else {
            subtitle = new Text(gift.title + " #" + LocaleController.formatNumber(gift.num, ','), 12 + SharedConfig.chatFontSizeDelta());
        }
        subtitleY = h + subtitle.getHeight() / 2.0f;
        h += subtitle.getHeight();
        h += dp(repost ? 14 : 11);

        table.clear();
        nameWidth = 0.0f;
        valueWidth = 0.0f;

        if (action.message != null) {
            final TLRPC.TL_textWithEntities message = action.message;
            final TextPaint textPaint = messageDrawable.getTextPaint();
            textPaint.setTextSize(dp(12 + SharedConfig.chatFontSizeDelta()));

            CharSequence text = new SpannableStringBuilder(message.text);
            MessageObject.addEntitiesToText(text, message.entities, false, false, false, false);
            text = Emoji.replaceEmoji(text, textPaint.getFontMetricsInt(), false);
            final CharSequence textMessage = MessageObject.replaceAnimatedEmoji(text, message.entities, textPaint.getFontMetricsInt());

            final TLObject fromUser;
            if (action.name_hidden) {
                fromUser = null;
            } else if (action.from_id != null) {
                fromUser = MessagesController.getInstance(currentAccount)
                    .getUserOrChat(DialogObject.getPeerDialogId(action.from_id));
            } else {
                fromUser =MessagesController.getInstance(currentAccount)
                    .getUserOrChat(messageObject.getFromChatId());
            }

            hasGiftMessage = true;
            messageDrawable.setUser(fromUser);
            messageDrawable.setMessage(textMessage);

            final int messageMaxWidth = (int) w - dp(24);
            messageDrawable.measure(messageMaxWidth);

            if (!widthExpanded && messageDrawable.getLineCount() > 3) {
                widthExpanded = true;
                float expansion = Math.min(0.4f, (messageDrawable.getLineCount() - 3) * 0.1f);
                final int expandedWidth = (int) (width * (1.0f + expansion));
                final int fittedWidth = chatWidth > 0 ? chatCardWidth(expandedWidth) : expandedWidth;
                if (fittedWidth > width) {
                    width = fittedWidth;
                    setInternal(messageObject, action, gift, animated);
                    return;
                }
            }

            h += dp(4);
            messageY = h;
            h += messageDrawable.getMinimumHeight();
            h += dp(3);
        } else {
            hasGiftMessage = false;
            messageDrawable.setUser(null);
            messageDrawable.setMessage(null);
            if (model != null) {
                if (!table.isEmpty()) {
                    h += dp(6);
                }
                final Row row = new Row(h, getString(R.string.Gift2AttributeModel), model.name);
                table.add(row);
                row.name.ellipsize(columnWidth);
                nameWidth = Math.max(nameWidth, row.name.getCurrentWidth());
                row.value.ellipsize(columnWidth);
                valueWidth = Math.max(valueWidth, row.value.getCurrentWidth());
                h += row.getHeight();
            }
            if (backdrop != null) {
                if (!table.isEmpty()) {
                    h += dp(6);
                }
                final Row row = new Row(h, getString(R.string.Gift2AttributeBackdrop), backdrop.name);
                table.add(row);
                row.name.ellipsize(columnWidth);
                nameWidth = Math.max(nameWidth, row.name.getCurrentWidth());
                row.value.ellipsize(columnWidth);
                valueWidth = Math.max(valueWidth, row.value.getCurrentWidth());
                h += row.getHeight();
            }
            if (pattern != null) {
                if (!table.isEmpty()) {
                    h += dp(6);
                }
                final Row row = new Row(h, getString(R.string.Gift2AttributeSymbol), pattern.name);
                table.add(row);
                row.name.ellipsize(columnWidth);
                nameWidth = Math.max(nameWidth, row.name.getCurrentWidth());
                row.value.ellipsize(columnWidth);
                valueWidth = Math.max(valueWidth, row.value.getCurrentWidth());
                h += row.getHeight();
            }
        }

        h += dp(11.66f);
        if (!repost) {
            buttonY = h;
            buttonText = new Text(LocaleController.getString(R.string.Gift2UniqueView), 14 + SharedConfig.chatFontSizeDelta(), AndroidUtilities.bold());
            h += (buttonHeight = Math.max(dp(app.exteraless.appearance.AppearanceConfig.iosMode() ? 34 : 30), buttonText.getHeight() + dp(8)));
            h += dp(11);
        } else {
            h += dp(10);
        }
        this.height = (int) h;
    }

    public void set(TL_stars.TL_starGiftUnique gift, long fromId,
                    TLRPC.TL_textWithEntities message, String button, boolean animated) {
        widthExpanded = false;
        this.action = null;
        this.currentMessageObject = null;
        this.repost = false;

        if (gift == null) return;

        backdrop = findAttribute(gift.attributes, TLGen_StarGiftAttribute_starGiftAttributeBackdrop.class);
        pattern = findAttribute(gift.attributes, TLGen_StarGiftAttribute_starGiftAttributePattern.class);
        TLGen_StarGiftAttribute_starGiftAttributeModel prevModel = model;
        model = findAttribute(gift.attributes, TLGen_StarGiftAttribute_starGiftAttributeModel.class);

        backgroundPaint.setShader(gradient = null);
        if (pattern != null) {
            emoji.set(pattern.document, false);
        } else {
            emoji.set((Drawable) null, false);
        }
        if (model != null && (prevModel == null || prevModel.document.id != model.document.id)) {
            imageReceiver.setAutoRepeatCount(0);
            imageReceiver.clearDecorators();
            imageReceiver.setAutoRepeat(0);
            setGiftImage(imageReceiver, model.document, 110);
        }
        if (burned = gift.burned) {
            ribbon.setColor(Theme.getColor(Theme.key_text_RedBold, resourcesProvider));
            ribbonColorGeneration = ThemeBind.generation();
            ribbon.setText(11, getString(R.string.Gift2UniqueRibbonBurned), true);
        } else {
            ribbon.setBackdrop(backdrop, true, false);
            ribbon.setText(11, getString(R.string.Gift2UniqueRibbon), true);
        }

        if (attached) {
            imageReceiver.onAttachedToWindow();
            emoji.attach();
            messageDrawable.attach();
        }

        width = Math.min((int) (AndroidUtilities.isTablet() ? AndroidUtilities.getMinTabletSide() * 0.6f : AndroidUtilities.displaySize.x * 0.62f - dp(34)), AndroidUtilities.displaySize.y - ActionBar.getCurrentActionBarHeight() - AndroidUtilities.statusBarHeight - dp(64));
        if (!AndroidUtilities.isTablet()) {
            width = (int) (width * 1.2f);
        }
        width -= dp(8);

        setInternal2(gift, fromId, message, button);
        checkAnimatedWidth(animated);
    }

    private void setInternal2(TL_stars.TL_starGiftUnique gift, long fromId, TLRPC.TL_textWithEntities message, String button) {
        final float w = width;
        float h = 0;

        h += dp(artworkTop());
        h += artworkSize();
        h += dp(9.33f);

        final String fromName = DialogObject.getShortName(fromId);
        this.title = new Text(LocaleController.formatString(R.string.Gift2UniqueTitle, fromName), 14 + SharedConfig.chatFontSizeDelta(), AndroidUtilities.bold());
        titleY = h + this.title.getHeight() / 2.0f;
        h += this.title.getHeight();
        h += dp(3);

        subtitle = new Text(gift.title + " #" + LocaleController.formatNumber(gift.num, ','), 12 + SharedConfig.chatFontSizeDelta());
        subtitleY = h + subtitle.getHeight() / 2.0f;
        h += subtitle.getHeight();
        h += dp(11);

        table.clear();
        nameWidth = 0.0f;
        valueWidth = 0.0f;

        final TextPaint textPaint = messageDrawable.getTextPaint();
        textPaint.setTextSize(dp(12 + SharedConfig.chatFontSizeDelta()));
        final CharSequence textMessage;

        if (message != null && !TextUtils.isEmpty(message.text)) {
            CharSequence text = new SpannableStringBuilder(message.text);
            MessageObject.addEntitiesToText(text, message.entities, false, false, false, false);
            text = Emoji.replaceEmoji(text, textPaint.getFontMetricsInt(), false);
            textMessage = MessageObject.replaceAnimatedEmoji(text, message.entities, textPaint.getFontMetricsInt());
        } else {
            SpannableStringBuilder ssb = new SpannableStringBuilder(getString(R.string.GiftMessageHint));
            ssb.setSpan(new ForegroundColorSpan(0xA0FFFFFF), 0, ssb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            textMessage = ssb;
        }

        TLObject fromUser = fromId != 0 ? MessagesController.getInstance(currentAccount).getUserOrChat(fromId) : null;
        hasGiftMessage = true;
        messageDrawable.setUser(fromUser);
        messageDrawable.setMessage(textMessage);

        final int messageMaxWidth = (int) w - dp(24);
        messageDrawable.measure(messageMaxWidth);

        if (!widthExpanded && messageDrawable.getLineCount() > 3) {
            widthExpanded = true;
            float expansion = Math.min(0.4f, (messageDrawable.getLineCount() - 3) * 0.1f);
            width = (int) (width * (1.0f + expansion));
            setInternal2(gift, fromId, message, button);
            return;
        }

        h += dp(4);
        messageY = h;
        h += messageDrawable.getMinimumHeight();
        h += dp(3);

        h += dp(11.66f);
        buttonY = h;
        buttonText = new Text(button, 14 + SharedConfig.chatFontSizeDelta(), AndroidUtilities.bold());
        h += (buttonHeight = Math.max(dp(app.exteraless.appearance.AppearanceConfig.iosMode() ? 34 : 30), buttonText.getHeight() + dp(8)));
        h += dp(11);
        this.height = (int) h;
    }

    public boolean has() {
        return this.action != null;
    }

    /** Whether {@link #set} shows a card for the message: a unique gift that was not refunded. */
    public static boolean has(@Nullable MessageObject messageObject) {
        if (messageObject == null || messageObject.messageOwner == null || !(messageObject.messageOwner.action instanceof TLGen_MessageAction_messageActionStarGiftUnique)) {
            return false;
        }
        final TLGen_MessageAction_messageActionStarGiftUnique action = (TLGen_MessageAction_messageActionStarGiftUnique) messageObject.messageOwner.action;
        return !action.refunded && action.gift instanceof TL_stars.TL_starGiftUnique;
    }

    @Override
    public float getWidth() {
        return animatorVisualWidth.getFactor();
    }

    @Override
    public float getHeight() {
        return height;
    }

    @Override
    public float getTop(int textBottom) {
        return repost ? dp(4) : textBottom + dp(16);
    }

    @Override
    public int getBottomPadding() {
        return repost ? dp(4) : dp(8);
    }

    @Override
    public void getBackgroundRect(@NonNull RectF rect) {
        rect.set(-dp(4), -dp(4), getWidth() + dp(4), getHeight() + dp(4));
    }

    private boolean attached;
    @Override
    public void attach() {
        attached = true;
        if (action != null) {
            imageReceiver.onAttachedToWindow();
            emoji.attach();
            messageDrawable.attach();
        }
    }

    @Override
    public void detach() {
        attached = false;
        imageReceiver.onDetachedFromWindow();
        emoji.detach();
        messageDrawable.detach();
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (burned && ribbon != null && ribbonColorGeneration != ThemeBind.generation()) {
            ribbonColorGeneration = ThemeBind.generation();
            try {
                ribbon.setColor(Theme.getColor(Theme.key_text_RedBold, resourcesProvider));
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        final float cx = getWidth() / 2.0f;

        backgroundRect.set(0, 0, getWidth(), getHeight());
        final int gradientRadius = (int) (backgroundRect.width() + backgroundRect.height()) / 2;
        if (backdrop != null && (gradient == null || this.gradientRadius != gradientRadius)) {
            gradient = new RadialGradient(0, 0, this.gradientRadius = gradientRadius, new int[] { backdrop.center_color | 0xFF000000, backdrop.edge_color | 0xFF000000 }, new float[] { 0, 1 }, Shader.TileMode.CLAMP);
        }
        if (gradient != null) {
            matrix.reset();
            matrix.postTranslate(cx, cx);
            gradient.setLocalMatrix(matrix);
            backgroundPaint.setShader(gradient);
        }
        backgroundPath.rewind();
        float cardRadius = app.freezgram.GiftGlassStyle.style() == app.freezgram.GiftGlassStyle.GLASS ? cardRadius() : app.freezgram.GiftGlassStyle.cornerRadius(cardRadius());
        backgroundPath.addRoundRect(backgroundRect, cardRadius, cardRadius, Path.Direction.CW);
        canvas.save();
        float s = bounce.getScale(0.0125f);
        canvas.scale(s, s, backgroundRect.centerX(), backgroundRect.centerY());
        canvas.save();
        canvas.clipPath(backgroundPath);
        drawGiftBackground(canvas);

        canvas.save();
        final int artworkSize = artworkSize();
        final int artworkTop = dp(artworkTop());
        canvas.translate(cx, artworkTop + artworkSize / 2f);
        if (backdrop != null) {
            emoji.setColor(backdrop.pattern_color | 0xFF000000);
        }
        StarGiftPatterns.drawPattern(canvas, StarGiftPatterns.TYPE_ACTION, emoji, backgroundRect.width(), backgroundRect.height(), 1.0f, 1.1f);
        canvas.restore();

        imageReceiver.setImageCoords(cx - artworkSize / 2f, artworkTop, artworkSize, artworkSize);
        imageReceiver.draw(canvas);

        int text_color = Theme.multAlpha(0xFFFFFFFF, .60f);
        if (backdrop != null) {
            text_color = backdrop.text_color | 0xFF000000;
        }

        title.ellipsize(getWidth() - dp(12));
        title.draw(canvas, cx - title.getCurrentWidth() / 2.0f, titleY, 0xFFFFFFFF, 1.0f);

        subtitle.ellipsize(getWidth() - dp(12));
        subtitle.draw(canvas, cx - subtitle.getCurrentWidth() / 2.0f, subtitleY, text_color, 1.0f);

        if (hasGiftMessage) {
            final int msgW = messageDrawable.getMinimumWidth();
            final int msgH = messageDrawable.getMinimumHeight();
            final int msgLeft = (int) (cx - msgW / 2.0f);
            messageDrawable.setBounds(msgLeft, (int) messageY, msgLeft + msgW, (int) messageY + msgH);
            messageRect.set(msgLeft, messageY, msgLeft + msgW, messageY + msgH);
            final float ms = messageBounce.getScale(0.04f);
            canvas.save();
            canvas.scale(ms, ms, messageRect.centerX(), messageRect.centerY());
            messageDrawable.draw(canvas);
            canvas.restore();
        } else {
            final float tableWidth = nameWidth + dp(9) + valueWidth;
            for (Row row : table) {
                row.name.draw(canvas, cx - tableWidth / 2.0f + nameWidth - row.name.getCurrentWidth(), row.y, text_color, 1.0f);
                row.value.draw(canvas, cx - tableWidth / 2.0f + nameWidth + dp(9), row.y, 0xFFFFFFFF, 1.0f);
            }
        }

        if (!repost) {
            final boolean iosGift = app.exteraless.appearance.AppearanceConfig.iosMode();
            buttonText.ellipsize(Math.max(dp(1), getWidth() - dp(iosGift ? 58 : 46)));
            final float buttonHalfWidth = Math.min(cx - dp(8), (buttonText.getCurrentWidth() + dp(iosGift ? 42 : 30)) / 2f);
            buttonRect.set(cx - buttonHalfWidth, buttonY, cx + buttonHalfWidth, buttonY + buttonHeight);
            buttonPath.rewind();
            buttonPath.addRoundRect(buttonRect, buttonHeight / 2, buttonHeight / 2, Path.Direction.CW);

            buttonBackgroundPaint.setColor(iosGift ? 0x2BFFFFFF : 0x21000000);

            s = buttonBounce.getScale(0.075f);
            canvas.scale(s, s, buttonRect.centerX(), buttonRect.centerY());
            canvas.drawPath(buttonPath, buttonBackgroundPaint);
            canvas.restore();

            ribbon.setBounds((int) backgroundRect.right - dp(48 - 1.33f), (int) backgroundRect.top - dp(1.33f), (int) backgroundRect.right + dp(1.33f), (int) backgroundRect.top + dp(48 - 1.33f));
            ribbon.setTextColor(text_color);
            ribbon.draw(canvas);
        }

        canvas.restore();
    }

    @Override
    public void drawOutbounds(@NonNull Canvas canvas) {
        if (repost) {
            return;
        }


        canvas.save();

        float s = bounce.getScale(0.0125f);
        canvas.scale(s, s, backgroundRect.centerX(), backgroundRect.centerY());

        s = buttonBounce.getScale(0.075f);
        canvas.scale(s, s, buttonRect.centerX(), buttonRect.centerY());

        canvas.clipPath(buttonPath);
        buttonParticles.setBounds(buttonRect);
        buttonParticles.process();
        buttonParticles.draw(canvas, Theme.multAlpha(0xFFFFFFFF, 0.7f));
        buttonText.draw(canvas, buttonRect.centerX() - buttonText.getCurrentWidth() / 2f, buttonRect.centerY(), 0xFFFFFFFF, 1.0f);
        canvas.restore();

        invalidate(); // todo: fix every frame invalidation
    }

    private void invalidate() {
        if (view instanceof ChatActionCell) {
            ((ChatActionCell) view).invalidateOutbounds();
        } else {
            view.invalidate();
        }
    }

    private final FactorAnimator animatorVisualWidth = new FactorAnimator(0,
        (a, b, c, d) -> invalidate(),
        CubicBezierInterpolator.EASE_OUT_QUINT, 320);

    private void checkAnimatedWidth(boolean animated) {
        if (animated) {
            if (Math.round(animatorVisualWidth.getToFactor()) != width) {
                animatorVisualWidth.animateTo(width);
            }
        } else {
            animatorVisualWidth.forceFactor(width);
        }
    }


    @Override
    public boolean onTouchEvent(float ox, float oy, @NonNull MotionEvent e) {
        final boolean buttonHit = buttonRect.contains(e.getX() - ox, e.getY() - oy);
        final boolean messageHit = onMessageClick != null && hasGiftMessage && !buttonHit && messageRect.contains(e.getX() - ox, e.getY() - oy);
        final boolean hit = backgroundRect.contains(e.getX() - ox, e.getY() - oy);
        if (e.getAction() == MotionEvent.ACTION_DOWN) {
            bounce.setPressed(hit && !buttonHit && !messageHit);
            buttonBounce.setPressed(buttonHit);
            messageBounce.setPressed(messageHit);
        } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
            if (buttonBounce.isPressed() && !buttonHit) {
                buttonBounce.setPressed(false);
            } else if (messageBounce.isPressed() && !messageHit) {
                messageBounce.setPressed(false);
            } else if (bounce.isPressed() && !hit) {
                bounce.setPressed(false);
            }
        } else if (e.getAction() == MotionEvent.ACTION_UP && messageBounce.isPressed()) {
            messageBounce.setPressed(false);
            onMessageClick.run();
            return true;
        } else if (e.getAction() == MotionEvent.ACTION_UP && (buttonBounce.isPressed() || bounce.isPressed())) {
            if (onButtonClick != null) {
                if (buttonBounce.isPressed()) {
                    onButtonClick.run();
                }
            } else if (burned) {
                final BaseFragment lastFragment = LaunchActivity.getSafeLastFragment();
                if (lastFragment != null) {
                    BulletinFactory.of(lastFragment)
                        .createSimpleBulletin(R.raw.fire_on, getString(R.string.UniqueGiftNotFoundBurned))
                        .show();
                }
            } else {
                new StarGiftSheet(view.getContext(), currentAccount, currentMessageObject.getDialogId(), resourcesProvider)
                    .set(currentMessageObject)
                    .show();
            }
            buttonBounce.setPressed(false);
            bounce.setPressed(false);
            return true;
        } else if (e.getAction() == MotionEvent.ACTION_CANCEL && (buttonBounce.isPressed() || bounce.isPressed() || messageBounce.isPressed())) {
            buttonBounce.setPressed(false);
            bounce.setPressed(false);
            messageBounce.setPressed(false);
            return true;
        }
        return buttonBounce.isPressed() || bounce.isPressed() || messageBounce.isPressed();
    }

    private Runnable onMessageClick;

    public void setOnMessageClickListener(Runnable onMessageClick) {
        this.onMessageClick = onMessageClick;
    }

    private Runnable onButtonClick;

    public void setOnButtonClickListener(Runnable onButtonClick) {
        this.onButtonClick = onButtonClick;
    }
}
