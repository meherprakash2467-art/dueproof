package com.prakash.duevault;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class LoanDb extends SQLiteOpenHelper {

    public static class Loan {
        long id, paise;
        int years = 1;
        String title = "", lender = "", period = "", agreement, noc;
        boolean closed;
    }

    public LoanDb(Context context) {
        super(context, "vault.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE loans (id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "uuid TEXT NOT NULL UNIQUE, title TEXT NOT NULL, lender TEXT NOT NULL,"
                + "tenure_years INTEGER NOT NULL, period_label TEXT NOT NULL,"
                + "amount_paise INTEGER NOT NULL, status TEXT NOT NULL DEFAULT 'ACTIVE',"
                + "agreement_rel_path TEXT, noc_rel_path TEXT, updated_epoch_ms INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    List<Loan> all() {
        return query(null, null);
    }

    Loan get(long id) {
        List<Loan> list = query("id=?", new String[]{String.valueOf(id)});
        return list.isEmpty() ? null : list.get(0);
    }

    private List<Loan> query(String where, String[] args) {
        List<Loan> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("loans", null, where, args, null, null,
                "status, id DESC")) {
            while (c.moveToNext()) {
                Loan l = new Loan();
                l.id = c.getLong(c.getColumnIndexOrThrow("id"));
                l.title = c.getString(c.getColumnIndexOrThrow("title"));
                l.lender = c.getString(c.getColumnIndexOrThrow("lender"));
                l.years = c.getInt(c.getColumnIndexOrThrow("tenure_years"));
                l.period = c.getString(c.getColumnIndexOrThrow("period_label"));
                l.paise = c.getLong(c.getColumnIndexOrThrow("amount_paise"));
                l.closed = "CLOSED".equals(c.getString(c.getColumnIndexOrThrow("status")));
                l.agreement = c.getString(c.getColumnIndexOrThrow("agreement_rel_path"));
                l.noc = c.getString(c.getColumnIndexOrThrow("noc_rel_path"));
                list.add(l);
            }
        }
        return list;
    }

    void save(Loan l) {
        ContentValues v = new ContentValues();
        v.put("title", l.title);
        v.put("lender", l.lender);
        v.put("tenure_years", l.years);
        v.put("period_label", l.period);
        v.put("amount_paise", l.paise);
        v.put("status", l.closed ? "CLOSED" : "ACTIVE");
        v.put("agreement_rel_path", l.agreement);
        v.put("noc_rel_path", l.noc);
        v.put("updated_epoch_ms", System.currentTimeMillis());
        if (l.id == 0) {
            v.put("uuid", UUID.randomUUID().toString());
            l.id = getWritableDatabase().insertOrThrow("loans", null, v);
        } else {
            getWritableDatabase().update("loans", v, "id=?", new String[]{String.valueOf(l.id)});
        }
    }

    void delete(long id) {
        getWritableDatabase().delete("loans", "id=?", new String[]{String.valueOf(id)});
    }
}