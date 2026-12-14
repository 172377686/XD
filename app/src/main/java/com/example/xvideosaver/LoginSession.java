package com.example.xvideosaver;

/**
 * 同进程内传递「用户自己 WebView 会话」里观察到的响应。
 *
 * 只在本机内存里暂存，不写文件、不上传、不持久化到任何服务端。
 * 凭证本体始终留在系统 WebView 的 CookieManager 里，App 不读取密码。
 */
public final class LoginSession {

    /** 从 x.com WebView 会话里读到的 cookie 串（仅用于给本机 HTTP 请求附加同源凭证）。 */
    public static volatile String cookies = null;

    /** 用户是否已在本应用 WebView 里登录。 */
    public static volatile boolean loggedIn = false;

    /** 登录态下打开某条推文时，页面自己收到的 GraphQL 响应文本（最近一条有效）。 */
    public static volatile String lastResponse = null;

    /** lastResponse 对应的推文 ID，用于避免把别的推文数据混进来。 */
    public static volatile String lastTweetId = null;

    /** 会话响应是否有更新，MainActivity 消费后清零。 */
    public static volatile boolean fresh = false;

    private LoginSession() { }

    /** 保留较大的有效响应，避免把小错误响应覆盖掉抓到的完整数据。 */
    public static synchronized void offer(String json, String tweetId) {
        if (json == null || json.length() < 200) return;
        if (lastResponse != null && lastResponse.length() > json.length()
                && tweetId != null && tweetId.equals(lastTweetId)) {
            return;
        }
        lastResponse = json;
        lastTweetId = tweetId;
        loggedIn = true;
        fresh = true;
    }

    public static synchronized void clear() {
        cookies = null;
        loggedIn = false;
        lastResponse = null;
        lastTweetId = null;
        fresh = false;
    }
}
