package com.aneb.lab.liveplayer;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.PixelCopy;
import android.view.View;
import java.io.*;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Optional engineering evidence. The source surface is exclusively this Activity's Window. */
final class OwnedFrames {
    private final Activity activity;
    private final View content;
    private final File output;
    private final String mode;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    boolean resumed;
    private boolean closed,readyQueued,busy;
    private long startMs=-1;

    OwnedFrames(Activity activity,View content,String mode) throws IOException {
        this.activity=activity;this.content=content;this.mode=mode;
        if(!"official".equals(mode)&&!"control".equals(mode))throw new IOException("invalid mode");
        output=new File(new File(activity.getFilesDir(),"ownedframes"), mode);
        if(!output.mkdirs())throw new IOException("new evidence directory required");
    }
    private boolean eligible(){
        return resumed&&!closed&&!activity.isFinishing()&&!activity.isDestroyed()&&activity.hasWindowFocus()
               &&content.isAttachedToWindow()&&content.isShown()&&content.getWidth()>0&&content.getHeight()>0;
    }
    void ready(){if(!readyQueued&&eligible()){readyQueued=true;content.postOnAnimation(()->take("ready",-1));}}
    void cover(android.webkit.WebView player){
        if(!eligible()||startMs>=0||player==null||!player.isShown()||!player.getFilterTouchesWhenObscured())return;
        Rect screen=new Rect(),region=new Rect();int[] p=new int[2];
        if(!content.getLocalVisibleRect(screen)||!player.getLocalVisibleRect(region))return;
        content.getLocationOnScreen(p);screen.offset(p[0],p[1]);player.getLocationOnScreen(p);region.offset(p[0],p[1]);
        if(!screen.contains(region)||region.isEmpty())return;
        String json=String.format(Locale.ROOT,"{\"mode\":\"official\",\"source\":\"official_player\",\"focused\":true,\"screen_l\":%d,\"screen_t\":%d,\"screen_r\":%d,\"screen_b\":%d,\"player_l\":%d,\"player_t\":%d,\"player_r\":%d,\"player_b\":%d,\"boot_ms\":%d}\n",screen.left,screen.top,screen.right,screen.bottom,region.left,region.top,region.right,region.bottom,SystemClock.elapsedRealtime());
        File tmp=new File(output,"geometry.part");
        try{
            try(FileOutputStream os=new FileOutputStream(tmp)){os.write(json.getBytes("UTF-8"));}
            android.system.Os.rename(tmp.getPath(),new File(output,"geometry.json").getPath());
        }catch(IOException|android.system.ErrnoException e){Log.w("AnebOwnedFrames","geometry_failed");return;}
        take("cover",-1);
    }
    void clearGo(){
        File target=new File(output,"go.json");
        if(target.exists()&&!target.delete())Log.e("AnebOwnedFrames","go_receipt_invalidation_failed");
    }
    void publishGo(android.widget.Button button){
        if(startMs>=0||!eligible()||button==null||!button.isShown()||!button.isEnabled()||!button.isClickable()
                ||!"GO".contentEquals(button.getText())||!button.getFilterTouchesWhenObscured()){clearGo();return;}
        Rect visible=new Rect();int[] loc=new int[2];
        if(!button.getLocalVisibleRect(visible)||visible.isEmpty()){clearGo();return;}
        button.getLocationOnScreen(loc);visible.offset(loc[0],loc[1]);
        writeGo(visible,"native");
    }
    void publishHtmlGo(android.webkit.WebView owner,Rect local){
        if(startMs>=0||!eligible()||owner==null||!owner.isShown()||!owner.getFilterTouchesWhenObscured()){clearGo();return;}
        Rect visible=new Rect();
        if(!owner.getLocalVisibleRect(visible)||local.isEmpty()||!visible.contains(local)){clearGo();return;}
        int[] origin=new int[2];owner.getLocationOnScreen(origin);local.offset(origin[0],origin[1]);
        writeGo(local,"host_page");
    }
    private void writeGo(Rect visible,String source){
        String json=String.format(Locale.ROOT,"{\"mode\":\"%s\",\"button\":\"GO\",\"source\":\"%s\",\"l\":%d,\"t\":%d,\"r\":%d,\"b\":%d,\"enabled\":true,\"focused\":true,\"boot_ms\":%d}\n",
                mode,source,visible.left,visible.top,visible.right,visible.bottom,SystemClock.elapsedRealtime());
        File tmp=new File(output,"go.part");
        try{
            try(FileOutputStream os=new FileOutputStream(tmp)){os.write(json.getBytes("UTF-8"));}
            android.system.Os.rename(tmp.getPath(),new File(output,"go.json").getPath());
        }catch(IOException|android.system.ErrnoException e){clearGo();Log.e("AnebOwnedFrames","go_receipt_publish_failed");}
    }
    void start(){
        if(closed||startMs>=0)return;
        clearGo();
        startMs=SystemClock.elapsedRealtime();
        for(int s:new int[]{1,3,5,7,12,22,29,33}){
            final String tag=String.format(Locale.ROOT,"t%02d",s);
            main.postDelayed(()->take(tag,s),s*1000L);
        }
    }
    private void note(String name,int scheduled,long requestMs,long callbackMs,int rc,String state){
        final String line=String.format(Locale.ROOT,
            "{\"mode\":\"%s\",\"frame\":\"%s\",\"scheduled_s\":%d,\"go_boot_ms\":%d,\"request_boot_ms\":%d,\"callback_boot_ms\":%d,\"pixelcopy_rc\":%d,\"state\":\"%s\"}",
            mode,name,scheduled,startMs,requestMs,callbackMs,rc,state);
        Log.i("AnebOwnedFrames",line);
        synchronized(output){
            try(FileOutputStream os=new FileOutputStream(new File(output,"events.jsonl"),true)){
                os.write((line+"\n").getBytes("UTF-8"));
            }catch(IOException e){Log.e("AnebOwnedFrames","receipt_write_failed "+e.getClass().getSimpleName());}
        }
    }
    private void take(String tag,int scheduled){
        final long request=SystemClock.elapsedRealtime();
        if(!eligible()||busy){note(tag,scheduled,request,request,-1,"not_eligible_or_busy");return;}
        Rect src=new Rect();int[] origin=new int[2];
        if(!content.getLocalVisibleRect(src)||src.isEmpty()){note(tag,scheduled,request,request,-1,"no_content");return;}
        content.getLocationInWindow(origin);src.offset(origin[0],origin[1]);
        int w=Math.min(600,src.width()),h=Math.max(1,(int)Math.round(src.height()*(double)w/src.width()));
        if(h>1800){h=1800;w=Math.max(1,(int)Math.round(src.width()*(double)h/src.height()));}
        Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        busy=true;
        try{
            PixelCopy.request(activity.getWindow(),src,image,result->{
                final long done=SystemClock.elapsedRealtime();
                busy=false;
                if(!eligible()||result!=PixelCopy.SUCCESS){image.recycle();note(tag,scheduled,request,done,result,"discarded");return;}
                io.execute(()->{
                    File tmp=new File(output,tag+".part");boolean published=false;
                    try{
                        try(FileOutputStream os=new FileOutputStream(tmp)){
                            if(!image.compress(Bitmap.CompressFormat.PNG,100,os))throw new IOException("png");
                        }
                        File dst=new File(output,tag+".png");
                        if("cover".equals(tag)){
                            try{android.system.Os.rename(tmp.getPath(),dst.getPath());}
                            catch(android.system.ErrnoException e){throw new IOException("publish",e);}
                        }else if(dst.exists()||!tmp.renameTo(dst))throw new IOException("publish");
                        published=true;
                        note(tag,scheduled,request,done,result,"saved");
                    }catch(IOException e){note(tag,scheduled,request,done,result,"io_failed");}
                    finally{image.recycle();if(!published&&tmp.exists()&&!tmp.delete())Log.w("AnebOwnedFrames","partial_retained");}
                });
            },main);
        }catch(RuntimeException e){busy=false;image.recycle();note(tag,scheduled,request,SystemClock.elapsedRealtime(),-1,"request_failed");}
    }
    void close(){
        resumed=false;closed=true;clearGo();main.removeCallbacksAndMessages(null);io.shutdown();
    }
}
