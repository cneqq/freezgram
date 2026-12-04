package org.telegram.ui.Stars;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Charts.data.ChartData;
import org.telegram.ui.Charts.data.StackBarChartData;
import org.telegram.ui.StatisticActivity;

public final class StarsWithdrawalAvailability {
    private static final long DAY_MS = 86_400_000L;
    private static final long HOLD_MS = 21 * DAY_MS;

    private StarsWithdrawalAvailability() {
    }

    public static long minimum(int account) {
        return Math.max(1000L, MessagesController.getInstance(account).config.starsRevenueWithdrawalMin.get());
    }

    public static boolean canWithdraw(TLRPC.TL_starsRevenueStatus status, long amount, long minimum) {
        return status != null && status.withdrawal_enabled && status.available_balance != null
                && isAmountInRange(amount, status.available_balance.amount, minimum);
    }

    public static boolean isAmountInRange(long amount, long available, long minimum) {
        return amount >= minimum && amount <= available;
    }

    public static String amountHint(long amount, long available, long minimum) {
        if (available < minimum || isAmountInRange(amount, available, minimum)) {
            return LocaleController.getString(R.string.BotStarsWithdrawPlaceholder);
        }
        return LocaleController.formatString(R.string.FreezgramStarsWithdrawAmountRange,
                LocaleController.formatNumber(minimum, ' '), LocaleController.formatNumber(available, ' '));
    }

    public static long parseAmount(CharSequence text) {
        try {
            return Math.max(0, Long.parseLong(text.toString()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static String estimate(StatisticActivity.ChartViewData revenue, TLRPC.TL_starsRevenueStatus status,
                                        long minimum, int nowSeconds) {
        if (status == null || status.available_balance == null || status.available_balance.amount >= minimum) {
            return null;
        }
        final String threshold = LocaleController.formatNumber(minimum, ' ');
        if (status.current_balance == null) {
            return LocaleController.formatString(R.string.FreezgramStarsWithdrawUnknownDate, threshold);
        }
        if (status.current_balance.amount < minimum) {
            return LocaleController.formatString(R.string.FreezgramStarsWithdrawInsufficient, threshold);
        }
        final ChartData chart = revenue == null ? null : revenue.chartData;
        final long[] amounts = chart instanceof StackBarChartData
                ? ((StackBarChartData) chart).ySum
                : chart != null && chart.lines.size() == 1 ? chart.lines.get(0).y : null;
        final long days = estimateDays(chart == null ? null : chart.x, amounts, nowSeconds * 1000L,
                minimum - Math.max(0, status.available_balance.amount));
        if (days < 0) {
            return LocaleController.formatString(R.string.FreezgramStarsWithdrawUnknownDate, threshold);
        }
        return LocaleController.formatString(R.string.FreezgramStarsWithdrawEstimate, threshold,
                LocaleController.formatPluralString("Days", (int) days));
    }

    static long estimateDays(long[] timestamps, long[] amounts, long now, long missing) {
        if (timestamps == null || amounts == null || timestamps.length != amounts.length || missing <= 0) {
            return -1;
        }
        // Use the end of each daily bucket, or now for today's earnings.
        for (int i = 0; i < timestamps.length; i++) {
            final long day = timestamps[i];
            if (day <= 0 || day > now || (i > 0 && day - timestamps[i - 1] != DAY_MS)
                    || (day + HOLD_MS > now && amounts[i] < 0)) {
                return -1;
            }
        }
        for (int i = 0; i < timestamps.length; i++) {
            final long day = timestamps[i];
            final long unlockAt = Math.min(now, day + DAY_MS) + HOLD_MS;
            // A bucket already past its nominal start of release can overlap the available balance.
            if (day + HOLD_MS <= now || amounts[i] <= 0) continue;
            if (amounts[i] >= missing) {
                return (unlockAt - now + DAY_MS - 1) / DAY_MS;
            }
            missing -= amounts[i];
        }
        return -1;
    }
}
