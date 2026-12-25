package com.prakash.duevault;

import android.database.Cursor;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public class AnalyticsFragment extends Fragment {

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                             @Nullable Bundle state) {
        View root = inflater.inflate(R.layout.fragment_analytics, parent, false);
        load(root, inflater);
        return root;
    }

    private void load(View root, LayoutInflater inflater) {
        long received = 0, paid = 0, toReceive = 0, toPay = 0;
        int overdue = 0, week = 0, active = 0, noNoc = 0;
        Map<String, long[]> months = new LinkedHashMap<>(); // [in, out]
        SimpleDateFormat monthName = new SimpleDateFormat("MMM yyyy", Locale.ENGLISH);

        try (DueDb db = new DueDb(requireContext())) {
            for (DueDb.Due d : db.all()) {
                if (d.paid) continue;
                if (d.receive) toReceive += d.paise; else toPay += d.paise;
                if (d.dueMs == 0) continue;
                long days = d.daysLeft();
                if (days < 0) overdue++;
                else if (days <= 7) week++;
            }
            try (Cursor c = db.getReadableDatabase().rawQuery(
                    "SELECT direction, amount_paise, paid_epoch_ms FROM dues "
                            + "WHERE is_paid=1 ORDER BY paid_epoch_ms DESC", null)) {
                while (c.moveToNext()) {
                    boolean in = "RECEIVE".equals(c.getString(0));
                    long paise = c.getLong(1);
                    if (in) received += paise; else paid += paise;
                    String key = monthName.format(new Date(c.getLong(2)));
                    months.computeIfAbsent(key, k -> new long[2])[in ? 0 : 1] += paise;
                }
            }
        }

        try (LoanDb db = new LoanDb(requireContext())) {
            for (LoanDb.Loan l : db.all()) {
                if (!l.closed) active++;
                if (l.noc == null) noNoc++;
            }
        }

        long net = received - paid;
        setText(root, R.id.total_received, money(received));
        setText(root, R.id.total_paid, money(paid));
        setText(root, R.id.net_balance, (net > 0 ? "+" : "") + money(net));
        ((TextView) root.findViewById(R.id.net_balance)).setTextColor(
                ContextCompat.getColor(requireContext(), net < 0 ? R.color.pay : R.color.primary));

        setText(root, R.id.pending_receive, "Receive: " + money(toReceive));
        setText(root, R.id.pending_pay, "Pay: " + money(toPay));
        setWeight(root.findViewById(R.id.bar_receive), toReceive);
        setWeight(root.findViewById(R.id.bar_pay), toPay);

        setText(root, R.id.stat_overdue, String.valueOf(overdue));
        setText(root, R.id.stat_week, String.valueOf(week));
        setText(root, R.id.stat_loans, String.valueOf(active));
        setText(root, R.id.stat_noc, String.valueOf(noNoc));

        LinearLayout list = root.findViewById(R.id.month_list);
        int shown = 0;
        for (Map.Entry<String, long[]> month : months.entrySet()) {
            if (shown++ == 6) break;
            View row = inflater.inflate(R.layout.item_month, list, false);
            setText(row, R.id.month_name, month.getKey());
            setText(row, R.id.month_in, "In " + money(month.getValue()[0]));
            setText(row, R.id.month_out, "Out " + money(month.getValue()[1]));
            list.addView(row);
        }
        root.findViewById(R.id.month_empty).setVisibility(months.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private static void setWeight(View bar, long value) {
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) bar.getLayoutParams();
        p.weight = value;
        bar.setLayoutParams(p);
    }

    private static void setText(View root, int id, String value) {
        ((TextView) root.findViewById(id)).setText(value);
    }

    private static String money(long paise) {
        NumberFormat f = NumberFormat.getCurrencyInstance(new Locale("en", "IN"));
        int decimals = paise % 100 == 0 ? 0 : 2;
        f.setMinimumFractionDigits(decimals);
        f.setMaximumFractionDigits(decimals);
        return f.format(paise / 100.0);
    }
}