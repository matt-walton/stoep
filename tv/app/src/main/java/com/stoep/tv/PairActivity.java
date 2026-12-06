package com.stoep.tv;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.view.View;

/** First run: the helper's address and the one-time code from `npm run pair`. */
public class PairActivity extends Activity {
    private EditText address;
    private EditText code;
    private TextView message;
    private Button pairButton;
    private Api api;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        api = new Api(this);
        int pad = Ui.dp(this, 32);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(pad, pad, pad, pad);

        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_mark);
        col.addView(mark, new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 96)));

        TextView title = Ui.text(this, "Pair with your Stoep helper", 30, R.color.chalk);
        title.setGravity(Gravity.CENTER);
        col.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView help = Ui.text(this,
                "On the machine running the helper, run  npm run pair  and type the address and code it shows.",
                18, R.color.muted);
        help.setGravity(Gravity.CENTER);
        help.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 24));
        col.addView(help, new LinearLayout.LayoutParams(-1, -2));

        address = field("Helper address, for example 192.168.1.20:8787", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(api.lastAddress());
        address.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        address.setNextFocusDownId(View.generateViewId());
        code = field("Pairing code (8 digits)", InputType.TYPE_CLASS_NUMBER);
        code.setId(address.getNextFocusDownId());
        code.setImeOptions(EditorInfo.IME_ACTION_DONE);
        code.setOnEditorActionListener((v, id, e) -> {
            pairButton.requestFocus();
            return false;
        });
        col.addView(address, fieldParams());
        col.addView(code, fieldParams());

        pairButton = Ui.button(this, "Pair");
        pairButton.setOnClickListener(v -> doPair());
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(Ui.dp(this, 220), Ui.dp(this, 56));
        bp.topMargin = Ui.dp(this, 16);
        col.addView(pairButton, bp);

        Button demo = Ui.button(this, "Try with sample cameras");
        demo.setOnClickListener(v -> {
            api.startDemo();
            setResult(RESULT_OK);
            finish();
        });
        LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(Ui.dp(this, 320), Ui.dp(this, 56));
        dp.topMargin = Ui.dp(this, 12);
        col.addView(demo, dp);

        message = Ui.text(this, "", 18, R.color.amber);
        message.setPadding(0, Ui.dp(this, 16), 0, 0);
        col.addView(message);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(col);
        setContentView(scroll);
        (address.getText().length() > 0 ? code : address).requestFocus();
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(type);
        e.setSingleLine(true);
        e.setTextSize(20);
        e.setTextColor(getColor(R.color.chalk));
        e.setHintTextColor(getColor(R.color.muted));
        e.setBackgroundResource(R.drawable.field_bg);
        int p = Ui.dp(this, 14);
        e.setPadding(p, p, p, p);
        return e;
    }

    private LinearLayout.LayoutParams fieldParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(this, 560), LinearLayout.LayoutParams.WRAP_CONTENT);
        p.topMargin = Ui.dp(this, 10);
        return p;
    }

    private void doPair() {
        String a = address.getText().toString();
        String c = code.getText().toString().replaceAll("\\D", "");
        if (a.trim().isEmpty() || c.length() != 8) {
            message.setText("Type the helper address and the 8-digit code.");
            return;
        }
        pairButton.setEnabled(false);
        message.setText("Pairing…");
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String err = api.pair(a, c);
            main.post(() -> {
                pairButton.setEnabled(true);
                if (err == null) {
                    setResult(RESULT_OK);
                    finish();
                } else {
                    message.setText(err);
                    code.setText("");
                    code.requestFocus();
                }
            });
        }).start();
    }

    @Override
    public void onBackPressed() {
        setResult(RESULT_CANCELED);
        super.onBackPressed();
    }
}
