package com.prakash.duevault;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.ChipGroup;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class VaultFragment extends Fragment {

    private final List<LoanDb.Loan> shown = new ArrayList<>();
    private final LoanAdapter adapter = new LoanAdapter();
    private final SearchBar search = new SearchBar(this, "vault", this::refresh);
    private LoanDb db;
    private View root;
    private int filter = R.id.loan_all;
    private boolean opening;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                             @Nullable Bundle state) {
        return inflater.inflate(R.layout.fragment_vault, parent, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        root = view;
        db = new LoanDb(requireContext());
        opening = false;

        RecyclerView list = root.findViewById(R.id.loan_list);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(adapter);

        ChipGroup chips = root.findViewById(R.id.loan_chips);
        chips.setOnCheckedStateChangeListener((group, ids) -> {
            if (!ids.isEmpty()) {
                filter = ids.get(0);
                refresh();
            }
        });

        root.findViewById(R.id.btn_add_loan).setOnClickListener(v -> openLoan(0));
        search.attach(root, R.id.btn_loan_search);
        refresh();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        search.detach();
        db.close();
        root = null;
    }

    private void openLoan(long id) {
        if (!isAdded() || opening || getParentFragmentManager().isStateSaved()) return;
        opening = true;
        search.remember();
        getParentFragmentManager().beginTransaction()
                .setCustomAnimations(R.anim.zoom_in, R.anim.screen_out,
                        R.anim.screen_in, R.anim.zoom_out)
                .replace(R.id.container, AddLoanFragment.newInstance(id))
                .addToBackStack(null)
                .commit();
    }

    private void flip(View card, long id) {
        card.animate().scaleX(1.06f).scaleY(1.06f).setDuration(90).withEndAction(() -> {
            card.setScaleX(1f);
            card.setScaleY(1f);
            openLoan(id);
        }).start();
    }

    private void refresh() {
        if (root == null) return;
        int active = 0, closed = 0, noc = 0;
        shown.clear();
        for (LoanDb.Loan l : db.all()) {
            if (l.closed) closed++; else active++;
            if (l.noc != null) noc++;
            boolean match = filter == R.id.loan_active ? !l.closed
                    : filter == R.id.loan_closed ? l.closed
                    : filter != R.id.loan_missing || l.noc == null;
            if (match && search.matches(searchText(l))) shown.add(l);
        }
        setText(R.id.count_active, active);
        setText(R.id.count_closed, closed);
        setText(R.id.count_noc, noc);

        TextView empty = root.findViewById(R.id.loan_empty);
        boolean searched = !search.query.trim().isEmpty();
        empty.setText(searched ? "No matching records\n\nClear" : "No loans yet");
        empty.setOnClickListener(searched ? v -> search.clear() : null);
        empty.setClickable(searched);
        empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private static String searchText(LoanDb.Loan l) {
        return l.title + " " + l.lender + " " + l.period + " " + l.years + " yrs "
                + (l.closed ? "closed " : "active ")
                + (l.noc != null ? "noc ready " : "noc pending missing ")
                + (l.agreement != null ? "agreement saved " : "agreement pending ")
                + BigDecimal.valueOf(l.paise, 2).stripTrailingZeros().toPlainString();
    }

    private void setText(int id, int value) {
        ((TextView) root.findViewById(id)).setText(String.valueOf(value));
    }

    private static String money(long paise) {
        NumberFormat f = NumberFormat.getCurrencyInstance(new Locale("en", "IN"));
        int decimals = paise % 100 == 0 ? 0 : 2;
        f.setMinimumFractionDigits(decimals);
        f.setMaximumFractionDigits(decimals);
        return f.format(paise / 100.0);
    }

    private class LoanAdapter extends RecyclerView.Adapter<Holder> {
        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_loan, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            LoanDb.Loan l = shown.get(position);
            h.title.setText(l.title + (l.closed ? " • Closed" : " • Active"));
            String info = l.lender + " • " + l.years + (l.years == 1 ? " yr" : " yrs");
            if (!l.period.isEmpty()) info += " (" + l.period + ")";
            h.info.setText(info);
            h.amount.setText(money(l.paise));
            h.badge.setText(l.noc != null ? "NOC Ready" : "NOC Pending");
            h.badge.setTextColor(ContextCompat.getColor(h.itemView.getContext(),
                    l.noc != null ? R.color.receive : R.color.today));
            h.files.setText("Agreement: " + (l.agreement != null ? "1 file" : "Pending")
                    + " • NOC: " + (l.noc != null ? "1 file" : "Pending"));
            h.itemView.setScaleX(1f);
            h.itemView.setScaleY(1f);
            h.itemView.setOnClickListener(v -> flip(v, l.id));
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }
    }

    private static class Holder extends RecyclerView.ViewHolder {
        final TextView title, info, amount, badge, files;

        Holder(View v) {
            super(v);
            title = v.findViewById(R.id.loan_title);
            info = v.findViewById(R.id.loan_info);
            amount = v.findViewById(R.id.loan_amount);
            badge = v.findViewById(R.id.loan_badge);
            files = v.findViewById(R.id.loan_files);
        }
    }
}