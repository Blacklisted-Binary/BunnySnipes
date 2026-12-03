package com.blacklistedbinary.bunnysnipes;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

final class GitHubReleaseUpdater {
    private static final String LATEST_RELEASE =
            "https://api.github.com/repos/Blacklisted-Binary/BunnySnipes/releases/latest";
    private static final String OWNER_REPOSITORY =
            "/Blacklisted-Binary/BunnySnipes/releases/download/";
    private static final String APK_ASSET = "BunnySnipes-Android.apk";
    private static final long MAX_APK_BYTES = 100L * 1024L * 1024L;
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.MINUTES)
            .build();

    static final class Release {
        final String tag;
        final String title;
        final String notes;
        final String downloadUrl;
        final long assetSize;

        Release(String tag, String title, String notes, String downloadUrl, long assetSize) {
            this.tag = tag;
            this.title = title;
            this.notes = notes;
            this.downloadUrl = downloadUrl;
            this.assetSize = assetSize;
        }
    }

    interface CheckListener {
        void onRelease(Release release);
        void onError(String message);
    }

    interface DownloadListener {
        void onProgress(long downloaded, long total);
        void onDownloaded(File apk);
        void onError(String message);
    }

    private GitHubReleaseUpdater() {}

    static Call checkLatest(CheckListener listener) {
        Request request = new Request.Builder()
                .url(LATEST_RELEASE)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "BunnySnipes-Android")
                .get()
                .build();
        Call call = CLIENT.newCall(request);
        call.enqueue(new Callback() {
            @Override public void onFailure(Call ignored, IOException error) {
                listener.onError("Could not reach GitHub. Check your connection and try again.");
            }

            @Override public void onResponse(Call ignored, Response response) {
                try (Response closedResponse = response) {
                    if (closedResponse.code() == 404) {
                        listener.onError("No stable Android release has been published yet.");
                        return;
                    }
                    if (!closedResponse.isSuccessful()) {
                        listener.onError("GitHub update check failed (HTTP " +
                                closedResponse.code() + "). Try again later.");
                        return;
                    }
                    ResponseBody body = closedResponse.body();
                    if (body == null) throw new IOException("GitHub returned an empty release.");
                    listener.onRelease(parseRelease(body.string()));
                } catch (IOException error) {
                    listener.onError(error.getMessage() == null
                            ? "GitHub's latest release could not be verified."
                            : error.getMessage());
                } catch (JSONException error) {
                    listener.onError("GitHub returned an unreadable release description.");
                }
            }
        });
        return call;
    }

    static Call download(Release release, File destination, DownloadListener listener) {
        HttpUrl url = HttpUrl.parse(release.downloadUrl);
        if (!isRepositoryAssetUrl(url) || release.assetSize <= 0 ||
                release.assetSize > MAX_APK_BYTES) {
            listener.onError("The release APK link or file size is not valid.");
            return null;
        }
        Request request = new Request.Builder()
                .url(url)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "BunnySnipes-Android")
                .get()
                .build();
        Call call = CLIENT.newCall(request);
        call.enqueue(new Callback() {
            @Override public void onFailure(Call failedCall, IOException error) {
                File partial = new File(destination.getAbsolutePath() + ".part");
                if (partial.exists()) partial.delete();
                if (!failedCall.isCanceled()) {
                    listener.onError("The APK download failed. Check your connection and retry.");
                }
            }

            @Override public void onResponse(Call responseCall, Response response) {
                File partial = new File(destination.getAbsolutePath() + ".part");
                try (Response closedResponse = response) {
                    HttpUrl finalUrl = closedResponse.request().url();
                    if (!closedResponse.isSuccessful() || !isAllowedRedirectHost(finalUrl)) {
                        listener.onError("GitHub did not provide a valid HTTPS APK download.");
                        return;
                    }
                    ResponseBody body = closedResponse.body();
                    if (body == null) throw new IOException("GitHub returned an empty APK.");
                    long contentLength = body.contentLength();
                    if (contentLength > MAX_APK_BYTES || contentLength > release.assetSize) {
                        throw new IOException("The APK download exceeds its published size.");
                    }
                    File parent = destination.getParentFile();
                    if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) {
                        throw new IOException("Could not create the private update cache.");
                    }
                    if (partial.exists() && !partial.delete()) {
                        throw new IOException("Could not clear a partial update download.");
                    }
                    if (destination.exists() && !destination.delete()) {
                        throw new IOException("Could not replace the previous cached update.");
                    }
                    long downloaded = 0;
                    byte[] buffer = new byte[8192];
                    try (InputStream input = body.byteStream();
                         FileOutputStream output = new FileOutputStream(partial)) {
                        int count;
                        while ((count = input.read(buffer)) != -1) {
                            downloaded += count;
                            if (downloaded > MAX_APK_BYTES || downloaded > release.assetSize) {
                                throw new IOException("The APK download exceeds its published size.");
                            }
                            output.write(buffer, 0, count);
                            listener.onProgress(downloaded, release.assetSize);
                        }
                    }
                    if (downloaded != release.assetSize || downloaded == 0) {
                        throw new IOException("The APK download was incomplete.");
                    }
                    if (!partial.renameTo(destination)) {
                        throw new IOException("Could not finalize the downloaded APK.");
                    }
                    listener.onDownloaded(destination);
                } catch (IOException error) {
                    if (partial.exists()) partial.delete();
                    if (!responseCall.isCanceled()) {
                        listener.onError(error.getMessage() == null
                                ? "The APK download failed. Check your connection and retry."
                                : error.getMessage());
                    }
                }
            }
        });
        return call;
    }

    static String validateApk(Context context, File apk) throws IOException {
        if (!apk.isFile() || apk.length() <= 0 || apk.length() > MAX_APK_BYTES) {
            throw new IOException("The downloaded APK is missing or has an invalid size.");
        }
        PackageManager packageManager = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo downloaded = packageManager.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        if (downloaded == null || !context.getPackageName().equals(downloaded.packageName)) {
            throw new IOException("This release is not a BunnySnipes app package.");
        }
        PackageInfo installed;
        try {
            installed = packageManager.getPackageInfo(context.getPackageName(), flags);
        } catch (PackageManager.NameNotFoundException error) {
            throw new IOException("Could not verify the installed BunnySnipes version.", error);
        }
        long downloadedVersion = versionCode(downloaded);
        if (downloadedVersion <= versionCode(installed)) {
            throw new IOException("The published APK is not newer than this installation.");
        }
        Set<String> downloadedSigners = signerDigests(downloaded);
        Set<String> installedSigners = signerDigests(installed);
        if (downloadedSigners.isEmpty() || !downloadedSigners.equals(installedSigners)) {
            throw new IOException("The APK signing certificate does not match this installation.");
        }
        String versionName = downloaded.versionName == null
                ? "build " + downloadedVersion : downloaded.versionName;
        return versionName + " (build " + downloadedVersion + ")";
    }

    private static Release parseRelease(String json) throws IOException, JSONException {
        JSONObject release = new JSONObject(json);
        if (release.optBoolean("draft", false) || release.optBoolean("prerelease", false)) {
            throw new IOException("The latest release is not a stable release.");
        }
        String tag = release.optString("tag_name", "").trim();
        if (tag.isEmpty() || tag.length() > 80) {
            throw new IOException("The GitHub release has no valid tag.");
        }
        String title = release.optString("name", "").trim();
        if (title.isEmpty()) title = tag;
        if (title.length() > 100) title = title.substring(0, 100);
        String notes = release.optString("body", "").trim();
        if (notes.length() > 1200) notes = notes.substring(0, 1200) + "…";

        JSONArray assets = release.optJSONArray("assets");
        if (assets == null) throw new IOException("The release has no downloadable assets.");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null || !APK_ASSET.equals(asset.optString("name"))) continue;
            String downloadUrl = asset.optString("browser_download_url", "");
            HttpUrl parsedUrl = HttpUrl.parse(downloadUrl);
            long size = asset.optLong("size", -1);
            if (!isRepositoryAssetUrl(parsedUrl) || size <= 0 || size > MAX_APK_BYTES) {
                throw new IOException("The release APK link or file size is not valid.");
            }
            return new Release(tag, title, notes, downloadUrl, size);
        }
        throw new IOException("The stable release must include " + APK_ASSET + ".");
    }

    private static boolean isRepositoryAssetUrl(HttpUrl url) {
        return url != null && url.isHttps() && "github.com".equals(url.host()) &&
                url.encodedPath().startsWith(OWNER_REPOSITORY) &&
                url.encodedPath().endsWith("/" + APK_ASSET);
    }

    private static boolean isAllowedRedirectHost(HttpUrl url) {
        if (url == null || !url.isHttps()) return false;
        String host = url.host();
        return "github.com".equals(host) ||
                "release-assets.githubusercontent.com".equals(host) ||
                "objects.githubusercontent.com".equals(host) ||
                "github-releases.githubusercontent.com".equals(host);
    }

    private static long versionCode(PackageInfo info) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? info.getLongVersionCode() : info.versionCode;
    }

    private static Set<String> signerDigests(PackageInfo info) throws IOException {
        Signature[] signatures;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            SigningInfo signingInfo = info.signingInfo;
            signatures = signingInfo == null ? null : signingInfo.getApkContentsSigners();
        } else {
            signatures = info.signatures;
        }
        Set<String> digests = new TreeSet<>();
        if (signatures == null) return digests;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (Signature signature : signatures) {
                byte[] bytes = digest.digest(signature.toByteArray());
                StringBuilder hex = new StringBuilder(bytes.length * 2);
                for (byte value : bytes) hex.append(String.format(Locale.ROOT, "%02x", value & 0xff));
                digests.add(hex.toString());
            }
            return digests;
        } catch (NoSuchAlgorithmException error) {
            throw new IOException("This device cannot verify the APK signing certificate.", error);
        }
    }
}
