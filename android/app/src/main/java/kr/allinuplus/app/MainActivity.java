package kr.allinuplus.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * 올인U+ v2.2 — 오프라인 내장(assets) WebView 앱.
 * - assets/index.html + assets/fonts/*.woff2 를 https://appassets.androidplatform.net/ 로 서빙
 *   (shouldInterceptRequest 로 AssetManager 에서 직접 읽음 — 인터넷 불필요, localStorage 영구 보존)
 * - tel: / sms: / mailto: / http(s) 외부 링크는 안드로이드 기본 전화·문자·브라우저 앱으로 전달
 * - 뒤로가기: WebView 히스토리가 있으면 뒤로, 없으면 앱 종료
 */
public class MainActivity extends Activity {

    private static final String APP_HOST = "appassets.androidplatform.net";
    private static final String START_URL = "https://" + APP_HOST + "/index.html";

    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setStatusBarColor(Color.parseColor("#E6007E"));
        getWindow().setNavigationBarColor(Color.parseColor("#FFFFFF"));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            int flags = getWindow().getDecorView().getSystemUiVisibility()
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            getWindow().getDecorView().setSystemUiVisibility(flags);
        }

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#F5F4F8"));
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setTextZoom(100);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);

        web.setWebViewClient(new WebViewClient() {

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if (u != null && "https".equalsIgnoreCase(u.getScheme())
                        && APP_HOST.equalsIgnoreCase(u.getHost())) {
                    return serveAsset(u.getPath());
                }
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return false;
                return handleUrl(request.getUrl().toString());
            }

            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(url);
            }
        });

        setContentView(web);

        if (savedInstanceState == null) {
            web.loadUrl(START_URL);
        } else {
            web.restoreState(savedInstanceState);
        }
    }

    /** 앱 도메인 링크만 WebView 안에서 처리하고, 전화·문자·메일·외부 웹은 기본 앱으로 넘긴다. */
    private boolean handleUrl(String url) {
        if (url == null) return false;
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();

        // 내장 앱 링크는 WebView 안에서 그대로 이동
        if (("https".equals(scheme) || "http".equals(scheme)) && APP_HOST.equalsIgnoreCase(uri.getHost())) {
            return false;
        }
        // 앱 내부 동작
        if ("file".equals(scheme) || "about".equals(scheme) || "data".equals(scheme)
                || "blob".equals(scheme) || "javascript".equals(scheme)) {
            return false;
        }
        // 외부 앱으로 전달: tel / sms / smsto / mailto / http(s) / intent
        if ("tel".equals(scheme) || "sms".equals(scheme) || "smsto".equals(scheme)
                || "mailto".equals(scheme) || "http".equals(scheme) || "https".equals(scheme)
                || "intent".equals(scheme)) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, "열 수 있는 앱이 없어요", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "앱을 열지 못했어요", Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        // 그 밖의 알 수 없는 스킴은 WebView 오류 페이지 대신 무시
        return true;
    }

    /** 앱 assets 폴더에서 파일을 읽어 https://appassets.androidplatform.net/ 응답으로 돌려준다. */
    private WebResourceResponse serveAsset(String path) {
        String p = path == null ? "" : path;
        while (p.startsWith("/")) p = p.substring(1);
        if (p.isEmpty()) p = "index.html";

        String mime = guessMime(p);
        try {
            InputStream is = getAssets().open(p);
            String enc = (mime.startsWith("text/") || mime.contains("javascript")
                    || mime.contains("json") || mime.contains("svg")) ? "utf-8" : null;
            WebResourceResponse res = new WebResourceResponse(mime, enc, is);
            Map<String, String> headers = new HashMap<String, String>();
            headers.put("Cache-Control", "no-cache");
            headers.put("Access-Control-Allow-Origin", "*");
            res.setResponseHeaders(headers);
            res.setStatusCodeAndReasonPhrase(200, "OK");
            return res;
        } catch (IOException e) {
            Map<String, String> headers = new HashMap<String, String>();
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                    headers, new ByteArrayInputStream(new byte[0]));
        }
    }

    private static String guessMime(String p) {
        String q = p.toLowerCase();
        if (q.endsWith(".html") || q.endsWith(".htm")) return "text/html";
        if (q.endsWith(".css")) return "text/css";
        if (q.endsWith(".js")) return "application/javascript";
        if (q.endsWith(".json")) return "application/json";
        if (q.endsWith(".woff2")) return "font/woff2";
        if (q.endsWith(".woff")) return "font/woff";
        if (q.endsWith(".ttf")) return "font/ttf";
        if (q.endsWith(".otf")) return "font/otf";
        if (q.endsWith(".svg")) return "image/svg+xml";
        if (q.endsWith(".png")) return "image/png";
        if (q.endsWith(".jpg") || q.endsWith(".jpeg")) return "image/jpeg";
        if (q.endsWith(".webp")) return "image/webp";
        if (q.endsWith(".ico")) return "image/x-icon";
        if (q.endsWith(".txt")) return "text/plain";
        return "application/octet-stream";
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.loadUrl("about:blank");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
