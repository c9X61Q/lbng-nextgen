/* SPDX-License-Identifier: GPL-3.0-or-later */
package dev.lbng.companion;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private int currentStatus;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (currentStatus != MenuService.status) {
                currentStatus = MenuService.status;
                status.setText(currentStatus);
            }
            main.postDelayed(this, 250);
        }
    };
    private EditText port;
    private EditText code;
    private TextView status;

    @Override protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        ScrollView scroll = new ScrollView(this);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        form.setPadding(padding, padding, padding, padding);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        var title = new TextView(this);
        title.setText(R.string.app_name);
        title.setTextSize(24);
        form.addView(title);
        port = addField(form, R.string.port, 5);
        code = addField(form, R.string.code, 8);
        var connect = new Button(this);
        connect.setText(R.string.connect);
        connect.setOnClickListener(view -> connect());
        form.addView(connect);
        var disconnect = new Button(this);
        disconnect.setText(R.string.disconnect);
        disconnect.setOnClickListener(view -> stopService(new Intent(this, MenuService.class)));
        form.addView(disconnect);
        status = new TextView(this);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(status);
        form.setFocusableInTouchMode(true);
        form.requestFocus();
        scroll.addView(form);
        setContentView(scroll);
    }

    private EditText addField(LinearLayout form, int hint, int length) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setFilters(new InputFilter[] {new InputFilter.LengthFilter(length)});
        field.setSaveEnabled(false);
        form.addView(field);
        return field;
    }

    private void connect() {
        String digits = port.getText().toString();
        int value = digits.isEmpty() ? 0 : Integer.parseInt(digits);
        if (value < 1 || value > 65_535) {
            port.setError(getString(R.string.invalid_port));
            return;
        }
        if (code.length() != 8) {
            code.setError(getString(R.string.invalid_code));
            return;
        }
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(code.getWindowToken(), 0);
        startForegroundService(new Intent(this, MenuService.class)
            .putExtra(MenuService.PORT, value).putExtra(MenuService.CODE, code.getText().toString()));
    }

    @Override protected void onStart() {
        super.onStart();
        main.post(refresh);
    }

    @Override protected void onStop() {
        main.removeCallbacks(refresh);
        super.onStop();
    }
}
