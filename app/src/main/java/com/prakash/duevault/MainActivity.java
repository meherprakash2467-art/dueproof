package com.prakash.duevault;

import android.Manifest;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputLayout;

public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        polishScreens();

        BottomNavigationView nav = findViewById(R.id.bottom_nav);
        nav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            Fragment screen = id == R.id.nav_vault ? new VaultFragment()
                    : id == R.id.nav_analytics ? new AnalyticsFragment()
                    : id == R.id.nav_settings ? new SettingsFragment()
                    : new HomeFragment();
            // Peeche wale tab par: right se left. Aage wale par: left se right.
            boolean back = order(id) < order(nav.getSelectedItemId());
            getSupportFragmentManager().beginTransaction()
                    .setCustomAnimations(back ? R.anim.in_from_right : R.anim.in_from_left,
                            back ? R.anim.out_to_left : R.anim.out_to_right)
                    .replace(R.id.container, screen)
                    .commit();
            return true;
        });
        nav.setOnItemReselectedListener(item -> { });

        if (savedInstanceState == null) {
            show(new HomeFragment());
            // Android 13+ par notification ki permission maango
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            }
        }
    }

    // Screen bante hi: Home par logo + naam, Add Loan par Period hint
    private void polishScreens() {
        getSupportFragmentManager().registerFragmentLifecycleCallbacks(
                new FragmentManager.FragmentLifecycleCallbacks() {
                    @Override
                    public void onFragmentViewCreated(@NonNull FragmentManager manager,
                            @NonNull Fragment screen, @NonNull View view, Bundle state) {
                        if (screen instanceof HomeFragment) showBrand(view);
                        if (screen instanceof AddLoanFragment) showPeriodHint(view);
                    }
                }, false);
    }

    private void showBrand(View root) {
        View search = root.findViewById(R.id.btn_search);
        if (!(search.getParent() instanceof LinearLayout)) return;
        LinearLayout header = (LinearLayout) search.getParent();
        // Purana khaali/adhoora title chhupao
        for (int i = 0; i < header.getChildCount(); i++) {
            View child = header.getChildAt(i);
            if (child != search && child instanceof TextView && !(child instanceof Button)) {
                child.setVisibility(View.GONE);
            }
        }
        int dp = (int) getResources().getDisplayMetrics().density;
        TextView title = new TextView(this);
        title.setText("DueProof");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(MaterialColors.getColor(title,
                com.google.android.material.R.attr.colorOnSurface));
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setMinHeight(48 * dp);
        Drawable logo = ContextCompat.getDrawable(this, R.mipmap.app_icon);
        logo.setBounds(0, 0, 32 * dp, 32 * dp);
        title.setCompoundDrawablesRelative(logo, null, null, null);
        title.setCompoundDrawablePadding(10 * dp);

        header.setGravity(Gravity.CENTER_VERTICAL);
        // Weight 1: Search button daayin taraf rahta hai
        header.addView(title, 0, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        if (header.getPaddingStart() == 0 && ((View) header.getParent()).getPaddingStart() == 0) {
            header.setPaddingRelative(16 * dp, header.getPaddingTop(),
                    16 * dp, header.getPaddingBottom());
        }
    }

    private static void showPeriodHint(View root) {
        EditText period = root.findViewById(R.id.loan_in_period);
        ViewParent box = period.getParent().getParent();
        if (box instanceof TextInputLayout) {
            ((TextInputLayout) box).setHint("Period (2024-27)");
        } else {
            period.setHint("Period (2024-27)");
        }
    }

    // App band/minimize hote hi reminders set ho jaate hain
    @Override
    protected void onStop() {
        super.onStop();
        Reminders.sync(this);
    }

    // Text box ke bahar tap = keyboard band
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            View focused = getCurrentFocus();
            if (focused instanceof EditText
                    && !keepsKeyboard(getWindow().getDecorView(), event)) {
                focused.clearFocus();
                InputMethodManager keyboard =
                        (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                keyboard.hideSoftInputFromWindow(focused.getWindowToken(), 0);
            }
        }
        return super.dispatchTouchEvent(event);
    }

    // Text box ya search ke ✕ par tap ho to keyboard khula rahe
    private static boolean keepsKeyboard(View view, MotionEvent event) {
        if (!view.isShown()) return false;
        int[] at = new int[2];
        view.getLocationOnScreen(at);
        float x = event.getRawX(), y = event.getRawY();
        if (x < at[0] || x > at[0] + view.getWidth()
                || y < at[1] || y > at[1] + view.getHeight()) return false;
        if (view instanceof EditText || view.getId() == R.id.search_clear) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (keepsKeyboard(group.getChildAt(i), event)) return true;
            }
        }
        return false;
    }

    private static int order(int id) {
        if (id == R.id.nav_vault) return 1;
        if (id == R.id.nav_analytics) return 2;
        if (id == R.id.nav_settings) return 3;
        return 0;
    }

    private void show(Fragment screen) {
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.container, screen)
                .commit();
    }
}