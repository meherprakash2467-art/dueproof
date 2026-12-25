package com.prakash.duevault;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class HomeFragment extends Fragment {

    private final List<DueDb.Due> shown = new ArrayList<>();
    private final DueAdapter adapter = new DueAdapter();
    private final SearchBar search = new SearchBar(this, "home", this::refresh);
    private DueDb db;
    private View root;
    private int filter = R.id.chip_all;
    private boolean opening;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                             @Nullable Bundle state) {
        return inflater.inflate(R.layout.fragment_home, parent, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        root = view;
        db = new DueDb(requireContext());
        opening = false;

        RecyclerView list = root.findViewById(R.id.list);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(adapter);
        new ItemTouchHelper(new Swipe()).attachToRecyclerView(list);

        ChipGroup chips = root.findViewById(R.id.chips);
        chips.setOnCheckedStateChangeListener((group, ids) -> {
            if (!ids.isEmpty()) {
                filter = ids.get(0);
                refresh();
            }
        });

        root.findViewById(R.id.btn_add).setOnClickListener(v -> openDue(0));
        search.attach(root, R.id.btn_search);
        refresh();
    }

    @Override
    public void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        search.detach();
        db.close();
        root = null;
    }

    private void openDue(long id) {
        if (!isAdded() || opening || getParentFragmentManager().isStateSaved()) return;
        opening = true;
        search.remember();
        getParentFragmentManager().beginTransaction()
                .setCustomAnimations(R.anim.zoom_in, R.anim.screen_out,
                        R.anim.screen_in, R.anim.zoom_out)
                .replace(R.id.container, AddDueFragment.newInstance(id))
                .addToBackStack(null)
                .commit();
    }

    // Card thoda bada hota hai, phir screen zoom hokar khulti hai
    private void flip(View card, long id) {
        card.animate().scaleX(1.06f).scaleY(1.06f).setDuration(90).withEndAction(() -> {
            card.setScaleX(1f);
            card.setScaleY(1f);
            openDue(id);
        }).start();
    }

    private void markPaid(DueDb.Due d) {
        ContentValues old = db.snapshot(d.id);
        db.markPaid(d.id);
        refresh();
        offerUndo(d.title + " marked as paid", old);
    }

    private void offerUndo(String message, ContentValues old) {
        if (root == null) return;
        Context app = requireContext().getApplicationContext();
        Snackbar bar = Snackbar.make(root, message, Snackbar.LENGTH_LONG);
        View add = root.findViewById(R.id.btn_add);
        if (add.getVisibility() == View.VISIBLE) bar.setAnchorView(add);
        bar.setAction("Undo", v -> {
            try (DueDb store = new DueDb(app)) {
                store.putBack(old);
            }
            refresh();
        }).show();
    }

    // Left swipe: aage badhao ya delete
    private void leftOptions(DueDb.Due d) {
        String[] options = d.paid ? new String[]{"Delete"}
                : new String[]{"Snooze 1 day", "Snooze 7 days", "Delete"};
        new AlertDialog.Builder(requireContext())
                .setTitle(d.title)
                .setItems(options, (dialog, i) -> {
                    ContentValues old = db.snapshot(d.id);
                    if (options[i].equals("Delete")) {
                        db.delete(d.id);
                        refresh();
                        offerUndo(d.title + " deleted", old);
                    } else {
                        Calendar c = Calendar.getInstance();
                        c.setTimeInMillis(Math.max(d.dueMs, DueDb.dayFromToday(0)));
                        c.add(Calendar.DAY_OF_MONTH, i == 0 ? 1 : 7);
                        d.dueMs = c.getTimeInMillis();
                        db.save(d);
                        refresh();
                        offerUndo(d.title + " snoozed", old);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private class Swipe extends ItemTouchHelper.SimpleCallback {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Swipe() {
            super(0, ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT);
        }

        @Override
        public boolean onMove(@NonNull RecyclerView list, @NonNull RecyclerView.ViewHolder a,
                              @NonNull RecyclerView.ViewHolder b) {
            return false;
        }

        @Override
        public int getSwipeDirs(@NonNull RecyclerView list, @NonNull RecyclerView.ViewHolder h) {
            int at = h.getBindingAdapterPosition();
            boolean paid = at >= 0 && at < shown.size() && shown.get(at).paid;
            return paid ? ItemTouchHelper.LEFT : ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT;
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder h, int direction) {
            int at = h.getBindingAdapterPosition();
            if (at < 0 || at >= shown.size()) return;
            DueDb.Due d = shown.get(at);
            // Card ko wapas jagah par lao
            adapter.notifyItemChanged(at);
            if (direction == ItemTouchHelper.RIGHT) markPaid(d);
            else leftOptions(d);
        }

        @Override
        public void onChildDraw(@NonNull Canvas canvas, @NonNull RecyclerView list,
                                @NonNull RecyclerView.ViewHolder h, float dx, float dy,
                                int state, boolean active) {
            View card = h.itemView;
            float density = card.getResources().getDisplayMetrics().density;
            if (dx != 0) {
                paint.setColor(ContextCompat.getColor(card.getContext(),
                        dx > 0 ? R.color.receive : R.color.pay));
                paint.setTextSize(15 * density);
                paint.setFakeBoldText(true);
                paint.setTextAlign(dx > 0 ? Paint.Align.LEFT : Paint.Align.RIGHT);
                float x = dx > 0 ? card.getLeft() + 8 * density : card.getRight() - 8 * density;
                canvas.drawText(dx > 0 ? "✓ Mark Paid" : "Snooze / Delete", x,
                        card.getTop() + card.getHeight() / 2f, paint);
            }
            super.onChildDraw(canvas, list, h, dx, dy, state, active);
        }
    }

    private void refresh() {
        if (root == null) return;
        long receive = 0, pay = 0;
        int today = 0;
        shown.clear();
        for (DueDb.Due d : db.all()) {
            if (!d.paid) {
                if (d.receive) receive += d.paise; else pay += d.paise;
                if (d.dueMs != 0 && d.daysLeft() == 0) today++;
            }
            if (matches(d) && search.matches(searchText(d))) shown.add(d);
        }
        setText(R.id.total_receive, money(receive));
        setText(R.id.total_pay, money(pay));
        setText(R.id.total_today, String.valueOf(today));
        root.findViewById(R.id.btn_add).setVisibility(search.open ? View.GONE : View.VISIBLE);

        TextView empty = root.findViewById(R.id.empty);
        boolean searched = !search.query.trim().isEmpty();
        empty.setText(searched ? "No matching records\n\nClear" : "No dues yet");
        empty.setOnClickListener(searched ? v -> search.clear() : null);
        empty.setClickable(searched);
        empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private static String searchText(DueDb.Due d) {
        return d.title + " " + (d.note == null ? "" : d.note)
                + (d.receive ? " to receive lena milna " : " to pay dena ")
                + dueLabel(d) + (d.paid ? "" : " unpaid ")
                + BigDecimal.valueOf(d.paise, 2).stripTrailingZeros().toPlainString();
    }

    private boolean matches(DueDb.Due d) {
        if (filter == R.id.chip_paid) return d.paid;
        if (filter == R.id.chip_due) return !d.paid && d.dueMs != 0 && d.daysLeft() <= 0;
        if (filter == R.id.chip_receive) return !d.paid && d.receive;
        if (filter == R.id.chip_pay) return !d.paid && !d.receive;
        return true;
    }

    private void setText(int id, String value) {
        ((TextView) root.findViewById(id)).setText(value);
    }

    private static String money(long paise) {
        NumberFormat f = NumberFormat.getCurrencyInstance(new Locale("en", "IN"));
        int decimals = paise % 100 == 0 ? 0 : 2;
        f.setMinimumFractionDigits(decimals);
        f.setMaximumFractionDigits(decimals);
        return f.format(paise / 100.0);
    }

    private static String dueLabel(DueDb.Due d) {
        if (d.paid) return "Paid";
        if (d.dueMs == 0) return "No date";
        long days = d.daysLeft();
        if (days < 0) return "Overdue";
        if (days == 0) return "Due Today";
        return new SimpleDateFormat("dd MMM", Locale.ENGLISH).format(new Date(d.dueMs));
    }

    private class DueAdapter extends RecyclerView.Adapter<Holder> {
        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_due, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            DueDb.Due d = shown.get(position);
            h.avatar.setText(d.title.substring(0, 1).toUpperCase(Locale.ROOT));
            h.name.setText(d.title);
            String info = d.receive ? "To receive" : "To pay";
            if (d.note != null && !d.note.isEmpty()) info += " • Note: " + d.note;
            h.info.setText(info);
            h.amount.setText((d.receive ? "+" : "-") + money(d.paise));
            h.amount.setTextColor(ContextCompat.getColor(h.itemView.getContext(),
                    d.receive ? R.color.receive : R.color.pay));
            h.badge.setText(dueLabel(d));
            ((TextView) h.itemView.findViewById(R.id.reminder_text)).setText(
                    d.reminder && !d.paid
                            ? "Reminder: " + Reminders.timeText(h.itemView.getContext())
                            : "No reminder");
            h.paid.setEnabled(!d.paid);
            h.paid.setText(d.paid ? "Paid" : "Mark Paid");
            h.paid.setOnClickListener(v -> markPaid(d));
            h.itemView.setScaleX(1f);
            h.itemView.setScaleY(1f);
            h.itemView.setOnClickListener(v -> flip(v, d.id));
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }
    }

    private static class Holder extends RecyclerView.ViewHolder {
        final TextView avatar, name, info, amount, badge, paid;

        Holder(View v) {
            super(v);
            avatar = v.findViewById(R.id.avatar);
            name = v.findViewById(R.id.name);
            info = v.findViewById(R.id.info);
            amount = v.findViewById(R.id.amount);
            badge = v.findViewById(R.id.badge);
            paid = v.findViewById(R.id.btn_paid);
        }
    }
}