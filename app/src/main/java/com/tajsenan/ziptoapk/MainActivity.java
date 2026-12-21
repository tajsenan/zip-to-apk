package com.tajsenan.ziptoapk;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK_ZIP = 41;
    private Uri zipUri;
    private TextView fileLabel, status;
    private EditText token;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(28, 36, 28, 24);
        root.setBackgroundColor(0xFFF7F8FA);

        TextView title = new TextView(this);
        title.setText("ZIP to APK");
        title.setTextSize(28);
        title.setTextColor(0xFF172554);
        root.addView(title);

        TextView intro = new TextView(this);
        intro.setText("اختر مشروع Android بصيغة ZIP، ثم ابدأ البناء السحابي للحصول على APK.");
        intro.setTextSize(16);
        intro.setPadding(0, 18, 0, 18);
        root.addView(intro);

        Button choose = new Button(this);
        choose.setText("اختيار ملف ZIP");
        root.addView(choose);
        choose.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("application/zip");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(i, PICK_ZIP);
        });

        fileLabel = new TextView(this);
        fileLabel.setText("لم يتم اختيار ملف");
        fileLabel.setPadding(0, 12, 0, 20);
        root.addView(fileLabel);

        TextView tokenLabel = new TextView(this);
        tokenLabel.setText("GitHub Fine-grained token");
        root.addView(tokenLabel);
        token = new EditText(this);
        token.setSingleLine(true);
        token.setHint("الصق الرمز هنا — لا تشاركه مع أحد");
        token.setInputType(0x81);
        root.addView(token);

        Button upload = new Button(this);
        upload.setText("رفع ZIP وبدء بناء APK");
        root.addView(upload);
        upload.setOnClickListener(v -> startUpload());

        status = new TextView(this);
        status.setText("المستودع: tajsenan/zip-to-apk");
        status.setTextSize(14);
        status.setPadding(0, 20, 0, 0);
        root.addView(status);
        setContentView(root);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_ZIP && resultCode == RESULT_OK && data != null) {
            zipUri = data.getData();
            getContentResolver().takePersistableUriPermission(zipUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            fileLabel.setText("الملف: " + displayName(zipUri));
        }
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (n >= 0) return c.getString(n);
            }
        } catch (Exception ignored) {}
        return uri.getLastPathSegment();
    }

    private void startUpload() {
        String pat = token.getText().toString().trim();
        if (zipUri == null) { status.setText("اختر ملف ZIP أولاً."); return; }
        if (pat.isEmpty()) { status.setText("أدخل GitHub token أولاً."); return; }
        status.setText("جارٍ رفع الملف... لا تغلق التطبيق.");
        executor.execute(() -> {
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (InputStream in = getContentResolver().openInputStream(zipUri)) {
                    byte[] buffer = new byte[8192]; int n;
                    while ((n = in.read(buffer)) != -1) bytes.write(buffer, 0, n);
                }
                String encoded = android.util.Base64.encodeToString(bytes.toByteArray(), android.util.Base64.NO_WRAP);
                String json = "{\"message\":\"Upload Android project ZIP\",\"content\":\"" + encoded + "\"}";
                URL url = new URL("https://api.github.com/repos/tajsenan/zip-to-apk/contents/input/project.zip");
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                c.setRequestMethod("PUT");
                c.setDoOutput(true);
                c.setConnectTimeout(20000); c.setReadTimeout(60000);
                c.setRequestProperty("Authorization", "Bearer " + pat);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = c.getOutputStream()) { out.write(json.getBytes("UTF-8")); }
                int code = c.getResponseCode();
                InputStream response = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
                StringBuilder result = new StringBuilder();
                if (response != null) try (BufferedReader r = new BufferedReader(new InputStreamReader(response))) {
                    String line; while ((line = r.readLine()) != null) result.append(line);
                }
                if (code < 200 || code >= 300) throw new Exception("GitHub رفض الرفع (" + code + "). تحقق من صلاحية Contents: Read and write.");
                runOnUiThread(() -> status.setText("تم رفع ZIP وبدء سير العمل. افتح تبويب Actions لمتابعة البناء وتنزيل APK عند اكتماله."));
                c.disconnect();
            } catch (Exception e) {
                String msg = e.getMessage();
                runOnUiThread(() -> status.setText("فشل: " + msg));
            }
        });
    }
}
