package com.sagar.sourcepeek;

import android.content.Context;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;

import com.sagar.sourcepeek.core.Highlighter;

import java.util.ArrayList;
import java.util.List;

/** Simple read-only list of highlighted text lines (used for the Info and Log tabs). */
final class PlainLinesView extends ListView {
    private List<String> lines = new ArrayList<>();
    private int lang = Highlighter.PLAIN;

    PlainLinesView(Context c) {
        super(c);
        setDivider(null);
        setBackgroundColor(UiKit.BG);
        setCacheColorHint(UiKit.BG);
        setFastScrollEnabled(true);
        setAdapter(new BaseAdapter() {
            @Override public int getCount() { return lines.size(); }
            @Override public Object getItem(int i) { return null; }
            @Override public long getItemId(int i) { return i; }

            @Override
            public View getView(int pos, View v, ViewGroup parent) {
                TextView t = v instanceof TextView ? (TextView) v : UiKit.mono(getContext(), "", 12, UiKit.TEXT);
                t.setPadding(UiKit.dp(getContext(), 14), UiKit.dp(getContext(), 1), UiKit.dp(getContext(), 14), UiKit.dp(getContext(), 1));
                String line = lines.get(pos);
                SpannableString s = new SpannableString(line);
                int[] tk = Highlighter.tokens(line, lang);
                for (int i = 0; i + 2 < tk.length; i += 3) {
                    s.setSpan(new ForegroundColorSpan(UiKit.tokenColor(tk[i + 2])), tk[i], tk[i + 1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                t.setText(s);
                return t;
            }
        });
    }

    void set(List<String> l, int language) {
        lines = l;
        lang = language;
        ((BaseAdapter) getAdapter()).notifyDataSetChanged();
    }
}
