package com.riven.browser;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Liquid Glass dialog: a rounded translucent white panel with Inter type,
 * tappable rows and dark pill actions. Mirrors the subset of
 * AlertDialog.Builder that Riven uses so call sites stay small.
 */
public final class GlassDialog {
    private GlassDialog() {}

    public static final class Builder {
        private final Activity activity;
        private CharSequence title;
        private CharSequence message;
        private CharSequence[] items;
        private int checkedIndex = -1;
        private View customView;
        private CharSequence positiveText, negativeText, neutralText;
        private DialogInterface.OnClickListener positiveListener, negativeListener,
                neutralListener, itemListener, choiceListener;

        public Builder(Activity activity) {
            this.activity = activity;
        }

        public Builder setTitle(CharSequence title) {
            this.title = title;
            return this;
        }

        public Builder setMessage(CharSequence message) {
            this.message = message;
            return this;
        }

        public Builder setItems(CharSequence[] items, DialogInterface.OnClickListener listener) {
            this.items = items;
            this.itemListener = listener;
            return this;
        }

        public Builder setSingleChoiceItems(CharSequence[] items, int checked, DialogInterface.OnClickListener listener) {
            this.items = items;
            this.checkedIndex = checked;
            this.choiceListener = listener;
            return this;
        }

        public Builder setView(View view) {
            this.customView = view;
            return this;
        }

        public Builder setPositiveButton(CharSequence text, DialogInterface.OnClickListener listener) {
            this.positiveText = text;
            this.positiveListener = listener;
            return this;
        }

        public Builder setNegativeButton(CharSequence text, DialogInterface.OnClickListener listener) {
            this.negativeText = text;
            this.negativeListener = listener;
            return this;
        }

        public Builder setNeutralButton(CharSequence text, DialogInterface.OnClickListener listener) {
            this.neutralText = text;
            this.neutralListener = listener;
            return this;
        }

        public Dialog show() {
            final Dialog dialog = new Dialog(activity, R.style.GlassDialogTheme);
            Typeface inter = activity.getResources().getFont(R.font.inter);
            int pad = dp(22);
            int screenW = activity.getResources().getDisplayMetrics().widthPixels;
            int screenH = activity.getResources().getDisplayMetrics().heightPixels;

            LinearLayout panel = new LinearLayout(activity);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackgroundResource(R.drawable.bg_glass_panel);
            panel.setPadding(pad, dp(22), pad, dp(16));
            panel.setElevation(dp(18));

            if (!TextUtils.isEmpty(title)) {
                TextView titleView = new TextView(activity);
                titleView.setText(title);
                titleView.setTextColor(activity.getColor(R.color.ink));
                titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 25);
                titleView.setTypeface(inter, Typeface.BOLD);
                titleView.setLetterSpacing(-0.02f);
                titleView.setLineSpacing(0f, 1.08f);
                panel.addView(titleView, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }

            if (!TextUtils.isEmpty(message)) {
                TextView msg = new TextView(activity);
                msg.setText(message);
                msg.setTextColor(activity.getColor(R.color.ink_soft));
                msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                msg.setTypeface(inter);
                msg.setLineSpacing(dp(3), 1.15f);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = dp(8);
                panel.addView(msg, lp);
            }

            if (customView != null) {
                if (customView.getParent() instanceof ViewGroup) {
                    ((ViewGroup) customView.getParent()).removeView(customView);
                }
                ViewGroup.LayoutParams existing = customView.getLayoutParams();
                int customHeight = existing != null && existing.height > 0
                        ? existing.height : ViewGroup.LayoutParams.WRAP_CONTENT;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, customHeight);
                lp.topMargin = dp(14);
                panel.addView(customView, lp);
            }

            if (items != null && items.length > 0) {
                ScrollView scroll = new ScrollView(activity);
                scroll.setVerticalScrollBarEnabled(false);
                scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
                LinearLayout list = new LinearLayout(activity);
                list.setOrientation(LinearLayout.VERTICAL);

                int maxHeight = (int) (screenH * 0.48f);
                int estimated = 0;
                for (int i = 0; i < items.length; i++) {
                    String text = items[i] == null ? "" : items[i].toString();
                    int lines = 1;
                    for (int c = 0; c < text.length(); c++) if (text.charAt(c) == '\n') lines++;
                    estimated += dp(26) + lines * dp(21);
                }
                int listHeight = Math.min(maxHeight, estimated + dp(6));

                final boolean isChoice = checkedIndex >= 0 || choiceListener != null;
                for (int i = 0; i < items.length; i++) {
                    final int index = i;
                    TextView row = new TextView(activity);
                    row.setText(items[i]);
                    row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                    row.setTypeface(inter, i == checkedIndex ? Typeface.BOLD : Typeface.NORMAL);
                    row.setTextColor(i == checkedIndex ? activity.getColor(R.color.accent) : activity.getColor(R.color.ink));
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setLineSpacing(dp(2), 1.12f);
                    row.setPadding(dp(14), dp(12), dp(14), dp(12));
                    row.setMinHeight(dp(50));
                    row.setBackgroundResource(i == checkedIndex ? R.drawable.bg_row_checked : R.drawable.bg_row);
                    row.setClickable(true);
                    row.setFocusable(true);
                    row.setOnClickListener(v -> {
                        final DialogInterface.OnClickListener l = isChoice ? choiceListener : itemListener;
                        dialog.dismiss();
                        if (l != null) l.onClick(dialog, index);
                    });
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0) rlp.topMargin = dp(3);
                    list.addView(row, rlp);
                }
                scroll.addView(list, new ScrollView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, listHeight);
                slp.topMargin = dp(12);
                panel.addView(scroll, slp);
            }

            // Actions: one or two fit in a row; three stack so long labels stay readable.
            int buttonCount = (positiveText != null ? 1 : 0) + (neutralText != null ? 1 : 0)
                    + (negativeText != null ? 1 : 0);
            if (buttonCount > 0) {
                LinearLayout actions = new LinearLayout(activity);
                if (buttonCount >= 3) {
                    actions.setOrientation(LinearLayout.VERTICAL);
                } else {
                    actions.setOrientation(LinearLayout.HORIZONTAL);
                    actions.setBaselineAligned(false);
                }
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                alp.topMargin = dp(16);
                panel.addView(actions, alp);

                addButton(actions, dialog, inter, positiveText, positiveListener,
                        DialogInterface.BUTTON_POSITIVE, buttonCount >= 3);
                addButton(actions, dialog, inter, neutralText, neutralListener,
                        DialogInterface.BUTTON_NEUTRAL, buttonCount >= 3);
                addButton(actions, dialog, inter, negativeText, negativeListener,
                        DialogInterface.BUTTON_NEGATIVE, buttonCount >= 3);
            }

            dialog.setContentView(panel);
            dialog.setCanceledOnTouchOutside(true);

            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                WindowManager.LayoutParams attrs = window.getAttributes();
                attrs.dimAmount = 0.30f;
                attrs.width = (int) (screenW * 0.92f);
                attrs.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                attrs.gravity = Gravity.CENTER;
                window.setAttributes(attrs);
            }

            dialog.show();

            Window shown = dialog.getWindow();
            if (shown != null) {
                shown.setLayout((int) (screenW * 0.92f), ViewGroup.LayoutParams.WRAP_CONTENT);
            }
            return dialog;
        }

        private void addButton(LinearLayout actions, final Dialog dialog, Typeface inter,
                               final CharSequence text, final DialogInterface.OnClickListener listener,
                               final int which, boolean stacked) {
            if (text == null) return;
            final boolean primary = which == DialogInterface.BUTTON_POSITIVE;
            TextView button = new TextView(activity);
            button.setText(text);
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            button.setTypeface(inter, Typeface.BOLD);
            button.setGravity(Gravity.CENTER);
            button.setSingleLine(true);
            button.setEllipsize(TextUtils.TruncateAt.END);
            button.setPadding(dp(16), 0, dp(16), 0);
            button.setMinHeight(dp(46));
            button.setBackgroundResource(primary ? R.drawable.bg_pill_dark : R.drawable.bg_pill_glass);
            button.setTextColor(primary ? Color.WHITE : activity.getColor(R.color.ink));
            button.setClickable(true);
            button.setFocusable(true);

            LinearLayout.LayoutParams lp;
            if (stacked) {
                lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
                lp.topMargin = dp(7);
            } else {
                lp = new LinearLayout.LayoutParams(0, dp(46), 1f);
                if (actions.getChildCount() > 0) lp.leftMargin = dp(8);
            }
            button.setOnClickListener(v -> {
                dialog.dismiss();
                if (listener != null) listener.onClick(dialog, which);
            });
            actions.addView(button, lp);
        }

        private int dp(int value) {
            return Math.round(value * activity.getResources().getDisplayMetrics().density);
        }
    }
}
