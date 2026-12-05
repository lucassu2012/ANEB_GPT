package com.aneb.lab.liveplayer;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.Color;
import android.util.Log;
import android.util.Base64;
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
    private static final String BASE="https://appassets.androidplatform.net/assets/probe.html";
    private volatile byte[] shellHtml;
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
    private boolean control;
    private boolean hostPageGo,hostDrawn,hostReadyLogged,initialSubframeAccepted;
    private boolean officialPlayKey;
    private static final String DEFAULT_SRC="https://open.douyin.com/player/video?vid="+ID;
    private static boolean defaultOfficial(String url){return DEFAULT_SRC.equals(url)||(DEFAULT_SRC+"&autoplay=0").equals(url);}
    private final Runnable refreshCover=new Runnable(){public void run(){
        if(!live||begun||!officialPlayKey||frames==null)return;
        if(hostDrawn&&mainFrameIsOwned(web)&&hasWindowFocus())frames.cover(web);
        handler.postDelayed(this,2000);
    }};
    private boolean mainFrameIsOwned(WebView v){return v!=null&&v==web&&BASE.equals(v.getUrl());}
    private OwnedFrames frames;
    private volatile boolean live=true;
    private boolean ready=false,begun=false;
    private volatile HttpsURLConnection connection;
    private long until;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        String input=getIntent().getStringExtra("playerUrl");
        String mode=getIntent().getStringExtra("mode");
        hostPageGo=getIntent().getBooleanExtra("hostPageGo",false);
        control="control".equals(mode);
        officialPlayKey=getIntent().getBooleanExtra("officialPlayKey",false);
        if(officialPlayKey&&(hostPageGo||control||!defaultOfficial(input))){live=false;finish();return;}
        Matcher m=URL.matcher(input==null?"":input);
        if("official".equals(mode)&&getIntent().getBooleanExtra("officialEmbedVerified",false)&&m.matches()&&m.group(1).equals(ID))
            approved=officialPlayKey?DEFAULT_SRC+"&autoplay=0":DEFAULT_SRC+"&autoplay=1";
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(Color.BLACK);setContentView(root);
        if(getIntent().getBooleanExtra("captureOwnWindow",false)&&("control".equals(mode)||"official".equals(mode))){
            try {frames=new OwnedFrames(this,root,mode);}
            catch(IOException error){Log.e("AnebOwnedFrames","init_failed "+error.getClass().getSimpleName());}
        }
        stage=new FrameLayout(this);stage.setBackgroundColor(0xff17171c);
        root.addView(stage,new LinearLayout.LayoutParams(-1,0,1f)); placeholder();
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        LinearLayout panel=new LinearLayout(this);panel.setOrientation(1);int pad=(int)(16*getResources().getDisplayMetrics().density);panel.setPadding(pad,pad,pad,pad);scroll.addView(panel);
        panel.addView(label("整机实时网络速率",20));rate=label("下载 —　上传 —",18);panel.addView(rate);
        panel.addView(label("上下行包含其他应用和系统流量，不是抖音专属速率。",14));
        status=label(approved==null?"未准入：仅接受本次已核验的官方播放器地址。":"已准入固定作品；点击 GO 尝试自动播放，最多 30 秒。",14);panel.addView(status);
        go=new Button(this);go.setText("GO");go.setEnabled(false);go.setOnClickListener(v->startRun());panel.addView(go);
        go.setFilterTouchesWhenObscured(true);
        if(hostPageGo||officialPlayKey)go.setVisibility(android.view.View.GONE);
        go.addOnLayoutChangeListener((v,l,t,r,bt,ol,ot,or,ob)->{if(frames!=null){frames.clearGo();readyFrame();}});
        scroll.setOnScrollChangeListener((android.view.View v,int x,int y,int oldX,int oldY)->{if(frames!=null){frames.clearGo();readyFrame();}});
        stop=new Button(this);stop.setText("停止");stop.setEnabled(false);stop.setOnClickListener(v->end("已手动停止。"));panel.addView(stop);
        if(approved!=null||control){
            status.setText(control?"离线对照：准备本机 8 秒数字影片，尚未播放。":"正在核对官方元数据并预热播放器；尚未请求媒体。");
            handler.post(()->{if(!live)return;try{warm();Log.i(TAG,"webview_ready");}catch(RuntimeException e){Log.i(TAG,"webview_error code=initialization");end("WebView 预热失败；未开放 GO。");return;}
                if(control){
                    try(InputStream in=getAssets().open("timeline.webm")){
                        ByteArrayOutputStream blob=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;
                        while((n=in.read(buf))!=-1){if(blob.size()+n>1048576)throw new IOException();blob.write(buf,0,n);}
                        String video="<meta name=viewport content='width=device-width,initial-scale=1'><style>html,body,video{width:100%;height:100%;margin:0;background:black;display:block}</style><video muted autoplay playsinline src='data:video/webm;base64,"+Base64.encodeToString(blob.toByteArray(),Base64.NO_WRAP)+"'></video>";
                        approved="data:text/html;base64,"+Base64.encodeToString(video.getBytes("UTF-8"),Base64.NO_WRAP);
                        ready=true;go.setEnabled(!hostPageGo);status.setText("本机影片就绪。点击 GO 后观察数字 00 至 07 和移动圆点；不是抖音作品。");Log.i(TAG,"control_ready");prepareButton();
                    }catch(IOException e){Log.i(TAG,"control_error code=asset");end("本机影片不可读取；未开放 GO。");}
                    return;
                }
                if(!officialPlayKey){preflightMeter=new ProbeTraffic(this);preflightMeter.start();handler.postDelayed(preflight,2000);}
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
                    if(src.find()){String decoded=src.group(2).replace("&amp;","&");Matcher match=URL.matcher(decoded);
                        if(match.matches()&&ID.equals(match.group(1))&&(!officialPlayKey||defaultOfficial(decoded))){
                            if(officialPlayKey)approved=decoded;
                            reason="ok";
                        }}
                }
            }
        }catch(Exception e){if("transport".equals(reason))reason=e instanceof java.net.SocketTimeoutException?"timeout":"transport";}
        finally{if(c!=null)c.disconnect();connection=null;}
        final String result=reason;
        handler.post(()->{if(!live)return;handler.removeCallbacks(timeout);metaResult=result;finishMetadata();});
    }
    private void finishMetadata(){
        if(!live||metaResult==null||(!officialPlayKey&&preReads<3))return;
        if(!"ok".equals(metaResult)){Log.i(TAG,"metadata_error code="+metaResult);end("官方元数据未通过："+metaResult+"；未开放 GO。");return;}
        ready=true;go.setEnabled(!hostPageGo&&!officialPlayKey);status.setText(officialPlayKey?"点作品封面上的官方播放键，同时开始测量整机网络。":"已准入固定作品；点击 GO 尝试自动播放，最多 30 秒。");Log.i(TAG,"readiness_ok http=200 err_no=0 vid_match=true webview_ready=true");prepareButton();
    }
    private void prepareButton(){
        if(officialPlayKey){
            stage.removeAllViews();stage.addView(web,new FrameLayout.LayoutParams(-1,-1));
            web.setFilterTouchesWhenObscured(true);
            shellHtml=officialPage().getBytes(java.nio.charset.StandardCharsets.UTF_8);web.loadUrl(BASE);
            Log.i(TAG,"player_navigation_dispatched");handler.post(refreshCover);return;
        }
        if(!hostPageGo){readyFrame();return;}
        stage.removeAllViews();stage.addView(web,new FrameLayout.LayoutParams(-1,-1));
        web.setFilterTouchesWhenObscured(true);
        web.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(!begun&&frames!=null){frames.clearGo();readyFrame();}});
        shellHtml=HostGoPage.html(approved);web.loadUrl(BASE);
    }
    private TextView label(String value,int size){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(0xffe4e6ea);return t;}
    private void placeholder(){TextView t=label(control?"离线对照 · 8 秒数字影片":"固定作品 · 官方播放器",18);t.setGravity(Gravity.CENTER);stage.addView(t,new FrameLayout.LayoutParams(-1,-1));}
    @SuppressWarnings("SetJavaScriptEnabled")
    private void warm(){
        web=officialPlayKey?new WebView(this){
            private boolean candidate;private long down;private float x,y;
            @Override public boolean dispatchTouchEvent(android.view.MotionEvent ev){
                int act=ev.getActionMasked();final int slop=android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
                boolean visible=live&&ready&&!begun&&hostDrawn&&mainFrameIsOwned(this)&&hasWindowFocus()&&getWindowVisibility()==android.view.View.VISIBLE;
                boolean clean=visible&&ev.isFromSource(android.view.InputDevice.SOURCE_TOUCHSCREEN)&&ev.getPointerCount()==1
                    &&(ev.getFlags()&(android.view.MotionEvent.FLAG_WINDOW_IS_OBSCURED|android.view.MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))==0;
                if(act==android.view.MotionEvent.ACTION_DOWN){candidate=clean;down=ev.getEventTime();x=ev.getX();y=ev.getY();}
                if(!clean||act==android.view.MotionEvent.ACTION_CANCEL||Math.hypot(ev.getX()-x,ev.getY()-y)>slop)candidate=false;
                boolean tap=act==android.view.MotionEvent.ACTION_UP&&candidate&&ev.getEventTime()-down<=android.view.ViewConfiguration.getLongPressTimeout()
                    &&ev.getX()>=0&&ev.getX()<getWidth()&&ev.getY()>=0&&ev.getY()<getHeight();
                boolean handled=super.dispatchTouchEvent(ev);
                if(act==android.view.MotionEvent.ACTION_UP){candidate=false;if(tap&&handled)startRun();}
                return handled;
            }
        }:new WebView(this);
        WebSettings cfg=web.getSettings();cfg.setJavaScriptEnabled(true);cfg.setDomStorageEnabled(true);cfg.setMediaPlaybackRequiresUserGesture(officialPlayKey);
        cfg.setAllowFileAccess(false);cfg.setAllowContentAccess(false);cfg.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        cfg.setGeolocationEnabled(false);cfg.setJavaScriptCanOpenWindowsAutomatically(false);
        web.setWebViewClient(new WebViewClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest req){
                String host=req.getUrl().getHost();
                if("appassets.androidplatform.net".equals(host)||control){
                    byte[] page=shellHtml;
                    if(page!=null&&BASE.equals(req.getUrl().toString())&&"GET".equals(req.getMethod()))
                        return new WebResourceResponse("text/html","UTF-8",new ByteArrayInputStream(page));
                    // data: media is decoded locally; never forward control HTTP(S) to a network.
                    String scheme=req.getUrl().getScheme();
                    if("http".equals(scheme)||"https".equals(scheme))return new WebResourceResponse("text/plain","UTF-8",403,"Forbidden",null,new ByteArrayInputStream(new byte[0]));
                }
                return null;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){
                // Never route link clicks, top-level navigation, or external application schemes.
                boolean denied=req.hasGesture()||req.isForMainFrame()||!(control?"data":"https").equals(req.getUrl().getScheme());
                if(hostPageGo && !initialSubframeAccepted && mainFrameIsOwned(view) && !req.isForMainFrame() && approved!=null && approved.equals(req.getUrl().toString())){
                    initialSubframeAccepted=true;denied=false;Log.i(TAG,"fixed_subframe_initial_navigation");
                }
                if(denied)Log.i(TAG,"host_navigation_blocked gesture="+req.hasGesture()+" main_frame="+req.isForMainFrame()+" official_host="+official(req.getUrl()));
                return denied;
            }
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap icon){if(v==web&&begun)Log.i(TAG,"main_document_start");}
            @Override public void onPageFinished(WebView v,String url){
                if((hostPageGo||officialPlayKey)&&live&&ready&&!begun&&BASE.equals(url)&&mainFrameIsOwned(v)){
                    v.postVisualStateCallback(1,new WebView.VisualStateCallback(){public void onComplete(long id){
                        if(live&&!begun&&mainFrameIsOwned(v)){hostDrawn=true;if(officialPlayKey)Log.i(TAG,"official_player_ready");readyFrame();}
                    }});
                }
                if(v==web&&begun)Log.i(TAG,"main_document_finished_not_playback");
            }
            @Override public void onPageCommitVisible(WebView v,String url){if(v==web&&begun)Log.i(TAG,"main_document_visible_not_playback");}
            @Override public boolean onRenderProcessGone(WebView v,RenderProcessGoneDetail d){
                if(v==web){Log.i(TAG,"renderer_gone crashed="+d.didCrash());web=null;stage.removeView(v);v.destroy();end("播放器渲染进程已结束；没有据此判定播放。");}return true;
            }
            @Override public void onReceivedError(WebView view,WebResourceRequest req,WebResourceError error){requestError("resource_error",error.getErrorCode(),req);}
            @Override public void onReceivedHttpError(WebView view,WebResourceRequest req,WebResourceResponse response){requestError("http_error",response.getStatusCode(),req);}
            @Override public void onReceivedSslError(WebView view,SslErrorHandler h,android.net.http.SslError e){
                h.cancel();String url=e.getUrl();
                Log.i(TAG,"ssl_error code="+e.getPrimaryError()+" official_host="+official(url==null?null:android.net.Uri.parse(url))+" main_frame=unknown");
                if(view==web)status.setText("TLS 验证失败；未放行。");
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onPermissionRequest(PermissionRequest req){req.deny();}
            @Override public void onReceivedTitle(WebView v,String title){
                if(!hostPageGo||!live||!ready||begun||!HostGoPage.SIGNAL.equals(title)||!mainFrameIsOwned(v))return;
                // Only the exact top-level appassets document is evaluated. The cross-origin
                // iframe cannot set this bit; its title/events never authorize the timer.
                v.evaluateJavascript("document.documentElement.dataset.trustedGo==='1'&&document.querySelectorAll('body>iframe').length===1",value->{
                    if("true".equals(value)&&live&&ready&&!begun&&mainFrameIsOwned(v))startRun();
                });
            }
        });
    }
    private void startRun(){
        if(!live||!ready||begun||web==null)return;
        begun=true;until=SystemClock.elapsedRealtime()+30000;
        Log.i(TAG,officialPlayKey?"official_player_touch_up":hostPageGo?"host_trusted_go trusted=true active=true":"native_go");go.setEnabled(false);stop.setEnabled(true);
        if(!hostPageGo&&!officialPlayKey){stage.removeAllViews();stage.addView(web,new FrameLayout.LayoutParams(-1,-1));}
        if(frames!=null)frames.start();
        Log.i(TAG,"webview_hardware_accelerated="+web.isHardwareAccelerated());
        status.setText(control?"已请求本机视频；核对画面中的逐秒数字与运动。":"已请求官方播放器；是否真实播放须看连续画面，网页加载不是首帧。");
        if(!hostPageGo&&!officialPlayKey){shellHtml=officialPage().getBytes(java.nio.charset.StandardCharsets.UTF_8);web.loadUrl(BASE);}
        if(!officialPlayKey)Log.i(TAG,"player_navigation_dispatched");
        if(officialPlayKey)status.setText("已从播放器触摸开始采样；仅凭触摸不能判定首帧。");
        meter=new ProbeTraffic(this);meter.start();
        handler.post(tick);
    }
    private String officialPage(){return "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><style>html,body,iframe{width:100%;height:100%;margin:0;border:0;background:black;display:block}</style><iframe title='固定作品' width='2160' height='3840' frameborder='0' referrerpolicy='unsafe-url' allowfullscreen allow='autoplay' src='"+approved.replace("&","&amp;")+"'></iframe>";}
    private final Runnable tick=new Runnable(){public void run(){
        if(web==null)return;
        long left=until-SystemClock.elapsedRealtime();
        if(left<=0){end("30 秒已到，播放器与采样已停止。");return;}
        String reading=meter.sample();rate.setText(reading);Log.i(TAG,"device_rate "+reading);handler.postDelayed(this,Math.min(1000,left));
    }};
    private void end(String message){
        Log.i(TAG,"session_stop started="+begun);
        live=false;HttpsURLConnection pending=connection;if(pending!=null)new Thread(pending::disconnect,"close-metadata").start();
        handler.removeCallbacks(preflight);if(preflightMeter!=null){preflightMeter.reset();preflightMeter=null;}
        handler.removeCallbacks(timeout);handler.removeCallbacks(tick);if(meter!=null){meter.reset();meter=null;}
        if(web!=null){WebView w=web;web=null;w.stopLoading();w.onPause();stage.removeView(w);w.destroy();stage.removeAllViews();placeholder();}
        rate.setText("下载 —　上传 —");status.setText(message);stop.setEnabled(false);go.setEnabled(false);
    }
    private void readyFrame(){
        if(frames==null||!ready||begun||!live)return;
        if(officialPlayKey){if(hostDrawn&&mainFrameIsOwned(web))frames.ready();return;}
        if(!hostPageGo){frames.ready();frames.publishGo(go);return;}
        final WebView owner=web;
        if(!hostDrawn||!mainFrameIsOwned(owner)||!hasWindowFocus())return;
        owner.evaluateJavascript(HostGoPage.GEOMETRY,value->{
            if(!live||begun||!hasWindowFocus()||!mainFrameIsOwned(owner))return;
            try{
                org.json.JSONArray a=new org.json.JSONArray(value);if(a.length()!=6)return;
                double sw=owner.getWidth()/a.getDouble(4),sh=owner.getHeight()/a.getDouble(5);
                if(!(sw>0&&sh>0))return;
                android.graphics.Rect hit=new android.graphics.Rect((int)Math.ceil(sw*a.getDouble(0)),(int)Math.ceil(sh*a.getDouble(1)),(int)Math.floor(sw*a.getDouble(2)),(int)Math.floor(sh*a.getDouble(3)));
                frames.publishHtmlGo(owner,hit);frames.ready();
                if(!hostReadyLogged){hostReadyLogged=true;Log.i(TAG,"host_page_go_ready");}
            }catch(org.json.JSONException ignored){/* no verified geometry: no GO */}
        });
    }
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);if(focused)readyFrame();else if(frames!=null)frames.clearGo();}
    @Override protected void onResume(){super.onResume();if(frames!=null)frames.resumed=true;}
    @Override protected void onPause(){if(frames!=null)frames.close();if(live)end("已离开前台；不会自动续播或采样。");super.onPause();}
}
