package org.telegram.ui.web;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.util.Base64;
import android.webkit.WebView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.LaunchActivity;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class MiniAppPageExport {
    public static final int REQUEST_CODE = 522;
    private static final int CHUNK_SIZE = 160 * 1024;
    private static final int MAX_PAYLOAD_LENGTH = 14 * 1024 * 1024;
    private static final int MAX_FILE_SIZE = 2 * 1024 * 1024;
    private static final int MAX_TOTAL_SIZE = 10 * 1024 * 1024;
    private static final Pattern FILE_NAME = Pattern.compile("assets/(?:[1-9]|1[0-9]|2[0-4])\\.(?:js|css|avif|gif|jpg|png|svg|webp|ico)");

    // Both the WebView and Activity result callbacks run on the main thread.
    private static MiniAppPageExport active;

    private final WeakReference<LaunchActivity> activity;
    private final WebView webView;
    private final String originUrl;
    private final String key = JSONObject.quote("freezgramExport_" + UUID.randomUUID());
    private final String job = "window[" + key + "]";
    private final long deadline = SystemClock.uptimeMillis() + 12000;
    private StringBuilder payload = new StringBuilder();
    private ArrayList<ExportFile> files;
    private int omitted;

    private MiniAppPageExport(LaunchActivity activity, WebView webView, String originUrl) {
        this.activity = new WeakReference<>(activity);
        this.webView = webView;
        this.originUrl = originUrl;
    }

    public static void start(LaunchActivity activity, WebView webView) {
        if (active != null) {
            feedback(activity, R.string.FreezgramMiniAppExportPreparing);
            return;
        }
        final String url = webView.getUrl();
        final String scheme = url == null ? null : Uri.parse(url).getScheme();
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
            feedback(activity, R.string.FreezgramMiniAppExportFailed);
            return;
        }
        final MiniAppPageExport export = active = new MiniAppPageExport(activity, webView, url);
        feedback(activity, R.string.FreezgramMiniAppExportPreparing);
        Utilities.globalQueue.postRunnable(() -> {
            try (InputStream input = activity.getAssets().open("mini_app_page_export.js");
                 ByteArrayOutputStream script = new ByteArrayOutputStream()) {
                final byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) script.write(buffer, 0, count);
                final String source = new String(script.toByteArray(), StandardCharsets.UTF_8);
                AndroidUtilities.runOnUIThread(() -> export.beginCapture(source));
            } catch (IOException e) {
                AndroidUtilities.runOnUIThread(export::fail);
            }
        });
    }

    private void beginCapture(String source) {
        if (!canReadPage()) return;
        webView.evaluateJavascript("(function() {" + source + "\nexportMiniAppPage(" + key + ");return true;})()",
                result -> {
                    if ("true".equals(result)) readLength();
                    else fail();
                });
    }

    private boolean canReadPage() {
        if (active != this) return false;
        final Activity host = activity.get();
        if (host == null || host.isFinishing() || host.isDestroyed() || !webView.isAttachedToWindow()
                || !originUrl.equals(webView.getUrl()) || SystemClock.uptimeMillis() > deadline) {
            fail();
            return false;
        }
        return true;
    }

    private void readLength() {
        if (!canReadPage()) return;
        webView.evaluateJavascript(job + " ? (" + job + ".result === null ? -1 : " + job + ".result.length) : 0",
                value -> {
                    final int length;
                    try {
                        length = Integer.parseInt(value);
                    } catch (NumberFormatException e) {
                        fail();
                        return;
                    }
                    if (length == -1) {
                        AndroidUtilities.runOnUIThread(this::readLength, 100);
                    } else if (length > 0 && length <= MAX_PAYLOAD_LENGTH) {
                        readChunk(length);
                    } else {
                        fail();
                    }
                });
    }

    private void readChunk(int length) {
        if (!canReadPage()) return;
        final int start = payload.length();
        final int end = Math.min(start + CHUNK_SIZE, length);
        webView.evaluateJavascript(job + " && " + job + ".result.slice(" + start + "," + end + ")", value -> {
            try {
                final Object chunk = new JSONTokener(value).nextValue();
                if (!(chunk instanceof String text) || text.length() != end - start) {
                    fail();
                    return;
                }
                payload.append(text);
            } catch (Exception e) {
                fail();
                return;
            }
            if (end < length) {
                readChunk(length);
            } else {
                clearPageJob();
                final String result = payload.toString();
                payload = null;
                Utilities.globalQueue.postRunnable(() -> decode(result));
            }
        });
    }

    private void decode(String result) {
        try {
            final JSONObject snapshot = new JSONObject(result);
            final JSONArray entries = snapshot.getJSONArray("files");
            if (entries.length() < 1 || entries.length() > 25) throw new IOException();
            final ArrayList<ExportFile> decoded = new ArrayList<>();
            final HashSet<String> names = new HashSet<>();
            int totalSize = 0;
            for (int i = 0; i < entries.length(); i++) {
                final JSONObject entry = entries.getJSONObject(i);
                final String name = entry.getString("name");
                if ((i == 0 ? !"index.html".equals(name) : !FILE_NAME.matcher(name).matches()) || !names.add(name)) {
                    throw new IOException();
                }
                final String data = entry.getString("data");
                if (data.length() > (MAX_FILE_SIZE + 2) / 3 * 4) throw new IOException();
                final byte[] bytes = Base64.decode(data, Base64.NO_WRAP);
                totalSize += bytes.length;
                if (bytes.length > MAX_FILE_SIZE || totalSize > MAX_TOTAL_SIZE) throw new IOException();
                decoded.add(new ExportFile(name, bytes));
            }
            AndroidUtilities.runOnUIThread(() -> showSaveDialog(decoded, snapshot.optInt("omitted", 0)));
        } catch (Exception e) {
            AndroidUtilities.runOnUIThread(this::fail);
        }
    }

    private void showSaveDialog(ArrayList<ExportFile> decoded, int omitted) {
        if (active != this) return;
        final LaunchActivity host = activity.get();
        if (host == null || host.isFinishing() || host.isDestroyed()) {
            fail();
            return;
        }
        files = decoded;
        this.omitted = omitted;
        final Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/zip")
                .putExtra(Intent.EXTRA_TITLE, "mini-app-page.zip");
        try {
            host.startActivityForResult(intent, REQUEST_CODE);
        } catch (RuntimeException e) {
            fail();
        }
    }

    public static void onActivityResult(LaunchActivity activity, int resultCode, Intent data) {
        final MiniAppPageExport export = active;
        if (export == null || export.files == null) return;
        active = null;
        final Uri destination = data == null ? null : data.getData();
        if (resultCode != Activity.RESULT_OK || destination == null) return;
        final ContentResolver resolver = activity.getApplicationContext().getContentResolver();
        Utilities.globalQueue.postRunnable(() -> {
            int message = export.omitted > 0 ? R.string.FreezgramMiniAppExportPartial : R.string.FreezgramMiniAppExportSaved;
            try (OutputStream output = resolver.openOutputStream(destination, "w")) {
                if (output == null) throw new IOException();
                try (ZipOutputStream zip = new ZipOutputStream(output)) {
                    for (ExportFile file : export.files) {
                        zip.putNextEntry(new ZipEntry(file.name));
                        zip.write(file.bytes);
                        zip.closeEntry();
                    }
                }
            } catch (Exception e) {
                message = R.string.FreezgramMiniAppExportFailed;
                try {
                    DocumentsContract.deleteDocument(resolver, destination);
                } catch (Exception ignored) {
                    // Some document providers do not support deletion.
                }
            }
            final int status = message;
            AndroidUtilities.runOnUIThread(() -> feedback(activity, status));
        });
    }

    public static void onActivityDestroyed(LaunchActivity activity) {
        if (active != null && active.activity.get() == activity) {
            active.clearPageJob();
            active = null;
        }
    }

    private void clearPageJob() {
        if (webView.isAttachedToWindow()) {
            webView.evaluateJavascript("delete " + job, null);
        }
    }

    private void fail() {
        if (active == this) {
            active = null;
            clearPageJob();
            final LaunchActivity host = activity.get();
            if (host != null) feedback(host, R.string.FreezgramMiniAppExportFailed);
        }
    }

    private static void feedback(LaunchActivity activity, int resId) {
        Toast.makeText(activity.getApplicationContext(), LocaleController.getString(resId), Toast.LENGTH_SHORT).show();
    }

    private static final class ExportFile {
        final String name;
        final byte[] bytes;

        ExportFile(String name, byte[] bytes) {
            this.name = name;
            this.bytes = bytes;
        }
    }
}
