package com.prakash.duevault;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.webkit.MimeTypeMap;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.textfield.TextInputLayout;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;

public class AddLoanFragment extends Fragment {

    private static final String[] TYPES = {"image/*", "application/pdf"};

    private Uri agreementUri, nocUri;
    private LoanDb db;
    private LoanDb.Loan loan = new LoanDb.Loan();
    private EditText title, lender, amount, years, period;
    private MaterialButtonToggleGroup status;

    private final ActivityResultLauncher<String[]> pickAgreement = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    agreementUri = uri;
                    showFiles();
                }
            });

    private final ActivityResultLauncher<String[]> pickNoc = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    nocUri = uri;
                    showFiles();
                }
            });

    static AddLoanFragment newInstance(long id) {
        AddLoanFragment f = new AddLoanFragment();
        Bundle args = new Bundle();
        args.putLong("id", id);
        f.setArguments(args);
        return f;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                             @Nullable Bundle state) {
        View root = inflater.inflate(R.layout.fragment_add_loan, parent, false);
        requireActivity().findViewById(R.id.bottom_nav).setVisibility(View.GONE);
        db = new LoanDb(requireContext());

        title = root.findViewById(R.id.loan_in_title);
        lender = root.findViewById(R.id.loan_in_lender);
        amount = root.findViewById(R.id.loan_in_amount);
        years = root.findViewById(R.id.loan_in_years);
        period = root.findViewById(R.id.loan_in_period);
        status = root.findViewById(R.id.loan_status);

        long id = requireArguments().getLong("id");
        LoanDb.Loan saved = id == 0 ? null : db.get(id);
        if (saved != null) {
            loan = saved;
            ((TextView) root.findViewById(R.id.loan_heading)).setText("Edit Loan");
            View delete = root.findViewById(R.id.loan_delete);
            delete.setVisibility(View.VISIBLE);
            delete.setOnClickListener(v -> confirmDelete());
        }

        if (state != null) {
            String a = state.getString("agreement"), n = state.getString("noc");
            agreementUri = a == null ? null : Uri.parse(a);
            nocUri = n == null ? null : Uri.parse(n);
        } else if (saved != null) {
            title.setText(loan.title);
            lender.setText(loan.lender);
            amount.setText(BigDecimal.valueOf(loan.paise, 2).stripTrailingZeros().toPlainString());
            years.setText(String.valueOf(loan.years));
            period.setText(loan.period);
            status.check(loan.closed ? R.id.status_closed : R.id.status_active);
        }

        root.findViewById(R.id.pick_agreement).setOnClickListener(v -> pickAgreement.launch(TYPES));
        root.findViewById(R.id.pick_noc).setOnClickListener(v -> pickNoc.launch(TYPES));
        root.findViewById(R.id.open_agreement).setOnClickListener(v -> open(loan.agreement));
        root.findViewById(R.id.open_noc).setOnClickListener(v -> open(loan.noc));
        root.findViewById(R.id.loan_back).setOnClickListener(v -> close());
        root.findViewById(R.id.loan_save).setOnClickListener(this::save);
        return root;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        showFiles();
    }

    // onStart mein, taaki MainActivity wale purane hint ke baad yahi lage
    @Override
    public void onStart() {
        super.onStart();
        View root = requireView();
        hint(title, "Loan title (e.g., Bike Loan)");
        hint(lender, "Finance / Lender name (e.g., HDFC Finance)");
        hint(amount, "Total loan amount (₹)");
        hint(years, "Tenure in years (e.g., 3)");
        hint(period, "Total loan period (e.g., 2024–2027)");
        text(root, R.id.status_active, "Active");
        text(root, R.id.status_closed, "Closed");
        text(root, R.id.open_agreement, "View Agreement");
        text(root, R.id.open_noc, "View NOC");
        text(root, R.id.loan_save, "Save Loan");
        if (loan.id != 0) text(root, R.id.loan_delete, "Delete Loan");
    }

    private static void hint(EditText field, String value) {
        ViewParent box = field.getParent().getParent();
        if (box instanceof TextInputLayout) {
            ((TextInputLayout) box).setHint(value);
        } else {
            field.setHint(value);
        }
    }

    private static void text(View root, int id, String value) {
        // Icon button ho to chhod do, warna app crash ho jayega
        View view = root.findViewById(id);
        if (view instanceof TextView) ((TextView) view).setText(value);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        if (agreementUri != null) out.putString("agreement", agreementUri.toString());
        if (nocUri != null) out.putString("noc", nocUri.toString());
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        requireActivity().findViewById(R.id.bottom_nav).setVisibility(View.VISIBLE);
        db.close();
    }

    private void showFiles() {
        View root = getView();
        if (root == null) return;
        show(root, R.id.text_agreement, R.id.pick_agreement, R.id.open_agreement,
                "Agreement", loan.agreement, agreementUri);
        show(root, R.id.text_noc, R.id.pick_noc, R.id.open_noc, "NOC", loan.noc, nocUri);
    }

    private void show(View root, int textId, int pickId, int openId, String name,
                      String path, Uri picked) {
        String file = picked != null ? fileName(picked)
                : path != null ? savedName(path) : null;
        text(root, textId, name + ": " + (file == null ? "Not added" : file));
        text(root, pickId, file == null ? "Select " + name : "Replace");
        root.findViewById(openId).setVisibility(path != null ? View.VISIBLE : View.GONE);
    }

    private String fileName(Uri uri) {
        try (Cursor c = requireContext().getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (Exception ignored) {
            // Naam na mile to neeche wala text dikhega
        }
        return "Selected file";
    }

    // Purani files ka naam save nahi tha, unke liye type dikhta hai
    private String savedName(String path) {
        return requireContext().getSharedPreferences("file_names", Context.MODE_PRIVATE)
                .getString(path, "Saved file" + path.substring(path.lastIndexOf('.')));
    }

    private void save(View button) {
        String name = title.getText().toString().trim();
        String bank = lender.getText().toString().trim();
        if (name.isEmpty()) {
            title.setError("Enter the loan title");
            return;
        }
        if (bank.isEmpty()) {
            lender.setError("Enter the finance or lender name");
            return;
        }
        long paise;
        int tenure;
        try {
            paise = new BigDecimal(amount.getText().toString().trim())
                    .movePointRight(2).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            paise = 0;
        }
        try {
            tenure = Integer.parseInt(years.getText().toString().trim());
        } catch (NumberFormatException e) {
            tenure = 0;
        }
        if (paise <= 0 || paise > 100_000_000_000L) {
            amount.setError("Enter a valid amount");
            return;
        }
        if (tenure < 1 || tenure > 40) {
            years.setError("Enter 1 to 40 years");
            return;
        }
        loan.title = name;
        loan.lender = bank;
        loan.paise = paise;
        loan.years = tenure;
        loan.period = period.getText().toString().trim();
        loan.closed = status.getCheckedButtonId() == R.id.status_closed;

        button.setEnabled(false);
        Context app = requireContext().getApplicationContext();
        LoanDb.Loan target = loan;
        Uri newAgreement = agreementUri, newNoc = nocUri;
        String agreementName = newAgreement == null ? null : fileName(newAgreement);
        String nocName = newNoc == null ? null : fileName(newNoc);
        // File copy background mein, taaki screen na atke
        new Thread(() -> {
            boolean ok = true;
            try (LoanDb store = new LoanDb(app)) {
                store.save(target);
                String oldAgreement = target.agreement, oldNoc = target.noc;
                if (newAgreement != null) {
                    target.agreement = copy(app, newAgreement, target.id, "agreement");
                }
                if (newNoc != null) {
                    target.noc = copy(app, newNoc, target.id, "noc");
                }
                store.save(target);
                SharedPreferences.Editor names = app
                        .getSharedPreferences("file_names", Context.MODE_PRIVATE).edit();
                if (newAgreement != null) names.putString(target.agreement, agreementName);
                if (newNoc != null) names.putString(target.noc, nocName);
                names.apply();
                if (newAgreement != null) remove(app, oldAgreement);
                if (newNoc != null) remove(app, oldNoc);
            } catch (Exception e) {
                ok = false;
            }
            boolean success = ok;
            button.post(() -> {
                button.setEnabled(true);
                if (!success) {
                    Toast.makeText(app, "Could not save completely. Please try again.",
                            Toast.LENGTH_LONG).show();
                } else if (isAdded()) {
                    close();
                }
            });
        }).start();
    }

    private static String copy(Context app, Uri uri, long id, String kind) throws IOException {
        String mime = app.getContentResolver().getType(uri);
        boolean image = mime != null && mime.startsWith("image/");
        String ext = image ? "jpg" : MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
        String path = "vault/loan_" + id + "/" + kind + "_" + System.currentTimeMillis()
                + "." + (ext == null ? "bin" : ext);
        File file = new File(app.getFilesDir(), path);
        File folder = file.getParentFile();
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("folder");
        if (image) {
            try {
                compress(app, uri, file);
            } catch (IOException e) {
                file.delete();
                throw e;
            }
            return path;
        }
        try (InputStream in = app.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(file)) {
            if (in == null) throw new IOException("input");
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
        } catch (IOException e) {
            file.delete();
            throw e;
        }
        return path;
    }

    // Photo ko max 1600px JPEG banata hai
    private static void compress(Context app, Uri uri, File file) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = app.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, options);
        }
        int longest = Math.max(options.outWidth, options.outHeight);
        if (longest <= 0) throw new IOException("image");
        options.inSampleSize = 1;
        while (longest / (options.inSampleSize * 2) >= 1600) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        Bitmap source;
        try (InputStream in = app.getContentResolver().openInputStream(uri)) {
            source = BitmapFactory.decodeStream(in, null, options);
        }
        if (source == null) throw new IOException("image");

        Matrix matrix = new Matrix();
        float scale = Math.min(1f, 1600f / Math.max(source.getWidth(), source.getHeight()));
        matrix.postScale(scale, scale);
        try (InputStream in = app.getContentResolver().openInputStream(uri)) {
            int turn = new ExifInterface(in).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (turn == ExifInterface.ORIENTATION_ROTATE_90) matrix.postRotate(90);
            else if (turn == ExifInterface.ORIENTATION_ROTATE_180) matrix.postRotate(180);
            else if (turn == ExifInterface.ORIENTATION_ROTATE_270) matrix.postRotate(270);
        } catch (IOException ignored) {
            // Exif na ho to photo jaisi hai waisi rahegi
        }
        Bitmap small = Bitmap.createBitmap(source, 0, 0,
                source.getWidth(), source.getHeight(), matrix, true);
        // Transparent PNG par safed background
        Bitmap flat = Bitmap.createBitmap(small.getWidth(), small.getHeight(),
                Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(flat);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(small, 0, 0, null);
        try (OutputStream out = new FileOutputStream(file)) {
            if (!flat.compress(Bitmap.CompressFormat.JPEG, 85, out)) throw new IOException("jpeg");
        }
    }

    private static void remove(Context app, String path) {
        if (path != null) new File(app.getFilesDir(), path).delete();
    }

    private void open(String path) {
        if (path == null) return;
        Context context = requireContext();
        Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".files",
                new File(context.getFilesDir(), path));
        String ext = path.substring(path.lastIndexOf('.') + 1);
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        Intent view = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, type == null ? "*/*" : type)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(view);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, "No app found to open this file", Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmDelete() {
        new AlertDialog.Builder(requireContext())
                .setMessage("Delete this loan and its files? This cannot be undone.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    remove(requireContext(), loan.agreement);
                    remove(requireContext(), loan.noc);
                    db.delete(loan.id);
                    close();
                })
                .show();
    }

    private void close() {
        if (!getParentFragmentManager().isStateSaved()) getParentFragmentManager().popBackStack();
    }
}