package ru.maxold.app;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;

final class ThemeEditor {
    private static final int[] PALETTE = {
        0x5ab033, 0x00a884, 0x0097a7, 0x93c3ee, 0x2384dc, 0x4054b2, 0x8055ce, 0xb754ba,
        0xe94c8b, 0xd83843, 0xf57328, 0xffc129, 0x956545, 0x54697d, 0x151821, 0xffffff
    };
    private final MainActivity ui;
    private final EditText[] fields = new EditText[2];
    private final TextView[] sample = new TextView[2];
    private final int[] values = {Skin.primary, Skin.secondary};
    private final LinearLayout box;
    private TextView header;

    ThemeEditor(MainActivity ui) {
        this.ui = ui;
        box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        Skin.pad(box, 6, 8);
    }

    private void preview() {
        if(Skin.metro){
            header.setBackgroundColor(0xff000000);
            for(int i=0;i<2;i++){
                sample[i].setBackgroundColor(Skin.mix(values[i],0,i==0?47:55));
                Skin.pad(sample[i],5,10);
            }
            return;
        }
        if (Skin.material) {
            header.setBackgroundDrawable(Skin.shape(ui,R.drawable.m3_header,Skin.mix(values[0],-1,84)));
            for (int i = 0; i < 2; i++) {
                sample[i].setBackgroundDrawable(Skin.shape(ui,i == 0 ? R.drawable.m3_sent : R.drawable.m3_received,
                        Skin.mix(values[i],-1,i == 0 ? 76 : 91)));
                Skin.pad(sample[i],5,10);
            }
            return;
        }
        header.setBackgroundDrawable(Skin.glossy(ui, Skin.tint(values[0]), 5, Skin.mix(values[0],0,25)));
        for (int i = 0; i < 2; i++) {
            int color = values[i];
            sample[i].setBackgroundDrawable(Skin.glossy(ui, new int[]{
                    Skin.mix(color,-1,85), Skin.mix(color,-1,i == 0 ? 55 : 68)}, 8, Skin.mix(color,0,24)));
            Skin.pad(sample[i], 4, 8);
        }
    }

    private void addColor(final int index, String title) {
        LinearLayout row = new LinearLayout(ui);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(Skin.text(ui, title, 13, Skin.INK), new LinearLayout.LayoutParams(0,-2,1));
        final EditText field = fields[index] = new EditText(ui);
        field.setSingleLine(true);
        field.setTextSize(14);
        field.setEms(6);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setText(String.format(Locale.US, "#%06X", values[index] & 0xffffff));
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) {
                String hex = s.toString().trim();
                if (!hex.matches("#?[0-9A-Fa-f]{6}")) return;
                values[index] = Color.parseColor(hex.startsWith("#") ? hex : "#" + hex);
                preview();
            }
        });
        row.addView(field);
        box.addView(row);
        for (int start = 0; start < PALETTE.length; start += 8) {
            LinearLayout strip = new LinearLayout(ui);
            for (int j = start; j < start + 8; j++) {
                final int color = PALETTE[j] | 0xff000000;
                View chip = new View(ui);
                final String hex = String.format(Locale.US, "#%06X", color & 0xffffff);
                chip.setContentDescription(hex);
                chip.setBackgroundDrawable(Skin.material ? Skin.shape(ui,R.drawable.m3_pill,color)
                        : Skin.glossy(ui, new int[]{color,color}, 5, 0xff999999));
                chip.setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { field.setText(hex); }
                });
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Skin.dp(ui,29), 1);
                p.setMargins(2,2,2,2);
                strip.addView(chip, p);
            }
            box.addView(strip);
        }
    }

    void show(final Runnable refresh) {
        final SharedPreferences prefs = ui.getSharedPreferences("colors", 0);
        box.setBackgroundColor(Skin.metro || Skin.material ? Skin.BG : 0xfff8f8f8);
        header = Skin.text(ui, "OldMax", 16, Skin.metro?Skin.INK:0xff101010);
        header.setGravity(Gravity.CENTER);
        box.addView(header, new LinearLayout.LayoutParams(-1,Skin.dp(ui,32)));
        for (int i = 1; i >= 0; i--) {
            sample[i] = Skin.text(ui, i == 1 ? "Как тебе цвета?" : "Мне нравится!", 14, Skin.INK);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2,-2);
            p.gravity = i == 0 ? Gravity.RIGHT : Gravity.LEFT;
            p.topMargin = Skin.dp(ui,3);
            box.addView(sample[i], p);
        }
        preview();
        addColor(0, "Цвет 1 · свои");
        addColor(1, "Цвет 2 · входящие");
        ScrollView scroll = new ScrollView(ui);
        scroll.addView(box);
        final AlertDialog dialog = Skin.dialog(ui).setView(scroll)
            .setPositiveButton("Готово", null).setNegativeButton("Отмена", null)
            .setNeutralButton("Сброс", new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int i) {
                    prefs.edit().clear().apply();
                    Skin.load(ui);
                    refresh.run();
                }
            }).create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                for (EditText field : fields) if (!field.getText().toString().trim().matches("#?[0-9A-Fa-f]{6}")) {
                    field.setError("Пример #2384DC");
                    field.requestFocus();
                    return;
                }
                prefs.edit().putInt("primary", values[0]).putInt("secondary", values[1]).apply();
                Skin.load(ui);
                dialog.dismiss();
                refresh.run();
            }
        });
    }
}
