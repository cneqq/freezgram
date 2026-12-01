package app.freezgram;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.TableView;

import app.exteraless.appearance.AppearanceConfig;

public final class GiftPriceSettingsActivity extends BaseFragment {
    static final String STYLE_KEY = "giftMarketFloor";

    private static final int[] DISPLAY_MODES = {
            R.string.FreezgramStyleOff, R.string.FreezgramGiftFloorStars,
            R.string.FreezgramGiftFloorGram, R.string.FreezgramGiftFloorBoth
    };

    private static String displayModeName() {
        return LocaleController.getString(DISPLAY_MODES[AppearanceConfig.giftMarketFloor()]);
    }

    @Override
    public View createView(Context context) {
        AppearanceConfig.ensureLoaded();
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle(LocaleController.getString(R.string.FreezgramGiftPrices));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });
        StyleSettingsLinks.install(this, STYLE_KEY);

        ScrollView scroll = StyleEditorUi.scroll(context, resourceProvider);
        LinearLayout content = StyleEditorUi.content(scroll);
        LinearLayout preview = new LinearLayout(context);
        preview.setOrientation(LinearLayout.VERTICAL);
        int inset = AndroidUtilities.dp(12);
        preview.setPadding(inset, 0, inset, inset);
        TableView table = new TableView(context, resourceProvider);
        table.useGiftCardStyle();
        preview.addView(table, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        TextView protectionHint = new TextView(context);
        protectionHint.setText(LocaleController.getString(R.string.FreezgramGiftFloorProtectionPreview));
        protectionHint.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        protectionHint.setTextSize(13);
        preview.addView(protectionHint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 4, 8, 4, 0));
        StyleEditorUi.preview(content, preview, LayoutHelper.WRAP_CONTENT, resourceProvider);

        LinearLayout group = StyleEditorUi.section(content, 0, resourceProvider);
        TextSettingsCell mode = addRow(group);
        TextSettingsCell format = addRow(group);
        TextSettingsCell color = addRow(group);
        TextSettingsCell protection = addRow(group);
        Runnable refresh = () -> {
            bind(mode, R.string.FreezgramGiftFloor, displayModeName(), true);
            bind(format, R.string.FreezgramGiftFloorFormat,
                    LocaleController.getString(AppearanceConfig.giftFloorFrom.Bool()
                            ? R.string.FreezgramGiftFloorFromExample : R.string.FreezgramGiftFloorIconFormat), true);
            bind(color, R.string.FreezgramGiftFloorColor,
                    LocaleController.getString(AppearanceConfig.giftFloorNeutralColor.Bool()
                            ? R.string.FreezgramGiftFloorNeutral : R.string.FreezgramGiftFloorColored), true);
            boolean protectedSale = AppearanceConfig.giftFloorSaleProtection.Bool();
            bind(protection, R.string.FreezgramGiftFloorProtection,
                    LocaleController.getString(protectedSale ? R.string.FreezgramStyleOn : R.string.FreezgramStyleOff), false);
            GiftMarketFloor.updatePreview(table, AppearanceConfig.giftMarketFloor(), resourceProvider);
            protectionHint.setVisibility(protectedSale ? View.VISIBLE : View.GONE);
        };
        mode.setOnClickListener(v -> {
            CharSequence[] choices = new CharSequence[DISPLAY_MODES.length];
            for (int i = 0; i < choices.length; i++) {
                choices[i] = LocaleController.getString(DISPLAY_MODES[i]);
            }
            showDialog(new AlertDialog.Builder(context, resourceProvider)
                    .setTitle(LocaleController.getString(R.string.FreezgramGiftFloor))
                    .setItems(choices, (dialog, index) -> {
                        AppearanceConfig.giftMarketFloor.setConfigInt(index);
                        refresh.run();
                    }).create());
        });
        format.setOnClickListener(v -> {
            AppearanceConfig.giftFloorFrom.setConfigBool(!AppearanceConfig.giftFloorFrom.Bool());
            refresh.run();
        });
        color.setOnClickListener(v -> {
            AppearanceConfig.giftFloorNeutralColor.setConfigBool(!AppearanceConfig.giftFloorNeutralColor.Bool());
            refresh.run();
        });
        protection.setOnClickListener(v -> {
            AppearanceConfig.giftFloorSaleProtection.setConfigBool(!AppearanceConfig.giftFloorSaleProtection.Bool());
            refresh.run();
        });
        refresh.run();
        fragmentView = scroll;
        return scroll;
    }

    private TextSettingsCell addRow(LinearLayout group) {
        TextSettingsCell row = new TextSettingsCell(group.getContext(), resourceProvider);
        row.setBackground(Theme.getSelectorDrawable(false));
        group.addView(row);
        return row;
    }

    private static void bind(TextSettingsCell row, int label, String value, boolean divider) {
        row.setTextAndValue(LocaleController.getString(label), value, divider);
    }
}
