package com.prakash.duevault;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class Backup {

    static void export(Context app, Uri uri) throws Exception {
        try (DueDb dues = new DueDb(app); LoanDb loans = new LoanDb(app)) {
            JSONObject data = new JSONObject();
            data.put("version", 1);
            data.put("dues", dump(dues.getReadableDatabase(), "dues"));
            data.put("loans", dump(loans.getReadableDatabase(), "loans"));
            try (ZipOutputStream zip = new ZipOutputStream(
                    app.getContentResolver().openOutputStream(uri))) {
                zip.putNextEntry(new ZipEntry("backup.json"));
                zip.write(data.toString().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
                for (LoanDb.Loan l : loans.all()) {
                    add(app, zip, l.agreement);
                    add(app, zip, l.noc);
                }
            }
        }
    }

    private static void add(Context app, ZipOutputStream zip, String path) throws IOException {
        if (path == null) return;
        File file = new File(app.getFilesDir(), path);
        if (!file.isFile()) return;
        zip.putNextEntry(new ZipEntry(path));
        Files.copy(file.toPath(), zip);
        zip.closeEntry();
    }

    private static JSONArray dump(SQLiteDatabase db, String table) throws Exception {
        JSONArray rows = new JSONArray();
        try (Cursor c = db.query(table, null, null, null, null, null, null)) {
            while (c.moveToNext()) {
                JSONObject row = new JSONObject();
                for (int i = 0; i < c.getColumnCount(); i++) {
                    Object value;
                    if (c.isNull(i)) value = JSONObject.NULL;
                    else if (c.getType(i) == Cursor.FIELD_TYPE_INTEGER) value = c.getLong(i);
                    else value = c.getString(i);
                    row.put(c.getColumnName(i), value);
                }
                rows.put(row);
            }
        }
        return rows;
    }

    static void restore(Context app, Uri uri, boolean replace) throws Exception {
        File stage = new File(app.getCacheDir(), "restore");
        delete(stage);
        if (!stage.mkdirs()) throw new IOException("stage");
        try {
            boolean zip;
            File json = new File(stage, "backup.json");
            try (InputStream in = new BufferedInputStream(app.getContentResolver().openInputStream(uri))) {
                in.mark(2);
                zip = in.read() == 'P' && in.read() == 'K';
                in.reset();
                if (zip) unzip(in, stage);
                else Files.copy(in, json.toPath());
            }
            JSONObject data = new JSONObject(
                    new String(Files.readAllBytes(json.toPath()), StandardCharsets.UTF_8));
            JSONArray dueRows = data.getJSONArray("dues");
            JSONArray loanRows = data.getJSONArray("loans");
            try (DueDb dues = new DueDb(app); LoanDb loans = new LoanDb(app)) {
                merge(app, dues.getWritableDatabase(), "dues", dueRows, replace, stage);
                merge(app, loans.getWritableDatabase(), "loans", loanRows, replace, stage);
                if (replace && zip) removeUnused(app, loans);
            }
        } finally {
            delete(stage);
        }
    }

    private static void unzip(InputStream in, File stage) throws IOException {
        String base = stage.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                File out = new File(stage, entry.getName());
                // Zip ke andar se bahar likhne wali entry reject
                if (!out.getCanonicalPath().startsWith(base)) throw new IOException("bad zip");
                if (entry.isDirectory()) continue;
                out.getParentFile().mkdirs();
                try (OutputStream o = new FileOutputStream(out)) {
                    byte[] buffer = new byte[8192];
                    int n;
                    while ((n = zip.read(buffer)) > 0) o.write(buffer, 0, n);
                }
            }
        }
    }

    private static void merge(Context app, SQLiteDatabase db, String table, JSONArray rows,
                              boolean replace, File stage) throws Exception {
        Set<String> columns;
        try (Cursor c = db.query(table, null, null, null, null, null, null, "0")) {
            columns = new HashSet<>(Arrays.asList(c.getColumnNames()));
        }
        columns.remove("id");
        columns.remove("agreement_rel_path");
        columns.remove("noc_rel_path");

        db.beginTransaction();
        try {
            if (replace) db.delete(table, null, null);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                ContentValues v = new ContentValues();
                for (Iterator<String> keys = row.keys(); keys.hasNext(); ) {
                    String key = keys.next();
                    if (!columns.contains(key)) continue;
                    Object value = row.get(key);
                    if (value == JSONObject.NULL) v.putNull(key);
                    else if (value instanceof Number) v.put(key, ((Number) value).longValue());
                    else v.put(key, value.toString());
                }
                long id = 0, localTime = 0;
                try (Cursor c = db.query(table, new String[]{"id", "updated_epoch_ms"}, "uuid=?",
                        new String[]{row.getString("uuid")}, null, null, null)) {
                    if (c.moveToFirst()) {
                        id = c.getLong(0);
                        localTime = c.getLong(1);
                    }
                }
                // Phone wala record naya hai to use mat badlo
                if (id != 0 && localTime > row.optLong("updated_epoch_ms")) continue;
                if (id == 0) id = db.insertOrThrow(table, null, v);
                else db.update(table, v, "id=?", new String[]{String.valueOf(id)});

                if (table.equals("loans")) {
                    attach(app, db, id, row, "agreement_rel_path", stage);
                    attach(app, db, id, row, "noc_rel_path", stage);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static void attach(Context app, SQLiteDatabase db, long id, JSONObject row,
                               String column, File stage) throws Exception {
        if (row.isNull(column)) return;
        File source = new File(stage, row.getString(column));
        if (!source.getCanonicalPath().startsWith(stage.getCanonicalPath() + File.separator)
                || !source.isFile()) return;
        String path = "vault/loan_" + id + "/" + source.getName();
        File target = new File(app.getFilesDir(), path);
        target.getParentFile().mkdirs();
        Files.copy(source.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        ContentValues v = new ContentValues();
        v.put(column, path);
        db.update("loans", v, "id=?", new String[]{String.valueOf(id)});
    }

    private static void removeUnused(Context app, LoanDb loans) {
        Set<File> used = new HashSet<>();
        for (LoanDb.Loan l : loans.all()) {
            if (l.agreement != null) used.add(new File(app.getFilesDir(), l.agreement));
            if (l.noc != null) used.add(new File(app.getFilesDir(), l.noc));
        }
        File[] folders = new File(app.getFilesDir(), "vault").listFiles();
        if (folders == null) return;
        for (File folder : folders) {
            File[] files = folder.listFiles();
            if (files == null) continue;
            for (File file : files) if (!used.contains(file)) file.delete();
        }
    }

    static void delete(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }
}