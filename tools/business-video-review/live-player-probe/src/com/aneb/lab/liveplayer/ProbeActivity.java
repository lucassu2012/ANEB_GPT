package com.aneb.lab.liveplayer;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.Color;
import android.util.Log;
import android.view.Gravity;
import android.webkit.*;
import android.widget.*;
import java.util.regex.*;
import java.io.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Debug-only feasibility tool. No JS bridge, injection, storage access or navigation delegation. */
public final class ProbeActivity extends Activity {
    private static final String ID="7607319018776677682";
    private static final Pattern URL=Pattern.compile("https://open\\.douyin\\.com/player/video\\?vid=([0-9]{1,24})(?:&autoplay=[01])?");
    private static final String BASE="https://aneb-probe.invalid/";
    private static final String TAG="AnebPlayerQual";
    private static boolean official(android.net.Uri u){return u!=null&&"open.douyin.com".equalsIgnoreCase(u.getHost());}
    private static void requestError(String type,int code,WebResourceRequest req){
        Log.i(TAG,type+" code="+code+" official_host="+official(req.getUrl())+" main_frame="+req.isForMainFrame());
    }
    private final Handler handler=new Handler(Looper.getMainLooper());
    private FrameLayout stage;
    private TextView status,rate;
    private Button go,stop;
    private WebView web;
    private ProbeTraffic meter;
    private ProbeTraffic preflightMeter;
    private int preReads;
    private String metaResult;
    private String approved;
    private volatile boolean live=true;
    private boolean ready=false,begun=false;
    private volatile HttpsURLConnection connection;
    private long until;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        String input=getIntent().getStringExtra("playerUrl");
        Matcher m=URL.matcher(input==null?"":input);
        if(getIntent().getBooleanExtra("officialEmbedVerified",false)&&m.matches()&&m.group(1).equals(ID))
            approved="https://open.douyin.com/player/video?vid="+ID+"&autoplay=1";
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(Color.BLACK);setContentView(root);
        stage=new FrameLayout(this);stage.setBackgroundColor(0xff17171c);
        root.addView(stage,new LinearLayout.LayoutParams(-1,0,1f)); placeholder();
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(1);int pad=(int)(16*getResources().getDisplayMetrics().density);panel.setPadding(pad,pad,pad,pad);scroll.addView(panel);
        panel.addView(label("整机实时网络速率",20));rate=label("下载 —　上传 —",18);panel.addView(rate);
        panel.addView(label("上下行包含其他应用和系统流量，不是抖音专属速率。",14));
        status=label(approved==null?"未准入：仅接受本次已核验的官方播放器地址。":"已准入固定作品；点击 GO 尝试自动播放，最多 30 秒。",14);panel.addView(status);
        go=new Button(this);go.setText("GO");go.setEnabled(false);go.setOnClickListener(v->startRun());panel.addView(go);
        stop=new Button(this);stop.setText("停止");stop.setEnabled(false);stop.setOnClickListener(v->end("已手动停止。"));panel.addView(stop);
        if(approved!=null){
            status.setText("正在核对官方元数据并预热播放器；尚未请求媒体。");
            handler.post(()->{if(!live)return;try{warm();Log.i(TAG,"webview_ready");}catch(RuntimeException e){Log.i(TAG,"webview_error code=initialization");end("WebView 预热失败；未开放 GO。");return;}
                preflightMeter=new ProbeTraffic(this);preflightMeter.start();handler.postDelayed(preflight,2000);
                handler.postDelayed(timeout,9000);new Thread(this::metadata,"fixed-metadata").start();});
        }
    }
    private final Runnable preflight=new Runnable(){public void run(){
        if(!live||preflightMeter==null)return;
        String value=preflightMeter.sample();preReads++;rate.setText("准备阶段："+value);Log.i(TAG,"device_preflight_rate "+value);
        if(preReads<3)handler.postDelayed(this,2000);
        else{preflightMeter.reset();preflightMeter=null;finishMetadata();}
    }};
    private final Runnable timeout=()->{if(live&&!ready){Log.i(TAG,"metadata_error code=deadline");end("官方元数据核验超时；未开放 GO，不重试。");}};
    private void metadata(){
        String reason="transport";HttpsURLConnection c=null;
        try{
            c=(HttpsURLConnection)new java.net.URL("https://open.douyin.com/api/douyin/v1/video/get_iframe_by_video?video_id="+ID).openConnection();connection=c;
            if(!live)return;
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(3500);c.setReadTimeout(3500);c.setUseCaches(false);
            int http=c.getResponseCode();reason="http_"+http;
            if(http==200){reason="invalid_json";
                byte[] bytes=new byte[2048];ByteArrayOutputStream body=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()){int n;while((n=in.read(bytes))!=-1){if(body.size()+n>65536)throw new IOException("size");body.write(bytes,0,n);}}
                JSONObject j=new JSONObject(body.toString("UTF-8"));int err=j.getInt("err_no");reason="api_"+err;
                if(err==0){reason="iframe_id";String html=j.getJSONObject("data").getString("iframe_code");
                    Matcher src=Pattern.compile("(?i)<iframe\\b[^>]*?\\s+src\\s*=\\s*(['\"])([^'\"]+)\\1").matcher(html);
                    if(src.find()){Matcher match=URL.matcher(src.group(2).replace("&amp;","&"));
                        if(match.matches()&&ID.equals(match.group(1)))reason="ok";}
                }
            }
        }catch(Exception e){if("transport".equals(reason))reason=e instanceof java.net.SocketTimeoutException?"timeout":"transport";}
        finally{if(c!=null)c.disconnect();connection=null;}
        final String result=reason;
        handler.post(()->{if(!live)return;handler.removeCallbacks(timeout);metaResult=result;finishMetadata();});
    }
    private void finishMetadata(){
        if(!live||metaResult==null||preReads<3)return;
        if(!"ok".equals(metaResult)){Log.i(TAG,"metadata_error code="+metaResult);end("官方元数据未通过："+metaResult+"；未开放 GO。");return;}
        ready=true;go.setEnabled(true);status.setText("已准入固定作品；点击 GO 尝试自动播放，最多 30 秒。");Log.i(TAG,"readiness_ok http=200 err_no=0 vid_match=true webview_ready=true");
    }
    private TextView label(String value,int size){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(0xffe4e6ea);return t;}
    private void placeholder(){TextView t=label("固定作品 · 官方播放器",18);t.setGravity(Gravity.CENTER);stage.addView(t,new FrameLayout.LayoutParams(-1,-1));}
    @SuppressWarnings("SetJavaScriptEnabled")
    private void warm(){
        web=new WebView(this);
        WebSettings cfg=web.getSettings();cfg.setJavaScriptEnabled(true);cfg.setDomStorageEnabled(true);cfg.setMediaPlaybackRequiresUserGesture(false);
        cfg.setAllowFileAccess(false);cfg.setAllowContentAccess(false);cfg.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        cfg.setGeolocationEnabled(false);cfg.setJavaScriptCanOpenWindowsAutomatically(false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){
                // Never route link clicks, top-level navigation, or external application schemes.
                return req.hasGesture()||req.isForMainFrame()||!"https".equals(req.getUrl().getScheme());
            }
            @Override public void onReceivedError(WebView view,WebResourceRequest req,WebResourceError error){requestError("resource_error",error.getErrorCode(),req);}
            @Override public void onReceivedHttpError(WebView view,WebResourceRequest req,WebResourceResponse response){requestError("http_error",response.getStatusCode(),req);}
            @Override public void onReceivedSslError(WebView view,SslErrorHandler h,android.net.http.SslError e){
                h.cancel();String url=e.getUrl();
                Log.i(TAG,"ssl_error code="+e.getPrimaryError()+" official_host="+official(url==null?null:android.net.Uri.parse(url))+" main_frame=unknown");
                if(view==web)status.setText("TLS 验证失败；未放行。");
            }
        });
        web.setWebChromeClient(new WebChromeClient(){@Override public void onPermissionRequest(PermissionRequest req){req.deny();}});
    }
    private void startRun(){
        if(!live||!ready||begun||web==null)return;
        begun=true;Log.i(TAG,"native_go");go.setEnabled(false);stop.setEnabled(true);stage.removeAllViews();stage.addView(web,new FrameLayout.LayoutParams(-1,-1));
        status.setText("已请求官方播放器；是否真实播放须看连续画面，网页加载不是首帧。");
        web.loadDataWithBaseURL(BASE,"<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><style>html,body,iframe{width:100%;height:100%;margin:0;border:0;background:black;display:block}</style><iframe title='官方固定作品' allow='autoplay' src='"+approved.replace("&","&amp;")+"'></iframe>","text/html","UTF-8",null);
        Log.i(TAG,"player_navigation_dispatched");meter=new ProbeTraffic(this);meter.start();until=SystemClock.elapsedRealtime()+30000;
        handler.post(tick);
    }
    private final Runnable tick=new Runnable(){public void run(){
        if(web==null)return;
        long left=until-SystemClock.elapsedRealtime();
        if(left<=0){end("30 秒已到，播放器与采样已停止。");return;}
        String reading=meter.sample();rate.setText(reading);Log.i(TAG,"device_rate "+reading);handler.postDelayed(this,Math.min(1000,left));
    }};
    private void end(String message){
        live=false;HttpsURLConnection pending=connection;if(pending!=null)new Thread(pending::disconnect,"close-metadata").start();
        handler.removeCallbacks(preflight);if(preflightMeter!=null){preflightMeter.reset();preflightMeter=null;}
        handler.removeCallbacks(timeout);handler.removeCallbacks(tick);if(meter!=null){meter.reset();meter=null;}
        if(web!=null){WebView w=web;web=null;w.stopLoading();w.onPause();stage.removeView(w);w.destroy();stage.removeAllViews();placeholder();}
        rate.setText("下载 —　上传 —");status.setText(message);stop.setEnabled(false);go.setEnabled(false);
    }
    @Override protected void onPause(){if(live)end("已离开前台；不会自动续播或采样。");super.onPause();}
}
