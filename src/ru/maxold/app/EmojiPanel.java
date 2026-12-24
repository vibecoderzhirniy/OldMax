package ru.maxold.app;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Недавние смайлики показываем первыми при следующем открытии панели. */
final class EmojiPanel {
    private static final String[] ITEMS = build();

    private static String[] build() {
        List<String> list = new ArrayList<String>();
        for (int c = 0x1F600; c <= 0x1F64F; c++) list.add(new String(Character.toChars(c)));
        int[] extra = {0x1F44D, 0x1F44E, 0x1F44C, 0x1F44F, 0x1F44B, 0x1F4AA, 0x1F525, 0x1F389,
                0x1F381, 0x1F382, 0x1F339, 0x1F4A9, 0x1F4AF, 0x1F680, 0x1F31F, 0x1F308, 0x1F4A4,
                0x1F496, 0x1F494, 0x1F48B, 0x2764, 0x2728, 0x2B50, 0x2600, 0x2601, 0x2614, 0x26A1,
                0x2705, 0x274C, 0x2753, 0x2757, 0x1F4F1, 0x1F4A1, 0x1F355, 0x2615, 0x1F37A};
        for (int c : extra) list.add(new String(Character.toChars(c)));
        int[] more = {0x1f923,0x1f970,0x1f929,0x1f914,0x1f928,0x1f97a,0x1f920,0x1f921,
                0x1f917,0x1f976,0x1f975,0x1f973,0x1f47b,0x1f480,0x1f47d,0x1f916,
                0x1f49a,0x1f499,0x1f49b,0x1f49c,0x1f5a4,0x1f90d,0x1f91d,0x1f918,
                0x1f436,0x1f431,0x1f439,0x1f430,0x1f98a,0x1f43b,0x1f43c,0x1f438,
                0x1f427,0x1f989,0x1f419,0x1f433,0x1f332,0x1f335,0x1f340,0x1f319,
                0x1f354,0x1f35f,0x1f369,0x1f370,0x1f366,0x1f34e,0x1f353,0x1f349,
                0x1f3ae,0x1f579,0x1f3b2,0x1f3c6,0x26bd,0x1f3b8,0x1f3a7,0x1f4bf,
                0x1f4bb,0x1f4f7,0x1f4fa,0x1f4be,0x1f697,0x1f682,0x2708,0x1f6f8};
        for (int c : more) list.add(new String(Character.toChars(c)));
        return list.toArray(new String[0]);
    }

    static View build(final Context ctx, final EditText input, long account) {
        final android.content.SharedPreferences prefs = ctx.getSharedPreferences("emoji_" + account, 0);
        final List<String> recent = new ArrayList<String>();
        final List<String> items = new ArrayList<String>();
        for (String item : prefs.getString("recent", "").split(" ")) {
            if (item.length() > 0) recent.add(item);
        }
        items.addAll(recent);
        for (String item : ITEMS) if (!recent.contains(item)) items.add(item);
        GridView grid = new GridView(ctx) {
            @Override protected void onVisibilityChanged(View changed, int visibility) {
                super.onVisibilityChanged(changed, visibility);
                if (changed != this || visibility != View.VISIBLE || getAdapter() == null) return;
                items.clear();
                items.addAll(recent);
                for (String item : ITEMS) if (!recent.contains(item)) items.add(item);
                ((BaseAdapter) getAdapter()).notifyDataSetChanged();
                setSelection(0);
            }
        };
        grid.setNumColumns(6);
        grid.setBackgroundColor((Skin.material || Skin.metro) ? Skin.BG : 0xfff4f4f4);
        grid.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.min(Skin.dp(ctx, 170),
                ctx.getResources().getDisplayMetrics().heightPixels / 3)));
        grid.setAdapter(new BaseAdapter() {
            public int getCount() { return items.size(); }
            public Object getItem(int i) { return items.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup parent) {
                TextView t = old instanceof TextView ? (TextView) old : new TextView(ctx);
                t.setTextSize(24);
                Emoji.set(t, items.get(i));
                t.setGravity(Gravity.CENTER);
                t.setPadding(0, Skin.dp(ctx, 6), 0, Skin.dp(ctx, 6));
                return t;
            }
        });
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int i, long id) {
                int at = Math.max(input.getSelectionStart(), 0);
                String item = items.get(i);
                input.getText().insert(at, Emoji.apply(ctx, item, (int) (input.getTextSize() * 1.2f)));
                recent.remove(item);
                recent.add(0, item);
                if (recent.size() > 12) recent.remove(12);
                prefs.edit().putString("recent", android.text.TextUtils.join(" ", recent)).apply();
            }
        });
        return grid;
    }
}
