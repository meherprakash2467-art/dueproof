package com.prakash.duevault;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.UUID;

public class DueDb extends SQLiteOpenHelper {

    public static class Due {
        long id, paise, dueMs; // dueMs 0 = no date
        String title = "", note = "";
        boolean receive = true, reminder, paid;

        long daysLeft() {
            return Math.round((dueMs - dayFromToday(0)) / 86400000.0);
        }
    }

    static long dayFromToday(int days) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.DAY_OF_MONTH, days);
        return c.getTimeInMillis();
    }

    private final Context app;

    public DueDb(Context context) {
        super(context, "duevault.db", null, 1);
        app = context.getApplicationContext();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE dues (id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "uuid TEXT NOT NULL UNIQUE, title TEXT NOT NULL, direction TEXT NOT NULL,"
                + "amount_paise INTEGER NOT NULL, due_epoch_ms INTEGER,"
                + "reminder_enabled INTEGER NOT NULL DEFAULT 0,"
                + "reminder_hour INTEGER NOT NULL DEFAULT 9,"
                + "is_paid INTEGER NOT NULL DEFAULT 0, paid_epoch_ms INTEGER,"
                + "note TEXT, updated_epoch_ms INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
    }

    List<Due> all() {
        return query(null, null);
    }

    Due get(long id) {
        List<Due> list = query("id=?", new String[]{String.valueOf(id)});
        return list.isEmpty() ? null : list.get(0);
    }

    private List<Due> query(String where, String[] args) {
        List<Due> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("dues", null, where, args, null, null,
                "is_paid, due_epoch_ms IS NULL, due_epoch_ms")) {
            while (c.moveToNext()) {
                Due d = new Due();
                d.id = c.getLong(c.getColumnIndexOrThrow("id"));
                d.title = c.getString(c.getColumnIndexOrThrow("title"));
                d.note = c.getString(c.getColumnIndexOrThrow("note"));
                d.receive = "RECEIVE".equals(c.getString(c.getColumnIndexOrThrow("direction")));
                d.paise = c.getLong(c.getColumnIndexOrThrow("amount_paise"));
                d.dueMs = c.getLong(c.getColumnIndexOrThrow("due_epoch_ms"));
                d.reminder = c.getInt(c.getColumnIndexOrThrow("reminder_enabled")) == 1;
                d.paid = c.getInt(c.getColumnIndexOrThrow("is_paid")) == 1;
                list.add(d);
            }
        }
        return list;
    }

    void save(Due d) {
        ContentValues v = new ContentValues();
        v.put("title", d.title);
        v.put("note", d.note);
        v.put("direction", d.receive ? "RECEIVE" : "PAY");
        v.put("amount_paise", d.paise);
        if (d.dueMs == 0) v.putNull("due_epoch_ms"); else v.put("due_epoch_ms", d.dueMs);
        v.put("reminder_enabled", d.reminder ? 1 : 0);
        v.put("updated_epoch_ms", System.currentTimeMillis());
        if (d.id == 0) {
            v.put("uuid", UUID.randomUUID().toString());
            getWritableDatabase().insertOrThrow("dues", null, v);
        } else {
            getWritableDatabase().update("dues", v, "id=?", new String[]{String.valueOf(d.id)});
        }
        Reminders.sync(app);
    }

    void markPaid(long id) {
        ContentValues v = new ContentValues();
        v.put("is_paid", 1);
        v.put("paid_epoch_ms", System.currentTimeMillis());
        v.put("updated_epoch_ms", System.currentTimeMillis());
        getWritableDatabase().update("dues", v, "id=?", new String[]{String.valueOf(id)});
        Reminders.sync(app);
    }

    // Paid due ko wapas kholna
    void reopen(long id) {
        ContentValues v = new ContentValues();
        v.put("is_paid", 0);
        v.putNull("paid_epoch_ms");
        v.put("updated_epoch_ms", System.currentTimeMillis());
        getWritableDatabase().update("dues", v, "id=?", new String[]{String.valueOf(id)});
        Reminders.sync(app);
    }

    // Undo ke liye poori row ki copy
    ContentValues snapshot(long id) {
        try (Cursor c = getReadableDatabase().query("dues", null, "id=?",
                new String[]{String.valueOf(id)}, null, null, null)) {
            ContentValues v = new ContentValues();
            if (c.moveToFirst()) DatabaseUtils.cursorRowToContentValues(c, v);
            return v;
        }
    }

    void putBack(ContentValues row) {
        row.put("updated_epoch_ms", System.currentTimeMillis());
        getWritableDatabase().insertWithOnConflict("dues", null, row,
                SQLiteDatabase.CONFLICT_REPLACE);
        Reminders.sync(app);
    }

    void delete(long id) {
        getWritableDatabase().delete("dues", "id=?", new String[]{String.valueOf(id)});
        Reminders.cancel(app, id);
    }
}