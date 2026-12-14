package com.example.xvideosaver;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 本机 WebView 自助登录页。
 *
 * 只做两件事：
 *  1. 让用户自己在 x.com 官方页面登录（App 不接触账号密码）；
 *  2. 在同一已登录会话里打开用户指定的推文，观察页面自己收到的 GraphQL 响应，
 *     把响应文本交给 LoginSession，由 MainActivity 解析出媒体直链。
 *
 * 这等同于在浏览器 DevTools 的 Network 面板里查看自己会话收到的内容，
 * 不注入他人凭证、不伪造客户端签名、不规避平台技术保护措施。
 * 因此只能拿到「该登录账号本人有权查看」的内容。
 */
public class LoginActivity extends Activity {

    private static final String LOGIN_URL = "https://x.com/i/flow/login";

    /** Hook 页面自身的 fetch / XHR，仅把响应文本回传本机 Java，不改写任何请求或响应。 */
    private static final String HOOK_JS =
        "(function(){\n"
      + " if(window.__xvHooked){return;} window.__xvHooked=true;\n"
      + " function push(u,t){\n"
      + "   try{ if(!t||t.length<200) return; u=String(u||'');\n"
      + "     if(/graphql|TweetDetail|tweet_result|statuses/i.test(u)){\n"
      + "       window.__XVBridge.onJson(t,u);\n"
      + "     }\n"
      + "   }catch(e){}\n"
      + " }\n"
      + " var o=XMLHttpRequest.prototype.open, s=XMLHttpRequest.prototype.send;\n"
      + " XMLHttpRequest.prototype.open=function(m,u){this.__xvu=u;return o.apply(this,arguments);};\n"
      + " XMLHttpRequest.prototype.send=function(){\n"
      + "   var self=this;\n"
      + "   this.addEventListener('load',function(){push(self.__xvu,self.responseText);});\n"
      + "   return s.apply(this,arguments);\n"
      + " };\n"
      + " if(window.fetch){var f=window.fetch;\n"
      + "   window.fetch=function(){\n"
      + "     var u=(arguments[0]&&arguments[0].url)||arguments[0];\n"
      + "     return f.apply(this,arguments).then(function(r){\n"
      + "       try{r.clone().text().then(function(t){push(u,t);});}catch(e){}\n"
      + "       return r;\n"
      + "     });\n"
      + "   };\n"
      + " }\n"
      + "})();";

    private WebView web;
    private EditText urlInput;
    private TextView status;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private String currentTweetId = null;
    private int captured = 0;
    private final Runnable rehook = new Runnable() {
        @Override public void run() {
            if (web != null) web.evaluateJavascript(HOOK_JS, null);
            ui.postDelayed(this, 2500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);

        web = findViewById(R.id.web);
        urlInput = findViewById(R.id.login_url);
        status = findViewById(R.id.login_status);
        Button openBtn = findViewById(R.id.login_open);
        Button grabBtn = findViewById(R.id.login_grab);
        Button doneBtn = findViewById(R.id.login_done);
        Button logoutBtn = findViewById(R.id.login_logout);

        configureWebView();

        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openLogin(); }
        });
        grabBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { grabTweet(); }
        });
        doneBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        logoutBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { logout(); }
        });

        // 从主界面分享/带过来的链接预填
        String extra = getIntent().getStringExtra("tweet_url");
        if (!TextUtils.isEmpty(extra)) urlInput.setText(extra);

        CookieManager cm = CookieManager.getInstance();
        String ck = cm.getCookie("https://x.com");
        boolean hasSession = !TextUtils.isEmpty(ck)
                && (ck.contains("auth_token=") || ck.contains("ct0="));
        LoginSession.cookies = ck;
        LoginSession.loggedIn = hasSession;
        updateStatus(hasSession ? "检测到已有登录会话（本机 WebView Cookie）" : "未登录，点「打开 X 登录页」自行登录");
        appendStatus("凭证只留在本机，App 不读取密码、不上传任何数据。");
        appendStatus("只能查看该账号本人有权查看的内容；不绕过关注关系、付费墙或技术保护。");

        web.loadUrl(LOGIN_URL);
        ui.postDelayed(rehook, 1500);
    }

    private void configureWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(false);
        s.setUseWideViewPort(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setUserAgentString(
                "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 "
              + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                view.evaluateJavascript(HOOK_JS, null);
                refreshCookies();
            }
            @Override public void onPageFinished(WebView view, String url) {
                view.evaluateJavascript(HOOK_JS, null);
                refreshCookies();
            }
        });
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= 21) {
            cm.setAcceptThirdPartyCookies(web, true);
        }
        web.addJavascriptInterface(new Bridge(), "__XVBridge");
    }

    private final class Bridge {
        @JavascriptInterface
        public void onJson(final String json, final String url) {
            ui.post(new Runnable() {
                @Override public void run() {
                    LoginSession.offer(json, currentTweetId);
                    captured++;
                    appendStatus("已捕获页面响应 #" + captured + "（"
                            + (json.length() / 1024) + " KB）");
                }
            });
        }
    }

    private void refreshCookies() {
        try {
            String ck = CookieManager.getInstance().getCookie("https://x.com");
            LoginSession.cookies = ck;
            if (!TextUtils.isEmpty(ck)
                    && (ck.contains("auth_token=") || ck.contains("ct0="))) {
                if (!LoginSession.loggedIn) {
                    LoginSession.loggedIn = true;
                    updateStatus("✓ 已登录（本机会话）");
                }
            }
        } catch (Exception ignored) { }
    }

    private void openLogin() {
        currentTweetId = null;
        web.loadUrl(LOGIN_URL);
        appendStatus("打开官方登录页，请在页面里自行完成登录。");
    }

    private void grabTweet() {
        String raw = urlInput.getText().toString().trim();
        if (TextUtils.isEmpty(raw)) {
            Toast.makeText(this, "请先粘贴推文链接", Toast.LENGTH_SHORT).show();
            return;
        }
        java.util.regex.Matcher m =
                java.util.regex.Pattern.compile("status(?:es)?/(\\d{10,})").matcher(raw);
        if (!m.find()) {
            Toast.makeText(this, "没找到推文 ID", Toast.LENGTH_SHORT).show();
            return;
        }
        currentTweetId = m.group(1);
        refreshCookies();
        if (!LoginSession.loggedIn) {
            Toast.makeText(this, "请先登录，再打开推文", Toast.LENGTH_SHORT).show();
            return;
        }
        captured = 0;
        LoginSession.lastResponse = null;
        LoginSession.lastTweetId = currentTweetId;
        LoginSession.fresh = false;
        appendStatus("→ 用当前会话打开推文 " + currentTweetId + "，等待页面加载媒体数据…");
        web.loadUrl("https://x.com/i/status/" + currentTweetId);
        web.evaluateJavascript(HOOK_JS, null);
        // 页面是 SPA，稍后补一次注入并提示
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                web.evaluateJavascript(HOOK_JS, null);
                if (captured == 0) {
                    appendStatus("还没捕获到响应，可上下滑动页面或点开视频再等几秒。");
                }
            }
        }, 6000);
    }

    private void logout() {
        CookieManager cm = CookieManager.getInstance();
        cm.removeAllCookies(null); // minSdk 26，无需旧 API 分支
        cm.flush();
        LoginSession.clear();
        web.clearCache(true);
        captured = 0;
        updateStatus("已退出并清除本机会话 Cookie");
        web.loadUrl(LOGIN_URL);
    }

    private void updateStatus(String s) {
        status.setText(s);
    }

    private void appendStatus(String s) {
        status.setText(status.getText().toString() + "\n" + s);
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.postDelayed(rehook, 1000);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(rehook);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(rehook);
        if (web != null) {
            web.removeJavascriptInterface("__XVBridge");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
