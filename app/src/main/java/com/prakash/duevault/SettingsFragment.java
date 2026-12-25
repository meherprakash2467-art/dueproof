package com.prakash.duevault;

import android.Manifest;
import android.app.TimePickerDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import java.io.File;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public class SettingsFragment extends Fragment {

    private static boolean busy;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final ActivityResultLauncher<String> notify = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> refresh());

    private final ActivityResultLauncher<String> exportFile = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("application/zip"), uri -> {
                if (uri == null) return;
                Context app = requireContext().getApplicationContext();
                background(R.id.row_export, () -> {
                    Backup.export(app, uri);
                    return "Backup created";
                }, null);
            });

    private final ActivityResultLauncher<String[]> importFile = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) askRestore(uri);
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                             @Nullable Bundle state) {
        View root = inflater.inflate(R.layout.fragment_settings, parent, false);

        row(root, R.id.row_time, "Default Reminder Time", "", "", this::pickTime);
        row(root, R.id.row_health, "Reminder Health", "Permission and battery settings",
                "Open", this::openHealth);
        // Layout mein is row ki id row_lock hi hai
        row(root, R.id.row_lock, "Test Reminder", "Sends a notification after 10 seconds",
                "Test", this::testReminder);
        row(root, R.id.row_paid, "Paid History & Restore", "View or reopen paid dues",
                "Open List", this::showPaid);
        row(root, R.id.row_share, "Share Summary Text", "Share pending dues",
                "Share", this::share);
        row(root, R.id.row_export, "Export JSON + Vault Zip", "Dues, loans and files",
                "Export Now", () -> exportFile.launch("DueProof-"
                        + new SimpleDateFormat("yyyyMMdd", Locale.ENGLISH).format(new Date()) + ".zip"));
        row(root, R.id.row_import, "Restore From Backup", "Due Proof .zip or .json",
                "Import File", () -> importFile.launch(new String[]{"*/*"}));
        row(root, R.id.row_cache, "Vault Storage", "", "Clear Cache", this::clearCache);
        row(root, R.id.row_verify, "Verify Vault Files", "Check agreement and NOC files",
                "Check", this::verify);

        Button export = root.findViewById(R.id.row_export).findViewById(R.id.row_button);
        export.setBackgroundTintList(ContextCompat.getColorStateList(requireContext(), R.color.primary));
        export.setTextColor(ContextCompat.getColor(requireContext(), R.color.on_primary));
        ((Button) root.findViewById(R.id.row_cache).findViewById(R.id.row_button))
                .setTextColor(ContextCompat.getColor(requireContext(), R.color.pay));
        return root;
    }

    @Override
    public void onResume() {
        super.onResume();
        refresh();
    }

    private void row(View root, int id, String title, String sub, String button, Runnable action) {
        View row = root.findViewById(id);
        ((TextView) row.findViewById(R.id.row_title)).setText(title);
        ((TextView) row.findViewById(R.id.row_sub)).setText(sub);
        Button b = row.findViewById(R.id.row_button);
        b.setText(button);
        b.setOnClickListener(v -> action.run());
    }

    private void refresh() {
        View root = getView();
        if (root == null) return;
        int minutes = Reminders.reminderMinutes(requireContext());
        int hour = minutes / 60, minute = minutes % 60;
        View time = root.findViewById(R.id.row_time);
        ((Button) time.findViewById(R.id.row_button)).setText(String.format(Locale.ENGLISH,
                "%d:%02d %s", hour % 12 == 0 ? 12 : hour % 12, minute, hour < 12 ? "AM" : "PM"));

        boolean allowed = NotificationManagerCompat.from(requireContext()).areNotificationsEnabled();
        TextView permission = time.findViewById(R.id.row_sub);
        permission.setText(allowed ? "Permission: OK" : "Permission: off, tap here");
        permission.setTextColor(ContextCompat.getColor(requireContext(),
                allowed ? R.color.receive : R.color.pay));
        permission.setMinHeight(allowed ? 0 : (int) (48 * getResources().getDisplayMetrics().density));
        permission.setOnClickListener(allowed ? null : v -> {
            if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS);
            else open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().getPackageName()));
        });

        TextView storage = root.findViewById(R.id.row_cache).findViewById(R.id.row_sub);
        File vault = new File(requireContext().getFilesDir(), "vault");
        File cache = requireContext().getCacheDir();
        IO.execute(() -> {
            String text = "Vault: " + sizeText(vault) + " • Cache: " + sizeText(cache);
            MAIN.post(() -> storage.setText(text));
        });
    }

    private void pickTime() {
        int now = Reminders.reminderMinutes(requireContext());
        new TimePickerDialog(requireContext(), (view, hour, minute) -> {
            Reminders.setReminderMinutes(requireContext(), hour * 60 + minute);
            refresh();
        }, now / 60, now % 60, false).show();
    }

    private void openHealth() {
        String[] options = {"Notification permission", "Exact alarm",
                "Battery optimization", "App info (Auto launch)"};
        Uri app = Uri.fromParts("package", requireContext().getPackageName(), null);
        new AlertDialog.Builder(requireContext())
                .setTitle("Reminder Health")
                .setItems(options, (dialog, i) -> {
                    if (i == 0) {
                        open(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(
                                Settings.EXTRA_APP_PACKAGE, requireContext().getPackageName()));
                    } else if (i == 1) {
                        if (Build.VERSION.SDK_INT >= 31) {
                            open(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, app));
                        } else {
                            toast("Not needed on this Android version");
                        }
                    } else if (i == 2) {
                        open(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    } else {
                        open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app));
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void testReminder() {
        if (!NotificationManagerCompat.from(requireContext()).areNotificationsEnabled()) {
            toast("Turn on notification permission first");
            return;
        }
        Reminders.test(requireContext());
        toast("Notification arrives in 10 seconds");
    }

    private void open(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            toast("This setting cannot be opened on this phone");
        }
    }

    private void showPaid() {
        Context app = requireContext().getApplicationContext();
        background(R.id.row_paid, () -> {
            List<DueDb.Due> paid = new ArrayList<>();
            try (DueDb db = new DueDb(app)) {
                for (DueDb.Due d : db.all()) if (d.paid) paid.add(d);
            }
            return paid;
        }, this::showPaidList);
    }

    private void showPaidList(List<DueDb.Due> paid) {
        if (paid.isEmpty()) {
            toast("No paid dues yet");
            return;
        }
        List<String> names = new ArrayList<>();
        for (DueDb.Due d : paid) names.add(d.title + " • " + money(d.paise));
        new AlertDialog.Builder(requireContext())
                .setTitle("Select a due to reopen")
                .setItems(names.toArray(new String[0]), (dialog, i) -> confirmReopen(paid.get(i)))
                .setNegativeButton("Close", null)
                .show();
    }

    private void confirmReopen(DueDb.Due due) {
        new AlertDialog.Builder(requireContext())
                .setMessage(due.title + " - mark as unpaid again?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reopen", (dialog, which) -> {
                    try (DueDb db = new DueDb(requireContext())) {
                        db.reopen(due.id);
                    }
                    toast("Due reopened");
                })
                .show();
    }

    private void share() {
        StringBuilder text = new StringBuilder("Due Proof: pending dues\n");
        int count = 0;
        try (DueDb db = new DueDb(requireContext())) {
            for (DueDb.Due d : db.all()) {
                if (d.paid) continue;
                text.append(d.receive ? "\nTo receive: " : "\nTo pay: ")
                        .append(d.title).append(" - ").append(money(d.paise));
                count++;
            }
        }
        if (count == 0) {
            toast("No pending dues");
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, text.toString());
        startActivity(Intent.createChooser(send, "Share"));
    }

    private void askRestore(Uri uri) {
        Context app = requireContext().getApplicationContext();
        new AlertDialog.Builder(requireContext())
                .setTitle("How do you want to restore?")
                .setMessage("Merge: keeps phone data and adds the backup.\n"
                        + "Replace: removes phone data and loads the backup.")
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Replace", (dialog, which) -> restore(app, uri, true))
                .setPositiveButton("Merge", (dialog, which) -> restore(app, uri, false))
                .show();
    }

    private void restore(Context app, Uri uri, boolean replace) {
        background(R.id.row_import, () -> {
            Backup.restore(app, uri, replace);
            Reminders.sync(app);
            return "Restore complete";
        }, null);
    }

    private void clearCache() {
        if (busy) {
            toast("Wait for the backup to finish");
            return;
        }
        File[] files = requireContext().getCacheDir().listFiles();
        if (files != null) for (File file : files) Backup.delete(file);
        toast("Cache cleared. Your data is safe.");
        refresh();
    }

    private void verify() {
        Context app = requireContext().getApplicationContext();
        background(R.id.row_verify, () -> {
            int total = 0;
            List<String> missing = new ArrayList<>();
            try (LoanDb db = new LoanDb(app)) {
                for (LoanDb.Loan l : db.all()) {
                    for (String path : new String[]{l.agreement, l.noc}) {
                        if (path == null) continue;
                        total++;
                        if (new File(app.getFilesDir(), path).length() == 0) missing.add(l.title);
                    }
                }
            }
            return new Object[]{total, missing};
        }, result -> new AlertDialog.Builder(requireContext())
                .setMessage(((List<?>) result[1]).isEmpty()
                        ? result[0] + " files checked, all present."
                        : "Missing or empty files in: " + result[1])
                .setPositiveButton("OK", null)
                .show());
    }

    // Kaam background mein; tab tak button band rehta hai.
    // String result toast ban jaata hai, baaki result "done" ko milta hai.
    private <T> void background(int rowId, Callable<T> work, Consumer<T> done) {
        if (busy) {
            toast("Another task is running");
            return;
        }
        busy = true;
        Context app = requireContext().getApplicationContext();
        View root = getView();
        Button button = root == null ? null
                : root.findViewById(rowId).findViewById(R.id.row_button);
        CharSequence label = button == null ? "" : button.getText();
        if (button != null) {
            button.setEnabled(false);
            button.setText("Wait...");
        }
        IO.execute(() -> {
            T result = null;
            boolean failed = false;
            try {
                result = work.call();
            } catch (Exception e) {
                failed = true;
            }
            T value = result;
            boolean error = failed;
            MAIN.post(() -> {
                busy = false;
                if (button != null) {
                    button.setEnabled(true);
                    button.setText(label);
                }
                if (error) {
                    Toast.makeText(app, "Something went wrong. Please try again.",
                            Toast.LENGTH_LONG).show();
                } else if (value instanceof String) {
                    Toast.makeText(app, (String) value, Toast.LENGTH_LONG).show();
                } else if (isAdded() && done != null) {
                    done.accept(value);
                }
                if (isAdded()) refresh();
            });
        });
    }

    // "—" sirf tab jab folder padha na ja sake
    private static String sizeText(File folder) {
        if (folder.isDirectory() && folder.listFiles() == null) return "—";
        long bytes = size(folder);
        if (bytes == 0) return "Empty";
        if (bytes < 1024 * 1024) return Math.max(1, bytes / 1024) + " KB";
        return String.format(Locale.ENGLISH, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static long size(File file) {
        File[] children = file.listFiles();
        if (children == null) return file.length();
        long total = 0;
        for (File child : children) total += size(child);
        return total;
    }

    private static String money(long paise) {
        NumberFormat f = NumberFormat.getCurrencyInstance(new Locale("en", "IN"));
        int decimals = paise % 100 == 0 ? 0 : 2;
        f.setMinimumFractionDigits(decimals);
        f.setMaximumFractionDigits(decimals);
        return f.format(paise / 100.0);
    }

    private void toast(String message) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
    }
}