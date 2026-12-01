package app.freezgram;

import android.content.Context;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TableRow;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.utils.tlutils.AmountUtils;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.ColoredImageSpan;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.TableView;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;

import app.exteraless.appearance.AppearanceConfig;

public final class GiftMarketFloor extends TextView {
    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 5;
    private static final long CACHE_TTL_MS = 60_000;
    private static final LruCache<String, Result> CACHE = new LruCache<>(96);

    private enum RowKind { COLLECTION, MODEL, BACKDROP }

    private static final class Result {
        final long nanos;
        final boolean approximate;
        final long loadedAt = SystemClock.elapsedRealtime();

        Result(long nanos, boolean approximate) {
            this.nanos = nanos;
            this.approximate = approximate;
        }
    }

    private final int account;
    private final long collectionId;
    private final TL_stars.StarGiftAttributeId attribute;
    private final AmountUtils.Currency currency;
    private final String cacheKey;
    private final boolean showCurrencyIcon;
    private Lookup lookup;
    private boolean loaded;

    public static void addToRow(TableRow row, int account, long collectionId, TL_stars.StarGiftAttribute attr,
                                int mode, Theme.ResourcesProvider resourcesProvider) {
        if (row == null || collectionId == 0 || mode == 0) return;
        TL_stars.StarGiftAttributeId attribute = null;
        String key = account + ":" + collectionId;
        RowKind kind = RowKind.COLLECTION;
        if (attr instanceof TL_stars.starGiftAttributeModel) {
            TL_stars.starGiftAttributeModel model = (TL_stars.starGiftAttributeModel) attr;
            if (model.document == null) return;
            TL_stars.starGiftAttributeIdModel filter = new TL_stars.starGiftAttributeIdModel();
            filter.document_id = model.document.id;
            attribute = filter;
            key += ":model:" + filter.document_id;
            kind = RowKind.MODEL;
        } else if (attr instanceof TL_stars.starGiftAttributeBackdrop) {
            TL_stars.starGiftAttributeIdBackdrop filter = new TL_stars.starGiftAttributeIdBackdrop();
            filter.backdrop_id = ((TL_stars.starGiftAttributeBackdrop) attr).backdrop_id;
            attribute = filter;
            key += ":backdrop:" + filter.backdrop_id;
            kind = RowKind.BACKDROP;
        } else if (attr != null) {
            return;
        }

        addPrices(row, kind, mode, account, collectionId, attribute, key, resourcesProvider, 0, 0);
    }

    static void updatePreview(TableView table, int mode, Theme.ResourcesProvider resourcesProvider) {
        table.clear();
        TableRow model = table.addRow(LocaleController.getString(R.string.Gift2AttributeModel), "Lava Lamp");
        TableRow backdrop = table.addRow(LocaleController.getString(R.string.Gift2AttributeBackdrop), "Marine Blue");
        TableRow value = table.addRow(LocaleController.getString(R.string.GiftValue2), "≈1 097 ₽");
        if (mode == 0) return;
        addPrices(model, RowKind.MODEL, mode, 0, 0, null, null, resourcesProvider, 6_142_500_000L, 549);
        addPrices(backdrop, RowKind.BACKDROP, mode, 0, 0, null, null, resourcesProvider, 6_460_000_000L, 539);
        addPrices(value, RowKind.COLLECTION, mode, 0, 0, null, null, resourcesProvider, 6_000_000_000L, 500);
    }

    private static void addPrices(TableRow row, RowKind kind, int mode, int account, long collectionId,
                                  TL_stars.StarGiftAttributeId attribute, String key,
                                  Theme.ResourcesProvider resourcesProvider, long previewGram, int previewStars) {
        TableView.TableRowContent cell = (TableView.TableRowContent) row.getChildAt(1);
        TextView value = (TextView) cell.getChildAt(0);
        cell.removeView(value);
        Context context = row.getContext();
        LinearLayout content = new LinearLayout(context);
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(value, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout prices = new LinearLayout(context);
        prices.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        prices.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams priceGroupParams = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT);
        priceGroupParams.setMarginStart(AndroidUtilities.dp(6));
        content.addView(prices, priceGroupParams);

        final int textColor = AppearanceConfig.giftFloorNeutralColor.Bool()
                ? value.getCurrentTextColor() : colorFor(kind, resourcesProvider);
        if ((mode & AppearanceConfig.GIFT_FLOOR_GRAM) != 0) {
            addPrice(prices, value, account, collectionId, attribute, AmountUtils.Currency.TON,
                    key, textColor, true, previewGram);
        }
        if ((mode & AppearanceConfig.GIFT_FLOOR_STARS) != 0) {
            addPrice(prices, value, account, collectionId, attribute, AmountUtils.Currency.STARS, key, textColor,
                    mode == AppearanceConfig.GIFT_FLOOR_BOTH || !AppearanceConfig.giftFloorFrom.Bool(),
                    previewStars * 1_000_000_000L);
        }
        cell.addView(content, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    private static int colorFor(RowKind kind, Theme.ResourcesProvider resourcesProvider) {
        if (kind == RowKind.MODEL) return Theme.getColor(Theme.key_windowBackgroundWhiteGreenText, resourcesProvider);
        if (kind == RowKind.COLLECTION) return Theme.getColor(Theme.key_text_RedRegular, resourcesProvider);
        boolean dark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
        return dark ? 0xff62c8ef : 0xff007594;
    }

    private static void addPrice(LinearLayout prices, TextView value, int account, long collectionId,
                                 TL_stars.StarGiftAttributeId attribute, AmountUtils.Currency currency,
                                 String key, int color, boolean showCurrencyIcon, long previewNanos) {
        GiftMarketFloor price = new GiftMarketFloor(prices.getContext(), account, collectionId, attribute, currency,
                key + ":" + currency, showCurrencyIcon);
        price.setTextColor(color);
        price.setTypeface(value.getTypeface());
        price.setTextSize(TypedValue.COMPLEX_UNIT_PX, value.getTextSize());
        LinearLayout.LayoutParams priceParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (prices.getChildCount() > 0) priceParams.setMarginStart(AndroidUtilities.dp(6));
        if (previewNanos > 0) price.showResult(new Result(previewNanos, false));
        prices.addView(price, priceParams);
    }

    private GiftMarketFloor(Context context, int account, long collectionId, TL_stars.StarGiftAttributeId attribute,
                            AmountUtils.Currency currency, String cacheKey, boolean showCurrencyIcon) {
        super(context);
        this.account = account;
        this.collectionId = collectionId;
        this.attribute = attribute;
        this.currency = currency;
        this.cacheKey = cacheKey;
        this.showCurrencyIcon = showCurrencyIcon;
        setMaxWidth(AndroidUtilities.dp(108));
        setMaxLines(1);
        setEllipsize(TextUtils.TruncateAt.END);
        setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        setText("\u2026");
        setContentDescription(LocaleController.getString(R.string.FreezgramGiftFloorLoading));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (loaded || lookup != null) return;
        Result cached = CACHE.get(cacheKey);
        if (cached != null && SystemClock.elapsedRealtime() - cached.loadedAt < CACHE_TTL_MS) {
            showResult(cached);
        } else {
            lookup = new Lookup(account, collectionId, attribute, currency, 0, result -> {
                lookup = null;
                if (result != null) CACHE.put(cacheKey, result);
                showResult(result);
            });
            lookup.requestPage("", 1);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (lookup != null) {
            lookup.cancel();
            lookup = null;
        }
        super.onDetachedFromWindow();
    }

    public static Runnable checkSale(int account, long collectionId, long giftId, AmountUtils.Amount price,
                                     Utilities.Callback<CharSequence> callback) {
        Lookup sale = new Lookup(account, collectionId, null, price.currency, giftId, result -> {
            if (result == null || result.nanos == 0) {
                callback.run(LocaleController.getString(R.string.FreezgramGiftFloorCheckUnavailable));
                return;
            }
            // Round the 80% threshold up to the precision accepted by the price field.
            long minimum = result.nanos - result.nanos / 5;
            long step = price.currency == AmountUtils.Currency.STARS ? 1_000_000_000L : 10_000_000L;
            if (price.asNano() >= minimum) {
                callback.run(null);
            } else if (result.approximate) {
                callback.run(LocaleController.getString(R.string.FreezgramGiftFloorCheckUnavailable));
            } else {
                long roundedMinimum = ((minimum - 1) / step + 1) * step;
                String amount = AmountUtils.Amount.fromNano(roundedMinimum, price.currency).asFormatString(' ');
                callback.run(LocaleController.formatString(price.currency == AmountUtils.Currency.STARS
                        ? R.string.FreezgramGiftFloorSaleMinStars : R.string.FreezgramGiftFloorSaleMinGram, amount));
            }
        });
        if (collectionId == 0) {
            AndroidUtilities.runOnUIThread(() -> sale.finish(null));
        } else {
            sale.requestPage("", 1);
        }
        return sale::cancel;
    }

    private static final class Lookup {
        private final int account;
        private final long collectionId;
        private final TL_stars.StarGiftAttributeId attribute;
        private final AmountUtils.Currency currency;
        private final long excludedGiftId;
        private final Utilities.Callback<Result> callback;
        private int requestId;
        private long minimum;
        private boolean cancelled;

        Lookup(int account, long collectionId, TL_stars.StarGiftAttributeId attribute, AmountUtils.Currency currency,
               long excludedGiftId, Utilities.Callback<Result> callback) {
            this.account = account;
            this.collectionId = collectionId;
            this.attribute = attribute;
            this.currency = currency;
            this.excludedGiftId = excludedGiftId;
            this.callback = callback;
        }

        void cancel() {
            cancelled = true;
            if (requestId != 0) ConnectionsManager.getInstance(account).cancelRequest(requestId, true);
        }

        void finish(Result result) {
            if (!cancelled) callback.run(result);
        }

        void requestPage(String offset, int page) {
            TL_stars.getResaleStarGifts req = new TL_stars.getResaleStarGifts();
            req.gift_id = collectionId;
            req.sort_by_price = true;
            req.stars_only = currency == AmountUtils.Currency.STARS;
            req.offset = offset;
            req.limit = req.stars_only ? (excludedGiftId == 0 ? 1 : 2) : PAGE_SIZE;
            if (attribute != null) {
                req.flags |= 8;
                req.attributes.add(attribute);
            }
            requestId = ConnectionsManager.getInstance(account).sendRequest(req, (response, error) ->
                    AndroidUtilities.runOnUIThread(() -> {
                        if (cancelled) return;
                        requestId = 0;
                        if (!(response instanceof TL_stars.resaleStarGifts)) {
                            finish(minimum > 0 ? new Result(minimum, true) : null);
                            return;
                        }
                        TL_stars.resaleStarGifts result = (TL_stars.resaleStarGifts) response;
                        for (TL_stars.StarGift lot : result.gifts) {
                            if (excludedGiftId != 0 && lot.id == excludedGiftId) continue;
                            long nanos = lot.getResellAmount(currency).asNano();
                            if (nanos > 0 && (minimum == 0 || nanos < minimum)) {
                                minimum = nanos;
                            }
                        }
                        // The server has a currency filter for Stars. Gram prices may be mixed with Stars.
                        boolean complete = req.stars_only && minimum > 0 || TextUtils.isEmpty(result.next_offset);
                        if (!complete && page < MAX_PAGES && !offset.equals(result.next_offset)) {
                            requestPage(result.next_offset, page + 1);
                            return;
                        }
                        finish(new Result(minimum, !complete));
                    }), ConnectionsManager.RequestFlagFailOnServerErrors);
        }
    }

    private void showResult(Result result) {
        loaded = true;
        if (result == null || result.nanos == 0) {
            setText("\u2014");
            setContentDescription(LocaleController.getString(result == null || result.approximate
                    ? R.string.FreezgramGiftFloorUnavailable : R.string.FreezgramGiftFloorNoOffers));
            return;
        }
        String amount = formatAmount(result.nanos, currency);
        String number = (result.approximate ? "\u2248" : "") + amount;
        boolean stars = currency == AmountUtils.Currency.STARS;
        String price = number + "\u00a0" + LocaleController.getString(stars
                ? R.string.FreezgramGiftFloorStars : R.string.FreezgramGiftFloorGram);
        boolean from = AppearanceConfig.giftFloorFrom.Bool();
        String displayAmount = from ? LocaleController.formatString(R.string.FreezgramGiftFloorFromValue, number) : number;
        if (!showCurrencyIcon) {
            setText(displayAmount);
        } else {
            SpannableString display = new SpannableString(displayAmount + "\u00a0\ufffc");
            int iconRes = stars ? R.drawable.star_small_inner : R.drawable.mini_gram_72;
            ColoredImageSpan icon = new ColoredImageSpan(iconRes, ColoredImageSpan.ALIGN_CENTER);
            icon.recolorDrawable = false;
            icon.setSize(Math.round(getTextSize()));
            display.setSpan(icon, display.length() - 1, display.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            setText(display);
        }
        setContentDescription(LocaleController.formatString(result.approximate
                ? R.string.FreezgramGiftFloorEstimate : R.string.FreezgramGiftFloorPrice, price));
    }

    private static String formatAmount(long nanos, AmountUtils.Currency currency) {
        if (currency == AmountUtils.Currency.STARS) {
            return AmountUtils.Amount.fromNano(nanos, currency).asFormatString(' ');
        }
        NumberFormat format = NumberFormat.getNumberInstance(LocaleController.getInstance().getCurrentLocale());
        format.setMinimumFractionDigits(1);
        format.setMaximumFractionDigits(1);
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(BigDecimal.valueOf(nanos, 9));
    }
}
