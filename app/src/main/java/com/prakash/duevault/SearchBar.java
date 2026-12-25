package com.prakash.duevault;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

class SearchBar {

    boolean open;
    String query = "";

    private final Fragment owner;
    private final String key;
    private final Runnable onChange;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable apply;

    private View header, stats, bar;
    private EditText input;
    private ChipGroup recent;
    private TextView clearRecent;
    private OnBackPressedCallback back;

    SearchBar(Fragment owner, String name, Runnable onChange) {
        this.owner = owner;
        this.key = "recent_" + name;
        this.onChange = onChange;
        this.apply = () -> {
            query = input.getText().toString();
            onChange.run();
        };
    }

    void attach(View root, int searchButtonId) {
        View button = root.findViewById(searchButtonId);
        header = (View) button.getParent();
        ViewGroup parent = (ViewGroup) header.getParent();
        int at = parent.indexOfChild(header);
        bar = LayoutInflater.from(root.getContext()).inflate(R.layout.view_search, parent, false);
        parent.addView(bar, at + 1);
        stats = parent.getChildAt(at + 2);

        ViewGroup chipRow = (ViewGroup) parent.getChildAt(at + 3);
        int side = (int) (16 * root.getResources().getDisplayMetrics().density);
        chipRow.setPaddingRelative(side, side / 2, side, side / 2);
        chipRow.setClipToPadding(false);

        input = bar.findViewById(R.id.search_input);
        recent = bar.findViewById(R.id.search_recent);
        addClearRecent(root.getContext());
        input.setText(query);
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                handler.removeCallbacks(apply);
                handler.postDelayed(apply, 200);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        input.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            remember();
            renderRecent();
            hideKeyboard();
            return true;
        });

        bar.findViewById(R.id.search_back).setOnClickListener(v -> close());
        bar.findViewById(R.id.search_clear).setOnClickListener(v -> {
            if (input.length() > 0) clear();
            else close();
        });
        button.setOnClickListener(v -> {
            open = true;
            show(true);
            renderRecent();
            input.requestFocus();
            input.post(() -> keyboard().showSoftInput(input, InputMethodManager.SHOW_IMPLICIT));
            onChange.run();
        });

        back = new OnBackPressedCallback(open) {
            @Override
            public void handleOnBackPressed() {
                close();
            }
        };
        owner.requireActivity().getOnBackPressedDispatcher()
                .addCallback(owner.getViewLifecycleOwner(), back);

        show(open);
        if (open) renderRecent();
    }

    void detach() {
        handler.removeCallbacks(apply);
        if (open) hideKeyboard();
    }

    void clear() {
        input.setText("");
        handler.removeCallbacks(apply);
        apply.run();
    }

    boolean matches(String text) {
        String haystack = normal(text);
        for (String word : normal(query).split("\\s+")) {
            if (!haystack.contains(word)) return false;
        }
        return true;
    }

    void remember() {
        String q = query.trim();
        if (q.isEmpty()) return;
        List<String> list = saved();
        list.remove(q);
        list.add(0, q);
        if (list.size() > 3) list = list.subList(0, 3);
        prefs().edit().putString(key, String.join("\n", list)).apply();
    }

    private static String normal(String s) {
        return s.toLowerCase(Locale.ROOT).replace(",", "").replace("₹", "").trim();
    }

    private void close() {
        query = input.getText().toString();
        remember();
        hideKeyboard();
        open = false;
        show(false);
        clear();
    }

    private void show(boolean searching) {
        bar.setVisibility(searching ? View.VISIBLE : View.GONE);
        header.setVisibility(searching ? View.GONE : View.VISIBLE);
        stats.setVisibility(searching ? View.GONE : View.VISIBLE);
        back.setEnabled(searching);
    }

    private void renderRecent() {
        recent.removeAllViews();
        List<String> list = saved();
        for (String q : list) {
            recentChip(q, () -> {
                input.setText(q);
                input.setSelection(input.length());
            });
        }
        clearRecent.setVisibility(list.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // Chhota text button, daayin taraf
    private void addClearRecent(Context context) {
        int dp = (int) context.getResources().getDisplayMetrics().density;
        clearRecent = new TextView(context);
        clearRecent.setText("✕ Clear recent");
        clearRecent.setTextSize(13);
        clearRecent.setTextColor(ContextCompat.getColor(context, R.color.primary));
        clearRecent.setGravity(Gravity.CENTER_VERTICAL);
        clearRecent.setPadding(8 * dp, 0, 8 * dp, 0);
        clearRecent.setVisibility(View.GONE);
        clearRecent.setOnClickListener(v -> {
            prefs().edit().remove(key).apply();
            renderRecent();
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, 48 * dp);
        params.gravity = Gravity.END;
        ((ViewGroup) bar).addView(clearRecent, params);
    }

    private void recentChip(String text, Runnable action) {
        Chip chip = new Chip(recent.getContext());
        chip.setText(text);
        chip.setOnClickListener(v -> action.run());
        recent.addView(chip);
    }

    private List<String> saved() {
        List<String> list = new ArrayList<>();
        for (String s : prefs().getString(key, "").split("\n")) {
            if (!s.isEmpty()) list.add(s);
        }
        return list;
    }

    private SharedPreferences prefs() {
        return owner.requireContext().getSharedPreferences("search", Context.MODE_PRIVATE);
    }

    private InputMethodManager keyboard() {
        return (InputMethodManager) input.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
    }

    private void hideKeyboard() {
        keyboard().hideSoftInputFromWindow(input.getWindowToken(), 0);
    }
}