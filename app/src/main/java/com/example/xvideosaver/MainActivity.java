package com.example.xvideosaver;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 轻量 X / Twitter 公开推文媒体保存器（视频最高画质 + 图片原图）。
 *
 * 「最高画质」的实现：把公开端点暴露的全部画质源纳入同一候选池——
 *  progressive MP4 各档 + HLS master playlist 里的最高 BANDWIDTH/RESOLUTION 变体，
 *  按分辨率面积优先、码率决胜，选全局最高；不做任何转码/重编码，写入 CDN 原始字节。
 *  HLS 支持 EXT-X-MAP(fMP4) 拼成 MP4、TS 分片拼成 .ts、AES-128 分片解密。
 *
 * 设计边界：
 *  - 只走公开、无需登录的只读端点（X 嵌入端点 + FxTwitter 备用），不携带任何账号凭证；
 *  - 不注入 cookie、不硬编码 bearer token、不碰私密 / 仅登录可见 / 敏感标记内容；
 *  - 不规避平台的技术保护措施；SAMPLE-AES 流明确拒绝；
 *  - 也支持用户自行粘贴有权访问的高画质直链（mp4 / m3u8 / 图片）直接下载。
 *  - 视频 → 下载/推特视频/，图片 → 下载/推特图片/。
 */
public class MainActivity extends Activity {

    private static final Pattern STATUS_ID =
            Pattern.compile("status(?:es)?/(\\d{10,})");
    private static final Pattern SIZE_IN_URL =
            Pattern.compile("(\\d{2,4})[xX](\\d{2,4})");
    private static final Pattern FIRST_URL =
            Pattern.compile("https?://[^\\s]+");

    private static final String DIR_VIDEO = "Download/推特视频";
    private static final String DIR_IMAGE = "Download/推特图片";
    private static final int REQ_STORAGE = 100;

    private static final int KIND_VIDEO = 0;
    private static final int KIND_IMAGE = 1;

    private static final String UA =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120 Mobile Safari/537.36";

    private static final String CHANGELOG =
            "v1.4 · 2026-12-04\n"
            + "· 新增「登录会话」：本机 WebView 自行登录 X，App 不接触密码\n"
            + "· 支持该账号本人有权查看的内容（登录可见 / 已关注的受保护推文）\n"
            + "· 只观察登录页自己收到的 GraphQL 响应，与公开结果合并择优\n"
            + "· 会话 Cookie 仅留本机，仅对 x.com/twimg.com 同源请求附加\n"
            + "· 不绕过关注关系、付费墙、年龄门槛与技术保护措施\n\n"
            + "v1.3 · 2026-12-04\n"
            + "· 新增 HLS 最高档解析：master playlist 里的最高 BANDWIDTH/RESOLUTION 变体\n"
            + "  现在与 MP4 直链一起进入同一候选池，按分辨率优先、码率决胜选全局最高\n"
            + "· 新增 HLS 分片下载：fMP4 拼成 MP4、TS 分片拼成 .ts，全程零重编码\n"
            + "· 支持 EXT-X-KEY AES-128 分片解密（含按 media sequence 推导 IV）\n"
            + "· 解析日志列出所有候选画质并说明选中原因\n"
            + "· 新增直链模式：可直接粘贴 mp4 / m3u8 / 图片直链下载\n\n"
            + "v1.2 · 2026-12-04\n"
            + "· 配色跟随系统深浅色，文字统一白色\n"
            + "· 新增「更新日志」按钮\n"
            + "· 下载目录改为 下载/推特视频/ 与 下载/推特图片/\n"
            + "· 新增图片原图下载（name=orig），与视频一起可勾选\n\n"
            + "v1.1 · 2026-12-04\n"
            + "· 下载目录改为 下载/X/；新增真实字节进度条\n"
            + "· 输入框新增清空按钮；支持多视频分别勾选下载\n\n"
            + "v1.0 · 2026-12-04\n"
            + "· 首个版本：解析公开推文视频，自动选最高画质 MP4\n"
            + "· 支持从 X 分享链接打开；纯 Java、零第三方 SDK、不需要登录";

    private EditText input;
    private TextView logView;
    private TextView listHint;
    private TextView progressText;
    private Button parseBtn;
    private Button downloadBtn;
    private Button clearBtn;
    private Button changelogBtn;
    private Button loginBtn;
    private TextView sessionStatus;
    private ProgressBar progressBar;
    private View progressArea;
    private LinearLayout mediaList;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final StringBuilder log = new StringBuilder();

    private List<MediaItem> currentItems = new ArrayList<>();
    private String currentTweetId;
    private List<DownloadTask> pendingDownloads;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        input = findViewById(R.id.input);
        logView = findViewById(R.id.log);
        listHint = findViewById(R.id.list_hint);
        progressText = findViewById(R.id.progress_text);
        parseBtn = findViewById(R.id.parse);
        downloadBtn = findViewById(R.id.download);
        clearBtn = findViewById(R.id.clear);
        changelogBtn = findViewById(R.id.changelog);
        loginBtn = findViewById(R.id.login);
        sessionStatus = findViewById(R.id.session_status);
        progressBar = findViewById(R.id.progress);
        progressArea = findViewById(R.id.progress_area);
        mediaList = findViewById(R.id.media_list);

        parseBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { parse(); }
        });
        downloadBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { downloadSelected(); }
        });
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { clearAll(); }
        });
        changelogBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showChangelog(); }
        });
        loginBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, LoginActivity.class);
                String t = input.getText().toString().trim();
                if (!TextUtils.isEmpty(t)) i.putExtra("tweet_url", t);
                startActivity(i);
            }
        });

        Intent it = getIntent();
        if (it != null && Intent.ACTION_SEND.equals(it.getAction())
                && "text/plain".equals(it.getType())) {
            String shared = it.getStringExtra(Intent.EXTRA_TEXT);
            if (!TextUtils.isEmpty(shared)) {
                Matcher m = FIRST_URL.matcher(shared);
                input.setText(m.find() ? m.group() : shared);
            }
        }

        appendLog("仅用于保存你有权保存的媒体。");
        appendLog("登录会话只使用你自己的账号，不绕过关注关系、付费墙或技术保护。");
        appendLog("画质：MP4 直链 + HLS 最高档统一择优，零重编码。");
        appendLog("视频 → 下载/推特视频/　图片 → 下载/推特图片/");
        appendLog("也可直接粘贴 mp4 / m3u8 / 图片直链下载。");
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshSessionStatus();
    }

    @Override
    protected void onDestroy() {
        io.shutdownNow();
        super.onDestroy();
    }

    private void refreshSessionStatus() {
        if (LoginSession.loggedIn) {
            loginBtn.setText("登录会话 ✓");
            sessionStatus.setText("已登录（本机会话）· 解析时会合并该会话可见的媒体"
                    + (LoginSession.fresh ? " · 已抓到推文 " + LoginSession.lastTweetId + " 的响应" : ""));
        } else {
            loginBtn.setText("登录会话");
            sessionStatus.setText("未登录 · 仅公开推文。点「登录会话」用自己的账号查看有权访问的内容。");
        }
    }

    // ---------------- 交互 ----------------

    private void showChangelog() {
        AlertDialog d = new AlertDialog.Builder(this)
                .setTitle("更新日志")
                .setMessage(CHANGELOG)
                .setPositiveButton("关闭", null)
                .show();
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawable(new ColorDrawable(0xFF15202B));
        }
        TextView msg = (TextView) d.findViewById(android.R.id.message);
        if (msg != null) {
            msg.setTextColor(0xFFFFFFFF);
            msg.setTextSize(13f);
            msg.setLineSpacing(6f, 1f);
        }
        TextView titleView = (TextView) d.findViewById(
                getResources().getIdentifier("alertTitle", "id", "android"));
        if (titleView != null) titleView.setTextColor(0xFFFFFFFF);
        Button positive = d.getButton(AlertDialog.BUTTON_POSITIVE);
        if (positive != null) positive.setTextColor(0xFFFFFFFF);
    }

    private void clearAll() {
        input.setText("");
        log.setLength(0);
        logView.setText("");
        mediaList.removeAllViews();
        listHint.setVisibility(View.GONE);
        progressArea.setVisibility(View.GONE);
        progressBar.setProgress(0);
        progressText.setText("");
        currentItems = new ArrayList<>();
        currentTweetId = null;
        pendingDownloads = null;
        downloadBtn.setEnabled(false);
        appendLog("已清空。仅用于保存你有权保存的公开推文媒体。");
        appendLog("视频 → 下载/推特视频/　图片 → 下载/推特图片/");
    }

    private void parse() {
        final String raw = input.getText().toString().trim();
        if (TextUtils.isEmpty(raw)) {
            Toast.makeText(this, "请先粘贴推文链接或直链", Toast.LENGTH_SHORT).show();
            return;
        }
        resetResultArea();
        parseBtn.setEnabled(false);
        appendLog("\n→ 开始解析…");

        io.execute(new Runnable() {
            @Override public void run() {
                try {
                    final StringBuilder trace = new StringBuilder();
                    final String id;
                    final ResolveResult result;

                    int direct = directKind(raw);
                    if (direct >= 0) {
                        id = "direct_" + (System.currentTimeMillis() / 1000L);
                        result = buildDirect(raw, direct, trace);
                    } else {
                        id = extractId(raw);
                        if (id == null) {
                            throw new IllegalArgumentException(
                                    "没找到推文 ID，请粘贴完整推文链接或媒体直链");
                        }
                        ResolveResult found = null;
                        try {
                            ResolveResult s = fromSyndication(id);
                            if (s != null && !s.items.isEmpty()) found = s;
                            else trace.append("· 嵌入端点未返回可用媒体\n");
                        } catch (Exception e) {
                            trace.append("· 嵌入端点失败：").append(e.getMessage()).append('\n');
                        }
                        if (found == null) {
                            try {
                                ResolveResult f = fromFxTwitter(id);
                                if (f != null && !f.items.isEmpty()) found = f;
                                else trace.append("· 备用解析也未返回可用媒体\n");
                            } catch (Exception e) {
                                trace.append("· 备用解析失败：").append(e.getMessage()).append('\n');
                            }
                        }
                        // 登录态路径：使用「用户自己 WebView 会话」页面已收到的响应
                        try {
                            ResolveResult g = fromLoginSession(id, trace);
                            if (g != null && !g.items.isEmpty()) {
                                if (found == null) found = g;
                                else mergeLoginResult(found, g, trace);
                            }
                        } catch (Exception e) {
                            trace.append("· 登录会话解析失败：").append(e.getMessage()).append('\n');
                        }

                        if (found != null) {
                            expandHlsCandidates(found, trace);
                            // 丢弃最终没有任何可用画质候选的视频项（如 master 解析全失败）
                            List<MediaItem> keep = new ArrayList<>();
                            for (MediaItem mi : found.items) {
                                if (mi.kind == KIND_VIDEO && mi.mp4.isEmpty()) continue;
                                keep.add(mi);
                            }
                            found.items.clear();
                            found.items.addAll(keep);
                        }
                        result = found;
                    }

                    final ResolveResult r = result;
                    final String t = trace.toString();
                    ui.post(new Runnable() {
                        @Override public void run() { onResolved(id, r, t); }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            appendLog("✗ " + e.getMessage());
                            parseBtn.setEnabled(true);
                        }
                    });
                }
            }
        });
    }

    private void resetResultArea() {
        mediaList.removeAllViews();
        listHint.setVisibility(View.GONE);
        progressArea.setVisibility(View.GONE);
        progressBar.setProgress(0);
        progressText.setText("");
        currentItems = new ArrayList<>();
        currentTweetId = null;
        downloadBtn.setEnabled(false);
    }

    private void onResolved(final String id, ResolveResult r, String trace) {
        if (!TextUtils.isEmpty(trace)) appendLog(trace.trim());
        if (r == null || r.items.isEmpty()) {
            appendLog("✗ 没拿到可下载的媒体。");
            appendLog("  常见原因：推文非公开 / 已删除 / 敏感 / 仅登录可见，或端点已变更。");
            appendLog("  若该账号本人有权查看：点「登录会话」→ 登录 → 打开并抓取 → 返回解析。");
            appendLog("  不绕过关注关系或权限；若你有直链，也可直接粘贴下载。");
            parseBtn.setEnabled(true);
            return;
        }

        currentTweetId = id;
        currentItems = r.items;
        int videoCount = 0, imageCount = 0;
        appendLog("来源：" + r.source + (TextUtils.isEmpty(r.meta) ? "" : "  " + r.meta));
        appendLog("找到 " + r.items.size() + " 个媒体，画质候选如下：");

        for (int i = 0; i < r.items.size(); i++) {
            final MediaItem item = r.items.get(i);
            if (item.kind == KIND_VIDEO) videoCount++; else imageCount++;

            if (item.kind == KIND_VIDEO) {
                List<Variant> all = sortedCopy(item.mp4);
                appendLog("  " + (i + 1) + ". 视频 · " + all.size() + " 个候选：");
                for (int j = 0; j < all.size(); j++) {
                    Variant v = all.get(j);
                    appendLog("     " + (j + 1) + ") " + v.label()
                            + (v.hls ? "  [HLS 分片流]" : "  [MP4 直链]"));
                }
                Variant chosen = all.get(0);
                appendLog("     ✓ 选中 " + chosen.label() + " — "
                        + chooseReason(chosen, all));
            } else {
                appendLog("  " + (i + 1) + ". " + item.label());
            }

            CheckBox cb = new CheckBox(this);
            cb.setChecked(true);
            cb.setTag(Integer.valueOf(i));
            cb.setText("第 " + (i + 1) + " 项 · " + item.label());
            cb.setTextSize(14f);
            cb.setTextColor(getResources().getColor(R.color.text_primary, getTheme()));
            cb.setPadding(4, 10, 4, 10);
            mediaList.addView(cb);
        }
        appendLog("  其中视频 " + videoCount + " 个、图片 " + imageCount + " 张。");
        appendLog("说明：写入的是 CDN 原始字节，不转码、不重编码；「原画质」上限为平台公开提供的最高档。");
        listHint.setText("默认全选，取消不需要的，然后点「下载所选」：");
        listHint.setVisibility(View.VISIBLE);
        downloadBtn.setEnabled(true);
        parseBtn.setEnabled(true);
    }

    private static String chooseReason(Variant chosen, List<Variant> all) {
        int higherArea = 0;
        for (Variant v : all) {
            if (v != chosen && v.area() > chosen.area()) higherArea++;
        }
        if (chosen.hls) {
            if (chosen.area() > 0 && higherArea == 0) {
                return "HLS 变体分辨率高于所有 MP4 直链（或无直链）";
            }
            return "HLS 变体码率/综合评分最高";
        }
        boolean sameResHls = false;
        for (Variant v : all) {
            if (v.hls && v.area() == chosen.area() && chosen.area() > 0) sameResHls = true;
        }
        if (sameResHls) {
            return "与 HLS 最高档同分辨率（画质等价），优先单请求、兼容性更好的 MP4 直链";
        }
        return "MP4 直链综合评分最高，单请求且兼容性最好";
    }

    private void downloadSelected() {
        if (currentTweetId == null || currentItems.isEmpty()) {
            Toast.makeText(this, "请先解析链接", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<DownloadTask> tasks = new ArrayList<>();
        for (int i = 0; i < mediaList.getChildCount(); i++) {
            View child = mediaList.getChildAt(i);
            if (!(child instanceof CheckBox)) continue;
            CheckBox cb = (CheckBox) child;
            if (!cb.isChecked()) continue;
            Object tag = cb.getTag();
            if (!(tag instanceof Integer)) continue;
            int idx = ((Integer) tag).intValue();
            if (idx >= 0 && idx < currentItems.size()) {
                tasks.add(new DownloadTask(idx, currentItems.get(idx)));
            }
        }
        if (tasks.isEmpty()) {
            Toast.makeText(this, "请至少勾选一项", Toast.LENGTH_SHORT).show();
            return;
        }
        startDownloads(tasks);
    }

    private void startDownloads(final List<DownloadTask> tasks) {
        if (Build.VERSION.SDK_INT <= 28
                && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                   != PackageManager.PERMISSION_GRANTED) {
            pendingDownloads = tasks;
            requestPermissions(
                    new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
            appendLog("⚠ 需要存储权限才能写入 下载/推特视频/ 与 下载/推特图片/，授权后自动继续。");
            return;
        }

        parseBtn.setEnabled(false);
        downloadBtn.setEnabled(false);
        progressArea.setVisibility(View.VISIBLE);
        progressBar.setProgress(0);
        progressText.setText("准备下载 " + tasks.size() + " 项…");
        appendLog("\n→ 开始下载，共 " + tasks.size() + " 项");

        final String tweetId = currentTweetId;
        io.execute(new Runnable() {
            @Override public void run() { runDownloads(tweetId, tasks); }
        });
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] grants) {
        if (req == REQ_STORAGE) {
            if (grants != null && grants.length > 0
                    && grants[0] == PackageManager.PERMISSION_GRANTED
                    && pendingDownloads != null) {
                List<DownloadTask> t = pendingDownloads;
                pendingDownloads = null;
                appendLog("✓ 已获得存储权限");
                startDownloads(t);
            } else {
                appendLog("✗ 未获得存储权限，下载取消");
                pendingDownloads = null;
            }
        }
    }

    // ---------------- 下载 ----------------

    private void runDownloads(final String tweetId, final List<DownloadTask> tasks) {
        final int total = tasks.size();
        int ok = 0;
        for (int i = 0; i < total; i++) {
            final DownloadTask t = tasks.get(i);
            final MediaItem item = t.item;
            final String relPath = (item.kind == KIND_VIDEO) ? DIR_VIDEO : DIR_IMAGE;
            final String dirLabel = (item.kind == KIND_VIDEO) ? "推特视频" : "推特图片";
            final String base = baseName(tweetId, t.ordinal, item);
            final int seq = i + 1;
            try {
                final String finalName = downloadOne(seq, total, base, item, relPath);
                ok++;
                ui.post(new Runnable() {
                    @Override public void run() {
                        appendLog("✓ 已保存：下载/" + dirLabel + "/" + finalName);
                    }
                });
                if (finalName.endsWith(".ts")) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            appendLog("  ↳ 该文件是 MPEG-TS 原始分片拼接（画质无损）。"
                                    + "如需 MP4，用 ffmpeg -i in.ts -c copy out.mp4 转封装（不重编码）。");
                        }
                    });
                }
            } catch (final Exception e) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        appendLog("✗ 第 " + (t.ordinal + 1) + " 项下载失败：" + e.getMessage());
                    }
                });
            }
        }
        final int okCount = ok;
        ui.post(new Runnable() {
            @Override public void run() {
                progressBar.setProgress(100);
                progressText.setText("完成 " + okCount + "/" + total
                        + " · 视频在 下载/推特视频/，图片在 下载/推特图片/");
                parseBtn.setEnabled(true);
                downloadBtn.setEnabled(true);
            }
        });
    }

    private static String baseName(String tweetId, int ordinal, MediaItem item) {
        String n = "X_" + tweetId + "_" + (ordinal + 1);
        if (item.kind == KIND_IMAGE) return n;
        Variant v = best(item.mp4);
        return n + ((v.width > 0 && v.height > 0)
                ? "_" + v.width + "x" + v.height : "_best");
    }

    private static String imageMime(String ext) {
        if ("png".equals(ext)) return "image/png";
        if ("webp".equals(ext)) return "image/webp";
        return "image/jpeg";
    }

    /** 返回实际保存的文件名（HLS 的 .mp4/.ts 要展开 playlist 后才能确定）。 */
    private String downloadOne(final int seq, final int total, final String base,
                               final MediaItem item, final String relPath) throws Exception {
        if (item.kind == KIND_IMAGE) {
            String name = base + "." + item.ext;
            downloadProgressive(seq, total, name, item.imageUrl,
                    imageMime(item.ext), relPath, "图片原图");
            return name;
        }
        Variant v = best(item.mp4);
        if (v.hls) return downloadHls(seq, total, base, v, relPath);
        String name = base + ".mp4";
        downloadProgressive(seq, total, name, v.url, "video/mp4", relPath,
                "MP4 直链 · " + v.label());
        return name;
    }

    private void downloadProgressive(final int seq, final int total, final String name,
                                     final String urlStr, final String mime,
                                     final String relPath, final String typeLabel)
            throws Exception {
        publish(seq, total, 0, -1L, -1L, typeLabel);
        HttpURLConnection c = null;
        InputStream in = null;
        Output out = null;
        boolean success = false;
        try {
            c = openConnection(urlStr);
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new java.io.IOException("HTTP " + code);
            }
            final long length = c.getContentLength();
            in = new BufferedInputStream(c.getInputStream(), 64 * 1024);
            out = openOutput(name, mime, relPath);

            byte[] buf = new byte[64 * 1024];
            long done = 0;
            int lastPct = -1;
            int n;
            while ((n = in.read(buf)) != -1) {
                out.os.write(buf, 0, n);
                done += n;
                int pct = length > 0 ? (int) (done * 100 / length) : -1;
                if (pct != lastPct) {
                    lastPct = pct;
                    if (pct >= 0) publish(seq, total, pct, done, length, typeLabel);
                }
            }
            out.os.flush();
            if (length > 0 && done != length) {
                throw new java.io.IOException("数据不完整：" + done + "/" + length);
            }
            success = true;
            publish(seq, total, 100, done, length > 0 ? length : done, typeLabel);
        } finally {
            if (out != null) { try { out.os.close(); } catch (Exception ignored) { } }
            if (in != null) { try { in.close(); } catch (Exception ignored) { } }
            if (c != null) c.disconnect();
            if (out != null) finishOutput(out, success);
        }
    }

    /**
     * HLS：展开 media playlist → 逐分片下载 → 按顺序写入。
     * fMP4（EXT-X-MAP）直接拼成 .mp4；TS 分片拼成 .ts（可播放，未 remux）。
     * 全程零重编码；AES-128 分片用 Java 内置 Cipher 还原原始字节。
     */
    private String downloadHls(final int seq, final int total, final String base,
                               final Variant v, final String relPath) throws Exception {
        final String typeLabel = "HLS 最高档 · " + v.label();
        publish(seq, total, 0, -1L, -1L, typeLabel);

        HlsPlaylist p = expandHlsPlaylist(v.mediaPlaylistUrl);
        if (p.segments.isEmpty()) {
            throw new java.io.IOException("media playlist 里没有分片");
        }
        if (p.hasByteRange) {
            throw new java.io.IOException("暂不支持 EXT-X-BYTERANGE 分片");
        }
        final boolean fmp4 = p.fmp4;
        final String name = base + (fmp4 ? ".mp4" : ".ts");
        final String mime = fmp4 ? "video/mp4" : "video/mp2t";

        ui.post(new Runnable() {
            @Override public void run() {
                appendLog("  ↳ HLS 展开：" + p.segments.size() + " 个分片 · "
                        + (fmp4 ? "fMP4 → .mp4" : "MPEG-TS → .ts")
                        + (p.key != null ? " · AES-128 已解密" : ""));
            }
        });

        Output out = null;
        boolean success = false;
        try {
            out = openOutput(name, mime, relPath);
            // 初始化段（ftyp+moov）按规范不加密，直接写
            if (p.initUrl != null) {
                out.os.write(fetchBytes(p.initUrl));
            }
            final int n = p.segments.size();
            for (int i = 0; i < n; i++) {
                byte[] data = fetchBytes(p.segments.get(i));
                if (p.key != null) {
                    byte[] iv = (p.iv != null) ? p.iv : sequenceIv(p.mediaSequence, i);
                    data = decryptAes128(data, p.key, iv);
                }
                out.os.write(data);
                final int pct = (int) ((long) (i + 1) * 100 / n);
                publish(seq, total, pct, -1L, -1L,
                        "HLS 分片 " + (i + 1) + "/" + n);
            }
            out.os.flush();
            success = true;
            publish(seq, total, 100, -1L, -1L, "HLS 完成");
            return name;
        } finally {
            if (out != null) { try { out.os.close(); } catch (Exception ignored) { } }
            if (out != null) finishOutput(out, success);
        }
    }

    private void publish(final int seq, final int total, final int pct,
                         final long done, final long length, final String typeLabel) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (pct >= 0) progressBar.setProgress(pct);
                StringBuilder s = new StringBuilder();
                s.append(seq).append('/').append(total).append(" · ").append(typeLabel);
                if (pct >= 0) s.append(" · ").append(pct).append('%');
                if (done >= 0 && length > 0) {
                    s.append(" · ").append(String.format(Locale.US, "%.1f", done / 1048576.0))
                     .append('/')
                     .append(String.format(Locale.US, "%.1f", length / 1048576.0))
                     .append(" MB");
                }
                progressText.setText(s.toString());
            }
        });
    }

    // ---------------- 输出目标 ----------------

    private static final class Output {
        OutputStream os;
        Uri uri;
    }

    private Output openOutput(String name, String mime, String relPath)
            throws java.io.IOException {
        Output o = new Output();
        if (Build.VERSION.SDK_INT >= 29) {
            o.uri = MediaStoreWriter.insert(this, name, mime, relPath);
            if (o.uri == null) {
                throw new java.io.IOException("无法在 " + relPath + "/ 创建文件");
            }
            o.os = getContentResolver().openOutputStream(o.uri);
            if (o.os == null) throw new java.io.IOException("无法打开 MediaStore 输出流");
        } else {
            String leaf = relPath.startsWith("Download/")
                    ? relPath.substring("Download/".length()) : relPath;
            File dir = new File(
                    Environment.getExternalStoragePublicDirectory(
                            Environment.DIRECTORY_DOWNLOADS), leaf);
            if (!dir.exists() && !dir.mkdirs()) {
                throw new java.io.IOException("无法创建 下载/" + leaf + "/ 文件夹");
            }
            o.os = new FileOutputStream(new File(dir, name));
        }
        return o;
    }

    private void finishOutput(Output o, boolean success) {
        if (Build.VERSION.SDK_INT >= 29 && o.uri != null) {
            try {
                if (success) MediaStoreWriter.publish(this, o.uri);
                else MediaStoreWriter.discard(this, o.uri);
            } catch (Exception ignored) { }
        } else if (!success) {
            // 旧设备：失败文件留在目录里，日志已提示，不做静默删除以免误删
        }
    }

    private static final class MediaStoreWriter {
        static Uri insert(Context ctx, String name, String mime, String relPath) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
            cv.put(MediaStore.Downloads.MIME_TYPE, mime);
            cv.put(MediaStore.Downloads.RELATIVE_PATH, relPath);
            cv.put(MediaStore.Downloads.IS_PENDING, Integer.valueOf(1));
            return ctx.getContentResolver().insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        }

        static void publish(Context ctx, Uri uri) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.IS_PENDING, Integer.valueOf(0));
            ctx.getContentResolver().update(uri, cv, null, null);
        }

        static void discard(Context ctx, Uri uri) {
            ctx.getContentResolver().delete(uri, null, null);
        }
    }

    private void appendLog(String s) {
        log.append(s).append('\n');
        logView.setText(log.toString());
    }

    // ---------------- HTTP ----------------

    private static HttpURLConnection openConnection(String urlStr) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "*/*");
        // 仅对用户自己已登录的同源域附加本机会话 cookie，不用于其他任何域名
        String ck = LoginSession.cookies;
        if (!TextUtils.isEmpty(ck) && LoginSession.loggedIn) {
            try {
                String host = new URL(urlStr).getHost();
                if (isXHost(host)) {
                    c.setRequestProperty("Cookie", ck);
                }
            } catch (Exception ignored) { }
        }
        return c;
    }

    /**
     * 精确域匹配，避免 api.fxtwitter.com 这类第三方域名被 endsWith("twitter.com") 误判为同源，
     * 从而把用户会话 cookie 发到非 X 域名。
     */
    private static boolean isXHost(String host) {
        if (TextUtils.isEmpty(host)) return false;
        String h = host.toLowerCase(Locale.US);
        return h.equals("x.com") || h.endsWith(".x.com")
            || h.equals("twitter.com") || h.endsWith(".twitter.com")
            || h.equals("twimg.com") || h.endsWith(".twimg.com");
    }

    private static byte[] fetchBytes(String urlStr) throws Exception {
        HttpURLConnection c = null;
        try {
            c = openConnection(urlStr);
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new java.io.IOException("HTTP " + code + " (" + urlStr + ")");
            }
            InputStream in = new BufferedInputStream(c.getInputStream(), 64 * 1024);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            in.close();
            return bos.toByteArray();
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String httpGet(String urlStr, String ua) throws Exception {
        HttpURLConnection c = null;
        try {
            c = openConnection(urlStr);
            c.setRequestProperty("User-Agent", ua);
            c.setRequestProperty("Accept", "application/json, application/vnd.apple.mpegurl, */*");
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new java.io.IOException("HTTP " + code);
            }
            InputStream in = c.getInputStream();
            java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            r.close();
            return sb.toString();
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---------------- HLS ----------------

    private static final class HlsPlaylist {
        String initUrl;
        final List<String> segments = new ArrayList<>();
        byte[] key;
        byte[] iv;
        long mediaSequence;
        boolean fmp4;
        boolean hasByteRange;
    }

    /** 把每个视频里收集到的 m3u8 展开成 master 最高档，作为一个 Variant 加入候选池。 */
    private static void expandHlsCandidates(ResolveResult r, StringBuilder trace) {
        for (MediaItem item : r.items) {
            if (item.kind != KIND_VIDEO || item.hlsUrls.isEmpty()) continue;
            String bestUrl = null;
            long bestScore = -1;
            Variant bestV = null;
            for (String u : item.hlsUrls) {
                try {
                    Variant v = resolveHlsMaster(u);
                    long score = hlsScore(v);
                    if (score > bestScore) { bestScore = score; bestV = v; bestUrl = u; }
                } catch (Exception e) {
                    trace.append("· HLS master 解析失败：").append(e.getMessage()).append('\n');
                }
            }
            if (bestV != null) {
                item.mp4.add(bestV);
                trace.append("· 已纳入 HLS 最高档：" + bestV.label() + "（来自 " + bestUrl + "）\n");
            } else {
                r.hlsOnlyCount++;
            }
        }
    }

    private static long hlsScore(Variant v) {
        return v.area() > 0 ? v.area() : (v.bandwidth > 0 ? v.bandwidth : 1L);
    }

    /** 解析 master playlist，按 BANDWIDTH/RESOLUTION 选最高变体；若本身是 media playlist 则原样返回。 */
    private static Variant resolveHlsMaster(String url) throws Exception {
        String body = httpGet(url, UA);
        Variant v = new Variant();
        v.hls = true;
        v.url = url;
        v.mediaPlaylistUrl = url;

        if (!body.contains("#EXT-X-STREAM-INF")) {
            // 本身就是 media playlist：从分片名粗略判断是否为 fMP4，画质标签标为未知
            v.width = 0;
            v.height = 0;
            return v;
        }

        String[] lines = body.split("\\r?\\n");
        long best = -1;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (!line.startsWith("#EXT-X-STREAM-INF")) continue;
            long bw = parseLongAttr(line, "AVERAGE-BANDWIDTH", parseLongAttr(line, "BANDWIDTH", 0));
            String res = attr(line, "RESOLUTION");
            int w = 0, h = 0;
            if (!TextUtils.isEmpty(res)) {
                Matcher m = SIZE_IN_URL.matcher(res);
                if (m.find()) {
                    try {
                        w = Integer.parseInt(m.group(1));
                        h = Integer.parseInt(m.group(2));
                    } catch (NumberFormatException ignored) { }
                }
            }
            String next = null;
            for (int j = i + 1; j < lines.length; j++) {
                String s = lines[j].trim();
                if (s.isEmpty() || s.startsWith("#")) continue;
                next = s;
                break;
            }
            if (TextUtils.isEmpty(next)) continue;
            long area = (w > 0 && h > 0) ? (long) w * h : 0L;
            long score = area > 0 ? area * 1000L + bw / 1000L : bw;
            if (score > best) {
                best = score;
                v.bandwidth = bw;
                v.width = w;
                v.height = h;
                v.mediaPlaylistUrl = resolveUrl(url, next);
            }
        }
        if (best < 0) {
            throw new java.io.IOException("master playlist 里没有可用的 STREAM-INF 变体");
        }
        return v;
    }

    private static HlsPlaylist expandHlsPlaylist(String url) throws Exception {
        String body = httpGet(url, UA);
        HlsPlaylist p = new HlsPlaylist();
        String method = "NONE";
        String keyUri = null;
        String ivHex = null;

        String[] lines = body.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                try {
                    p.mediaSequence = Long.parseLong(
                            line.substring("#EXT-X-MEDIA-SEQUENCE:".length()).trim());
                } catch (NumberFormatException ignored) { }
                continue;
            }
            if (line.startsWith("#EXT-X-KEY:")) {
                String m = attr(line, "METHOD");
                if (!TextUtils.isEmpty(m)) method = m;
                String ku = attr(line, "URI");
                if (!TextUtils.isEmpty(ku)) keyUri = ku;
                String iv = attr(line, "IV");
                if (!TextUtils.isEmpty(iv)) ivHex = iv;
                continue;
            }
            if (line.startsWith("#EXT-X-MAP:")) {
                String mu = attr(line, "URI");
                if (!TextUtils.isEmpty(mu)) p.initUrl = resolveUrl(url, mu);
                continue;
            }
            if (line.startsWith("#EXT-X-BYTERANGE")) {
                p.hasByteRange = true;
                continue;
            }
            if (line.startsWith("#")) continue;

            String seg = resolveUrl(url, line);
            p.segments.add(seg);
            String low = seg.toLowerCase(Locale.US);
            if (low.contains(".m4s") || low.contains(".mp4") || low.contains(".cmfv")) {
                p.fmp4 = true;
            }
        }
        if (p.initUrl != null) p.fmp4 = true;

        if ("SAMPLE-AES".equalsIgnoreCase(method)
                || "SAMPLE-AES-CTR".equalsIgnoreCase(method)) {
            throw new java.io.IOException("SAMPLE-AES 加密流不受支持（不规避技术保护措施）");
        }
        if (!"NONE".equalsIgnoreCase(method)) {
            if (!"AES-128".equalsIgnoreCase(method)) {
                throw new java.io.IOException("不支持的加密方式：" + method);
            }
            if (TextUtils.isEmpty(keyUri)) {
                throw new java.io.IOException("AES-128 但缺少密钥 URI");
            }
            p.key = fetchBytes(resolveUrl(url, keyUri));
            if (p.key.length != 16) {
                throw new java.io.IOException("AES-128 密钥长度异常：" + p.key.length);
            }
            if (!TextUtils.isEmpty(ivHex)) {
                p.iv = hexToBytes(ivHex);
                if (p.iv.length != 16) {
                    throw new java.io.IOException("IV 长度异常：" + p.iv.length);
                }
            }
        }
        return p;
    }

    private static byte[] decryptAes128(byte[] data, byte[] key, byte[] iv)
            throws Exception {
        // HLS AES-128 用 PKCS7 padding；Java 的 PKCS5Padding 对 16 字节块等价，会自动去 padding
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
        return c.doFinal(data);
    }

    /** HLS 规范：未显式给 IV 时，用 media sequence 号的大端 128 位表示。 */
    private static byte[] sequenceIv(long seq, int index) {
        byte[] iv = new byte[16];
        long n = seq + index;
        for (int i = 0; i < 8; i++) iv[15 - i] = (byte) (n >>> (8 * i));
        return iv;
    }

    private static byte[] hexToBytes(String s) {
        String t = s.startsWith("0x") || s.startsWith("0X") ? s.substring(2) : s;
        if (t.length() % 2 != 0) t = "0" + t;
        byte[] out = new byte[t.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(t.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static String resolveUrl(String base, String ref) {
        if (ref.startsWith("http://") || ref.startsWith("https://")) return ref;
        try {
            return java.net.URI.create(base).resolve(ref).toString();
        } catch (Exception e) {
            int cut = base.indexOf('?');
            String clean = cut > 0 ? base.substring(0, cut) : base;
            int slash = clean.lastIndexOf('/');
            String prefix = slash > 0 ? clean.substring(0, slash + 1) : clean + "/";
            if (ref.startsWith("/")) {
                try {
                    java.net.URI u = java.net.URI.create(clean);
                    return u.getScheme() + "://" + u.getAuthority() + ref;
                } catch (Exception ignored) { }
            }
            return prefix + ref;
        }
    }

    private static String attr(String line, String key) {
        int i = line.indexOf(key + "=");
        if (i < 0) return null;
        int s = i + key.length() + 1;
        if (s >= line.length()) return null;
        if (line.charAt(s) == '"') {
            int e = line.indexOf('"', s + 1);
            return e < 0 ? null : line.substring(s + 1, e);
        }
        int e = s;
        while (e < line.length() && line.charAt(e) != ','
                && !Character.isWhitespace(line.charAt(e))) e++;
        return line.substring(s, e);
    }

    private static long parseLongAttr(String line, String key, long def) {
        String v = attr(line, key);
        if (TextUtils.isEmpty(v)) return def;
        try { return Long.parseLong(v.trim()); }
        catch (NumberFormatException e) { return def; }
    }

    // ---------------- 直链 ----------------

    /** 0=mp4 直链, 1=m3u8, 2=图片直链, -1=不是直链。 */
    private static int directKind(String s) {
        if (!s.startsWith("http://") && !s.startsWith("https://")) return -1;
        String low = s.split("\\?")[0].toLowerCase(Locale.US);
        if (low.contains(".m3u8")) return 1;
        if (low.endsWith(".mp4")) return 0;
        if (low.contains("pbs.twimg.com/media/")
                || low.contains("video.twimg.com/media/")) return 2;
        return -1;
    }

    private static ResolveResult buildDirect(String raw, int kind, StringBuilder trace) {
        ResolveResult out = new ResolveResult();
        out.source = "用户提供的直链";
        MediaItem item = new MediaItem();
        if (kind == 2) {
            item.kind = KIND_IMAGE;
            item.imageUrl = originalPhotoUrl(raw);
            item.ext = photoExt(item.imageUrl);
            out.items.add(item);
        } else if (kind == 0) {
            item.kind = KIND_VIDEO;
            Variant v = new Variant();
            v.url = raw;
            parseSize(raw, v);
            item.mp4.add(v);
            out.items.add(item);
        } else {
            item.kind = KIND_VIDEO;
            Variant v = new Variant();
            v.hls = true;
            v.url = raw;
            v.mediaPlaylistUrl = raw;
            try {
                Variant resolved = resolveHlsMaster(raw);
                v = resolved;
                trace.append("· 直链 master 最高档：" + v.label() + "\n");
            } catch (Exception e) {
                trace.append("· 直链 master 解析失败，按原样下载：" + e.getMessage() + "\n");
            }
            item.mp4.add(v);
            out.items.add(item);
        }
        return out;
    }

    // ---------------- 登录会话解析 ----------------

    /**
     * 只用「用户自己已登录的 WebView 会话」页面已经收到的响应文本。
     * 不发起带伪造凭证的私有 API 请求、不复制客户端签名常量。
     */
    private static ResolveResult fromLoginSession(String id, StringBuilder trace) {
        if (!LoginSession.loggedIn || TextUtils.isEmpty(LoginSession.lastResponse)) {
            return null;
        }
        if (TextUtils.isEmpty(LoginSession.lastTweetId)
                || !id.equals(LoginSession.lastTweetId)) {
            trace.append("· 登录会话缓存属于另一条推文（"
                    + LoginSession.lastTweetId + "），本次不合并\n");
            return null;
        }
        // 简单校验：响应里必须出现过目标推文 ID，避免把推荐流/别的会话内容混进来
        if (!LoginSession.lastResponse.contains(id)) {
            trace.append("· 登录会话响应与目标推文无关，已忽略\n");
            return null;
        }
        ResolveResult out = fromGraphqlResponse(LoginSession.lastResponse, id, trace);
        if (out != null && !out.items.isEmpty()) {
            trace.append("· 登录会话贡献 " + out.items.size() + " 个媒体\n");
            LoginSession.fresh = false;
        }
        return out;
    }

    /**
     * 从 TweetDetail 类 GraphQL 响应里递归找 extended_entities.media[]，
     * 结构与 queryId/features 解耦，平台改字段名也不容易整体失效。
     */
    private static ResolveResult fromGraphqlResponse(String body, String id,
                                                     StringBuilder trace) {
        ResolveResult out = new ResolveResult();
        out.source = "登录会话（本机 WebView 页面响应）";
        out.meta = "#" + id;
        try {
            JSONObject root = new JSONObject(body);
            walkForMedia(root, out);
        } catch (Exception e) {
            trace.append("· 登录会话响应不是有效 JSON：" + e.getMessage() + "\n");
            return out;
        }
        return out;
    }

    private static void walkForMedia(Object node, ResolveResult out) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONArray media = null;
            JSONObject ee = o.optJSONObject("extended_entities");
            if (ee == null) ee = o.optJSONObject("extendedEntities");
            if (ee != null) media = ee.optJSONArray("media");
            if (media != null) collectSessionMedia(media, out);

            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                Object v = o.opt(k);
                if (v instanceof JSONObject || v instanceof JSONArray) walkForMedia(v, out);
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                Object v = a.opt(i);
                if (v instanceof JSONObject || v instanceof JSONArray) walkForMedia(v, out);
            }
        }
    }

    private static void collectSessionMedia(JSONArray media, ResolveResult out) {
        for (int i = 0; i < media.length(); i++) {
            JSONObject m = media.optJSONObject(i);
            if (m == null) continue;
            JSONObject vi = m.optJSONObject("video_info");
            if (vi != null) {
                MediaItem item = new MediaItem();
                item.kind = KIND_VIDEO;
                collectVariants(vi.optJSONArray("variants"), item);
                if (!item.mp4.isEmpty() || !item.hlsUrls.isEmpty()) {
                    mergeSessionItem(out, item);
                }
                continue;
            }
            String type = m.optString("type", "");
            String photo = m.optString("media_url_https", "");
            if ("photo".equals(type) && !TextUtils.isEmpty(photo)) {
                addPhoto(photo, m, out);
            }
        }
    }

    /** 合并登录会话里的一项媒体，按已见 URL 去重（同一媒体常在多处出现）。 */
    private static void mergeSessionItem(ResolveResult out, MediaItem item) {
        for (MediaItem cur : out.items) {
            if (cur.kind != KIND_VIDEO) continue;
            boolean same = false;
            for (Variant v : item.mp4) {
                for (Variant c : cur.mp4) {
                    if (v.url.equals(c.url)) { same = true; break; }
                }
                if (same) break;
            }
            if (same) {
                for (String u : item.hlsUrls) {
                    if (!cur.hlsUrls.contains(u)) cur.hlsUrls.add(u);
                }
                return;
            }
        }
        out.items.add(item);
    }

    /** 把登录会话结果合并进公开解析结果，图片/视频分别去重。 */
    private static void mergeLoginResult(ResolveResult base, ResolveResult extra,
                                        StringBuilder trace) {
        int added = 0;
        for (MediaItem item : extra.items) {
            if (item.kind == KIND_VIDEO) {
                int before = base.items.size();
                mergeSessionItem(base, item);
                if (base.items.size() > before) added++;
            } else {
                String key = item.imageUrl.replaceAll("[?&]name=[^&]*", "");
                boolean dup = false;
                for (MediaItem cur : base.items) {
                    if (cur.kind == KIND_IMAGE
                            && cur.imageUrl.replaceAll("[?&]name=[^&]*", "").equals(key)) {
                        dup = true;
                        break;
                    }
                }
                if (!dup) { base.items.add(item); added++; }
            }
        }
        base.source = base.source + " + 登录会话";
        trace.append("· 与公开结果合并，新增 " + added + " 项（登录会话可见）\n");
    }

    // ---------------- 推文解析 ----------------

    private static String extractId(String raw) {
        Matcher m = STATUS_ID.matcher(raw);
        if (m.find()) return m.group(1);
        if (raw.matches("\\d{10,}")) return raw;
        return null;
    }

    private static ResolveResult fromSyndication(String id) throws Exception {
        String url = "https://cdn.syndication.twimg.com/tweet-result?id=" + id
                + "&lang=en&token=" + syndicationToken(id);
        String body = httpGet(url, "Googlebot");
        if (TextUtils.isEmpty(body) || body.length() < 5) return null;

        JSONObject root = new JSONObject(body);
        ResolveResult out = new ResolveResult();
        out.source = "X 公开嵌入端点 (syndication)";
        JSONObject user = root.optJSONObject("user");
        if (user != null) out.meta = "@" + user.optString("screen_name", "?");

        collectMediaDetails(root.optJSONArray("mediaDetails"), out);
        JSONObject quoted = root.optJSONObject("quoted_tweet");
        if (quoted != null) collectMediaDetails(quoted.optJSONArray("mediaDetails"), out);
        JSONObject ee = root.optJSONObject("extended_entities");
        if (ee != null) collectLegacyMedia(ee.optJSONArray("media"), out);
        return out;
    }

    private static ResolveResult fromFxTwitter(String id) throws Exception {
        String body = httpGet("https://api.fxtwitter.com/status/" + id,
                "XVideoSaver/1.3 (personal, lightweight)");
        if (TextUtils.isEmpty(body)) return null;
        JSONObject root = new JSONObject(body);
        if (root.optInt("code", 0) != 200) return null;
        JSONObject tweet = root.optJSONObject("tweet");
        if (tweet == null) return null;

        ResolveResult out = new ResolveResult();
        out.source = "FxTwitter 公开只读 API（备用）";
        JSONObject author = tweet.optJSONObject("author");
        if (author != null) out.meta = "@" + author.optString("screen_name", "?");

        JSONObject media = tweet.optJSONObject("media");
        if (media == null) return out;

        JSONArray photos = media.optJSONArray("photos");
        if (photos != null) {
            for (int i = 0; i < photos.length(); i++) {
                JSONObject p = photos.optJSONObject(i);
                if (p == null) continue;
                String u = p.optString("url", "");
                if (TextUtils.isEmpty(u)) continue;
                MediaItem item = new MediaItem();
                item.kind = KIND_IMAGE;
                item.imageUrl = originalPhotoUrl(u);
                item.ext = photoExt(item.imageUrl);
                item.width = p.optInt("width", 0);
                item.height = p.optInt("height", 0);
                out.items.add(item);
            }
        }

        JSONArray videos = media.optJSONArray("videos");
        if (videos != null) {
            for (int i = 0; i < videos.length(); i++) {
                JSONObject v = videos.optJSONObject(i);
                if (v == null) continue;
                MediaItem item = new MediaItem();
                item.kind = KIND_VIDEO;
                JSONArray va = v.optJSONArray("variants");
                if (va != null && va.length() > 0) {
                    collectVariants(va, item);
                } else {
                    String u = v.optString("url", "");
                    if (!TextUtils.isEmpty(u) && !isHls(u, "")) {
                        Variant vv = new Variant();
                        vv.url = u;
                        vv.bitrate = v.optInt("bitrate", 0);
                        vv.width = v.optInt("width", 0);
                        vv.height = v.optInt("height", 0);
                        if (vv.width == 0 || vv.height == 0) parseSize(u, vv);
                        item.mp4.add(vv);
                    } else if (!TextUtils.isEmpty(u)) {
                        item.hlsUrls.add(u);
                    }
                }
                if (!item.mp4.isEmpty() || !item.hlsUrls.isEmpty()) out.items.add(item);
            }
        }
        return out;
    }

    private static void collectMediaDetails(JSONArray arr, ResolveResult out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject m = arr.optJSONObject(i);
            if (m == null) continue;
            JSONObject vi = m.optJSONObject("video_info");
            if (vi != null) {
                MediaItem item = new MediaItem();
                item.kind = KIND_VIDEO;
                collectVariants(vi.optJSONArray("variants"), item);
                if (!item.mp4.isEmpty() || !item.hlsUrls.isEmpty()) out.items.add(item);
                continue;
            }
            String photo = m.optString("media_url_https", "");
            if (!TextUtils.isEmpty(photo)) addPhoto(photo, m, out);
        }
    }

    private static void collectLegacyMedia(JSONArray arr, ResolveResult out) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject m = arr.optJSONObject(i);
            if (m == null) continue;
            JSONObject vi = m.optJSONObject("video_info");
            if (vi != null) continue;
            String type = m.optString("type", "");
            String photo = m.optString("media_url_https", "");
            if ("photo".equals(type) && !TextUtils.isEmpty(photo)) {
                addPhoto(photo, m, out);
            }
        }
    }

    private static void addPhoto(String rawUrl, JSONObject m, ResolveResult out) {
        String key = rawUrl.replaceAll("[?&]name=[^&]*", "");
        for (MediaItem it : out.items) {
            if (it.kind == KIND_IMAGE
                    && it.imageUrl.replaceAll("[?&]name=[^&]*", "").equals(key)) {
                return;
            }
        }
        MediaItem item = new MediaItem();
        item.kind = KIND_IMAGE;
        item.imageUrl = originalPhotoUrl(rawUrl);
        item.ext = photoExt(item.imageUrl);
        JSONObject sizes = m.optJSONObject("sizes");
        JSONObject orig = (sizes == null) ? null : sizes.optJSONObject("orig");
        if (orig != null) {
            item.width = orig.optInt("w", 0);
            item.height = orig.optInt("h", 0);
        }
        out.items.add(item);
    }

    private static void collectVariants(JSONArray arr, MediaItem item) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String ct = o.optString("content_type", "");
            String u = o.optString("url", "");
            if (TextUtils.isEmpty(u)) continue;
            if (isHls(u, ct)) {
                item.hlsUrls.add(u);
                continue;
            }
            if (!("video/mp4".equals(ct) || u.contains(".mp4"))) continue;
            Variant v = new Variant();
            v.url = u;
            v.bitrate = o.optInt("bitrate", 0);
            v.width = o.optInt("width", 0);
            v.height = o.optInt("height", 0);
            if (v.width == 0 || v.height == 0) parseSize(u, v);
            item.mp4.add(v);
        }
    }

    private static String originalPhotoUrl(String u) {
        if (TextUtils.isEmpty(u)) return u;
        try {
            Uri uri = Uri.parse(u);
            String host = uri.getHost();
            if (host == null || !host.contains("twimg.com")) return u;
            String fmt = uri.getQueryParameter("format");
            if (TextUtils.isEmpty(fmt)) fmt = "jpg";
            Uri.Builder b = uri.buildUpon().clearQuery();
            b.appendQueryParameter("format", fmt);
            b.appendQueryParameter("name", "orig");
            return b.build().toString();
        } catch (Exception e) {
            return u;
        }
    }

    private static String photoExt(String u) {
        try {
            String f = Uri.parse(u).getQueryParameter("format");
            if ("png".equalsIgnoreCase(f)) return "png";
            if ("webp".equalsIgnoreCase(f)) return "webp";
        } catch (Exception ignored) { }
        return "jpg";
    }

    private static boolean isHls(String url, String ct) {
        return url.contains(".m3u8")
                || ct.contains("mpegURL")
                || ct.contains("mpegurl");
    }

    private static void parseSize(String url, Variant v) {
        Matcher m = SIZE_IN_URL.matcher(url);
        if (m.find()) {
            try {
                v.width = Integer.parseInt(m.group(1));
                v.height = Integer.parseInt(m.group(2));
            } catch (NumberFormatException ignored) { }
        }
    }

    /** 分辨率面积优先；面积相同（或都未知）时按码率决胜。 */
    private static Variant best(List<Variant> src) {
        return sortedCopy(src).get(0);
    }

    private static List<Variant> sortedCopy(List<Variant> src) {
        List<Variant> copy = new ArrayList<>(src);
        Collections.sort(copy, new Comparator<Variant>() {
            @Override public int compare(Variant a, Variant b) {
                long aa = a.area(), ba = b.area();
                if (aa > 0 && ba > 0 && aa != ba) return Long.compare(ba, aa);
                // 同分辨率画质等价时优先 progressive MP4：一次请求、兼容性最好
                if (aa > 0 && aa == ba && a.hls != b.hls) {
                    return a.hls ? 1 : -1;
                }
                return Long.compare(b.rate(), a.rate());
            }
        });
        return copy;
    }

    private static String syndicationToken(String id) {
        double x;
        try {
            x = (Double.parseDouble(id) / 1e15) * Math.PI;
        } catch (NumberFormatException e) {
            return "a";
        }
        StringBuilder sb = new StringBuilder();
        long whole = (long) Math.floor(x);
        sb.append(Long.toString(whole, 36));
        sb.append('.');
        double frac = x - whole;
        for (int i = 0; i < 16 && frac > 0; i++) {
            frac *= 36;
            int d = (int) Math.floor(frac);
            if (d > 35) d = 35;
            sb.append(Character.forDigit(d, 36));
            frac -= d;
        }
        return sb.toString().replace("0", "").replace(".", "");
    }

    // ---------------- 数据模型 ----------------

    private static final class Variant {
        String url;
        int bitrate;            // progressive MP4，bps
        int width;
        int height;
        boolean hls;
        long bandwidth;         // HLS BANDWIDTH，bps
        String mediaPlaylistUrl;

        long rate() { return hls ? bandwidth : bitrate; }

        long area() {
            return (width > 0 && height > 0) ? (long) width * height : 0L;
        }

        String label() {
            StringBuilder s = new StringBuilder();
            if (hls) s.append("HLS · ");
            s.append(width > 0 && height > 0 ? width + "×" + height : "分辨率未知");
            long r = rate();
            if (r > 0) s.append(" · ").append(r / 1000).append(" kbps");
            return s.toString();
        }
    }

    private static final class MediaItem {
        int kind;
        final List<Variant> mp4 = new ArrayList<>();
        final List<String> hlsUrls = new ArrayList<>();
        String imageUrl;
        String ext;
        int width;
        int height;

        String label() {
            if (kind == KIND_IMAGE) {
                StringBuilder s = new StringBuilder("图片 · 原图");
                if (width > 0 && height > 0) {
                    s.append(' ').append(width).append('×').append(height);
                }
                s.append(" · ").append(ext.toUpperCase(Locale.US));
                return s.toString();
            }
            return mp4.isEmpty() ? "视频 · 无可用画质" : "视频 · " + best(mp4).label();
        }
    }

    private static final class ResolveResult {
        final List<MediaItem> items = new ArrayList<>();
        int hlsOnlyCount;
        String source = "";
        String meta = "";
    }

    private static final class DownloadTask {
        final int ordinal;
        final MediaItem item;

        DownloadTask(int ordinal, MediaItem item) {
            this.ordinal = ordinal;
            this.item = item;
        }
    }
}
