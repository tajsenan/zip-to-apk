package com.tajsenan.ziptoapk;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipEntry;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK_ZIP = 41;
    private static final int CREATE_APK = 42;
    private static final String PREFS = "zip_to_apk_prefs";
    private static final String LAST_COMMIT_KEY = "last_uploaded_commit_sha";
    private byte[] pendingApk;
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

        Button download = new Button(this);
        download.setText("التحقق وتنزيل APK الناتج");
        root.addView(download);
        download.setOnClickListener(v -> startDownload());

        status = new TextView(this);
        status.setText("المستودع: tajsenan/zip-to-apk");
        status.setTextSize(14);
        status.setPadding(0, 20, 0, 0);
        root.addView(status);
        setContentView(root);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == CREATE_APK && resultCode == RESULT_OK && data != null && pendingApk != null) {
            Uri target = data.getData();
            final byte[] apkToSave = pendingApk;
            pendingApk = null;
            executor.execute(() -> {
                try {
                    if (apkToSave.length == 0) throw new Exception("ملف APK فارغ؛ أُوقف الحفظ.");
                    try (OutputStream out = getContentResolver().openOutputStream(target, "w")) {
                        if (out == null) throw new Exception("تعذر فتح مكان الحفظ.");
                        out.write(apkToSave);
                        out.flush();
                    }
                    runOnUiThread(() -> status.setText("تم حفظ APK بنجاح. الحجم: " + apkToSave.length + " بايت."));
                } catch (Exception e) {
                    runOnUiThread(() -> status.setText("فشل حفظ APK: " + e.getMessage()));
                }
            });
            return;
        }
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

    private String readStream(InputStream stream) throws IOException {
        if (stream == null) return "";
        StringBuilder b = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(stream, "UTF-8"))) {
            String line; while ((line = r.readLine()) != null) b.append(line);
        }
        return b.toString();
    }

    private HttpURLConnection api(String address, String pat) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(20000); c.setReadTimeout(60000);
        c.setRequestProperty("Authorization", "Bearer " + pat);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        return c;
    }

    private void startDownload() {
        String savedSha = getSharedPreferences(PREFS, MODE_PRIVATE).getString(LAST_COMMIT_KEY, "");
        if (savedSha.isEmpty()) {
            status.setText("لا يوجد رفع جديد محفوظ. اختر ملف ZIP وارفعه أولاً.");
            return;
        }
        startDownload(savedSha);
    }

    private void startDownload(String expectedCommitSha) {
        if (expectedCommitSha == null || expectedCommitSha.isEmpty()) {
            status.setText("لا يمكن تحديد عملية الرفع المطلوبة. ارفع ملف ZIP من جديد.");
            return;
        }
        String pat = token.getText().toString().trim();
        if (pat.isEmpty()) { status.setText("أدخل GitHub token أولاً."); return; }
        status.setText("جارٍ البحث عن APK الخاص بآخر ملف رفعته...");
        executor.execute(() -> {
            try {
                String base = "https://api.github.com/repos/tajsenan/zip-to-apk";
                String runsUrl = base + "/actions/workflows/build-uploaded-project.yml/runs?per_page=50&head_sha=" + URLEncoder.encode(expectedCommitSha, "UTF-8");
                HttpURLConnection runs = api(runsUrl, pat);
                int rc = runs.getResponseCode();
                if (rc != 200) throw new Exception("تعذر قراءة نتائج البناء (" + rc + "): " + readStream(runs.getErrorStream()));
                JSONArray list = new JSONObject(readStream(runs.getInputStream())).getJSONArray("workflow_runs");
                runs.disconnect();
                if (list.length() == 0) throw new Exception("لم يظهر بناء لهذا الملف حتى الآن. انتظر قليلاً ثم أعد المحاولة.");
                JSONObject selectedRun = null;
                for (int i = 0; i < list.length(); i++) {
                    JSONObject candidate = list.getJSONObject(i);
                    if (expectedCommitSha.equals(candidate.optString("head_sha"))
                            && "completed".equals(candidate.optString("status"))
                            && "success".equals(candidate.optString("conclusion"))) {
                        selectedRun = candidate;
                        break;
                    }
                }
                if (selectedRun == null) throw new Exception("البناء لم يكتمل بنجاح بعد. أعد المحاولة بعد قليل.");
                long runId = selectedRun.getLong("id");
                HttpURLConnection arts = api(base + "/actions/runs/" + runId + "/artifacts", pat);
                rc = arts.getResponseCode();
                if (rc != 200) throw new Exception("تعذر قراءة ملفات البناء (" + rc + "): " + readStream(arts.getErrorStream()));
                JSONArray artifacts = new JSONObject(readStream(arts.getInputStream())).getJSONArray("artifacts");
                arts.disconnect();
                long artifactId = -1;
                for (int i = 0; i < artifacts.length(); i++) {
                    JSONObject a = artifacts.getJSONObject(i);
                    if ("converted-debug-apk".equals(a.optString("name")) && !a.optBoolean("expired")) { artifactId = a.getLong("id"); break; }
                }
                if (artifactId < 0) throw new Exception("لم يتم العثور على APK. تأكد من اكتمال البناء بنجاح.");
                HttpURLConnection dl = api(base + "/actions/artifacts/" + artifactId + "/zip", pat);
                rc = dl.getResponseCode();
                if (rc != 200) throw new Exception("فشل تنزيل ملف البناء (" + rc + "): " + readStream(dl.getErrorStream()));
                ByteArrayOutputStream apkOut = new ByteArrayOutputStream();
                try (ZipInputStream zin = new ZipInputStream(dl.getInputStream())) {
                    ZipEntry entry; byte[] buf = new byte[8192]; boolean found = false;
                    while ((entry = zin.getNextEntry()) != null) {
                        if (!entry.isDirectory() && entry.getName().toLowerCase().endsWith(".apk")) {
                            int n; while ((n = zin.read(buf)) != -1) apkOut.write(buf, 0, n);
                            found = true; break;
                        }
                    }
                    if (!found) throw new Exception("الأرشيف لا يحتوي على ملف APK.");
                } finally { dl.disconnect(); }
                pendingApk = apkOut.toByteArray();
                runOnUiThread(() -> {
                    status.setText("تم العثور على APK. اختر مكان حفظه.");
                    Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    save.addCategory(Intent.CATEGORY_OPENABLE);
                    save.setType("application/vnd.android.package-archive");
                    save.putExtra(Intent.EXTRA_TITLE, "converted-app.apk");
                    startActivityForResult(save, CREATE_APK);
                });
            } catch (Exception e) {
                String msg = e.getMessage();
                runOnUiThread(() -> status.setText("تعذر التنزيل: " + msg));
            }
        });
    }
    private void notifyBuildFinished(boolean success, String message) {
        notifyBuildFinished(success, message, null);
    }

    private void notifyBuildFinished(boolean success, String message, String commitShaForDownload) {
        runOnUiThread(() -> {
            status.setText(message);
            new android.app.AlertDialog.Builder(this)
                .setTitle(success ? "اكتمل البناء بنجاح" : "انتهى البناء")
                .setMessage(message)
                .setPositiveButton(success ? "حسناً — تنزيل APK" : "حسناً", (dialog, which) -> {
                    if (success) startDownload(commitShaForDownload);
                })
                .setCancelable(false)
                .show();
        });
    }

    private void waitForBuild(String pat, String commitSha) throws Exception {
        String endpoint = "https://api.github.com/repos/tajsenan/zip-to-apk/actions/workflows/build-uploaded-project.yml/runs?per_page=10&head_sha=" + commitSha;
        for (int attempt = 0; attempt < 180; attempt++) {
            HttpURLConnection c = api(endpoint, pat);
            int rc = c.getResponseCode();
            if (rc != 200) throw new Exception("تعذر متابعة البناء (" + rc + "): " + readStream(c.getErrorStream()));
            JSONArray runs = new JSONObject(readStream(c.getInputStream())).getJSONArray("workflow_runs");
            c.disconnect();
            if (runs.length() > 0) {
                JSONObject run = runs.getJSONObject(0);
                if ("completed".equals(run.optString("status"))) {
                    if ("success".equals(run.optString("conclusion"))) {
                        notifyBuildFinished(true, "اكتمل بناء ملفك بنجاح. اضغط الزر لتنزيل APK.", commitSha);
                    } else {
                        notifyBuildFinished(false, "انتهى البناء لكنه فشل. اضغط «التحقق وتنزيل APK الناتج» بعد إصلاح المشروع أو راجع سجل البناء.");
                    }
                    return;
                }
            }
            final int elapsedSeconds = (attempt + 1) * 10;
            final String buildState = runs.length() == 0 ? "بانتظار بدء GitHub Actions" : "قيد التنفيذ";
            runOnUiThread(() -> status.setText("تم رفع ZIP. حالة البناء: " + buildState + " — " + elapsedSeconds + " ثانية"));
            Thread.sleep(10000);
        }
        notifyBuildFinished(false, "لم يصل GitHub إلى نتيجة البناء خلال 30 دقيقة. لم يتم اعتبار البناء ناجحاً. يمكنك الضغط على «التحقق وتنزيل APK الناتج» لاحقاً.");
    }

    private void startUpload() {
        String pat = token.getText().toString().trim();
        if (zipUri == null) { status.setText("اختر ملف ZIP أولاً."); return; }
        if (pat.isEmpty()) { status.setText("أدخل GitHub token أولاً."); return; }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(LAST_COMMIT_KEY).apply();
        status.setText("جارٍ رفع الملف... لا تغلق التطبيق.");
        executor.execute(() -> {
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (InputStream in = getContentResolver().openInputStream(zipUri)) {
                    byte[] buffer = new byte[8192]; int n;
                    while ((n = in.read(buffer)) != -1) bytes.write(buffer, 0, n);
                }
                String encoded = android.util.Base64.encodeToString(bytes.toByteArray(), android.util.Base64.NO_WRAP);
                URL url = new URL("https://api.github.com/repos/tajsenan/zip-to-apk/contents/input/project.zip");
                String existingSha = null;
                HttpURLConnection check = (HttpURLConnection) url.openConnection();
                check.setRequestMethod("GET");
                check.setConnectTimeout(20000); check.setReadTimeout(30000);
                check.setRequestProperty("Authorization", "Bearer " + pat);
                check.setRequestProperty("Accept", "application/vnd.github+json");
                check.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
                int checkCode = check.getResponseCode();
                if (checkCode == 200) existingSha = new JSONObject(readStream(check.getInputStream())).getString("sha");
                else if (checkCode != 404) throw new Exception("تعذر فحص الملف القديم (" + checkCode + "): " + readStream(check.getErrorStream()));
                check.disconnect();
                JSONObject payload = new JSONObject();
                payload.put("message", "Upload Android project ZIP");
                payload.put("content", encoded);
                if (existingSha != null) payload.put("sha", existingSha);
                String json = payload.toString();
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
                if (code < 200 || code >= 300) throw new Exception("GitHub رفض الرفع (" + code + "): " + result);
                c.disconnect();
                String commitSha = new JSONObject(result.toString()).getJSONObject("commit").getString("sha");
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(LAST_COMMIT_KEY, commitSha).apply();
                runOnUiThread(() -> status.setText("اكتمل رفع ZIP. تم حفظ رقم هذه العملية، وجارٍ انتظار بنائها..."));
                waitForBuild(pat, commitSha);
            } catch (Exception e) {
                String msg = e.getMessage();
                runOnUiThread(() -> status.setText("فشل: " + msg));
            }
        });
    }
}
