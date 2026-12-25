package com.prakash.duevault;

import android.app.DatePickerDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class AddDueFragment extends Fragment {

    private DueDb db;
    private DueDb.Due due = new DueDb.Due();
    private long pickedMs;

    private EditText title, amount, note;
    private MaterialButtonToggleGroup direction;
    private ChipGroup dates;
    private Chip pick;
    private MaterialCheckBox remind;

    static AddDueFragment newInstance(long id) {
        AddDueFragment f = new AddDueFragment();
        Bundle args = new Bundle();
        args.putLong("id", id);
        f.setArguments(args);
        return f;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                             @Nullable Bundle state) {
        View root = inflater.inflate(R.layout.fragment_add_due, parent, false);
        requireActivity().findViewById(R.id.bottom_nav).setVisibility(View.GONE);
        db = new DueDb(requireContext());

        title = root.findViewById(R.id.in_title);
        amount = root.findViewById(R.id.in_amount);
        note = root.findViewById(R.id.in_note);
        direction = root.findViewById(R.id.direction);
        dates = root.findViewById(R.id.dates);
        wrapDateChips();
        pick = root.findViewById(R.id.date_pick);
        remind = root.findViewById(R.id.remind);
        remind.setText("Remind me on due date at " + Reminders.timeText(requireContext()));

        long id = requireArguments().getLong("id");
        DueDb.Due saved = id == 0 ? null : db.get(id);
        if (saved != null) {
            due = saved;
            ((TextView) root.findViewById(R.id.heading)).setText("Edit Due");
            View delete = root.findViewById(R.id.btn_delete);
            delete.setVisibility(View.VISIBLE);
            delete.setOnClickListener(v -> confirmDelete());
        }

        if (state != null) {
            pickedMs = state.getLong("picked");
        } else if (saved != null) {
            title.setText(due.title);
            note.setText(due.note);
            amount.setText(BigDecimal.valueOf(due.paise, 2).stripTrailingZeros().toPlainString());
            direction.check(due.receive ? R.id.dir_receive : R.id.dir_pay);
            remind.setChecked(due.reminder);
            if (due.dueMs == 0) {
                dates.clearCheck();
            } else {
                pickedMs = due.dueMs;
                dates.check(R.id.date_pick);
            }
        }
        showPicked();

        showQuickNames(root);

        pick.setOnClickListener(v -> openDatePicker());
        root.findViewById(R.id.btn_back).setOnClickListener(v -> close());
        root.findViewById(R.id.btn_cancel).setOnClickListener(v -> close());
        root.findViewById(R.id.btn_save).setOnClickListener(v -> save());
        return root;
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putLong("picked", pickedMs);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        requireActivity().findViewById(R.id.bottom_nav).setVisibility(View.VISIBLE);
        db.close();
    }

    // Date chips ko side-scroll se nikaal kar do line mein aane do
    private void wrapDateChips() {
        ViewGroup scroll = (ViewGroup) dates.getParent();
        ViewGroup form = (ViewGroup) scroll.getParent();
        int at = form.indexOfChild(scroll);
        scroll.removeView(dates);
        form.removeViewAt(at);
        form.addView(dates, at, scroll.getLayoutParams());
        dates.setSingleLine(false);
    }

    // Chips mein aapke haal ke naam
    private void showQuickNames(View root) {
        List<DueDb.Due> all = db.all();
        Collections.sort(all, (x, y) -> Long.compare(y.id, x.id));
        Set<String> names = new LinkedHashSet<>();
        for (DueDb.Due d : all) names.add(d.title);
        names.add("Rent");
        names.add("Electricity");
        Iterator<String> next = names.iterator();
        int[] ids = {R.id.quick_rahul, R.id.quick_priya, R.id.quick_rent, R.id.quick_electricity};
        for (int id : ids) {
            Chip chip = root.findViewById(id);
            if (next.hasNext()) {
                chip.setText(next.next());
                chip.setOnClickListener(v -> title.setText(chip.getText()));
            } else {
                chip.setVisibility(View.GONE);
            }
        }
    }

    private void showPicked() {
        pick.setText(pickedMs == 0 ? "Pick Date"
                : "Date: " + new SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(new Date(pickedMs)));
    }

    private void openDatePicker() {
        Calendar c = Calendar.getInstance();
        if (pickedMs != 0) c.setTimeInMillis(pickedMs);
        DatePickerDialog dialog = new DatePickerDialog(requireContext(), (view, y, m, d) -> {
            Calendar chosen = Calendar.getInstance();
            chosen.clear();
            chosen.set(y, m, d);
            pickedMs = chosen.getTimeInMillis();
            dates.check(R.id.date_pick);
            showPicked();
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        dialog.setOnCancelListener(x -> {
            if (pickedMs == 0) dates.clearCheck();
        });
        dialog.show();
    }

    private long selectedDate() {
        int checked = dates.getCheckedChipId();
        if (checked == R.id.date_today) return DueDb.dayFromToday(0);
        if (checked == R.id.date_tomorrow) return DueDb.dayFromToday(1);
        if (checked == R.id.date_week) return DueDb.dayFromToday(7);
        if (checked == R.id.date_pick) return pickedMs;
        return 0;
    }

    private void save() {
        String name = title.getText().toString().trim();
        if (name.isEmpty()) {
            title.setError("Enter a name");
            title.requestFocus();
            return;
        }
        long paise;
        try {
            paise = new BigDecimal(amount.getText().toString().replace(",", "").trim())
                    .movePointRight(2).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            paise = 0;
        }
        if (paise <= 0 || paise > 100_000_000_000L) {
            amount.setError("Enter a valid amount");
            amount.requestFocus();
            return;
        }
        due.title = name;
        due.paise = paise;
        due.note = note.getText().toString().trim();
        due.receive = direction.getCheckedButtonId() == R.id.dir_receive;
        due.dueMs = selectedDate();
        due.reminder = remind.isChecked() && due.dueMs != 0;
        db.save(due);
        close();
    }

    private void confirmDelete() {
        new MaterialAlertDialogBuilder(requireContext())
                .setMessage("Delete this due?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    db.delete(due.id);
                    close();
                })
                .show();
    }

    private void close() {
        if (!getParentFragmentManager().isStateSaved()) getParentFragmentManager().popBackStack();
    }
}