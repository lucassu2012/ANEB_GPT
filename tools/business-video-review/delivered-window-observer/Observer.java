package com.aneb.qa.deliveredwindow;
import android.app.*;
import android.content.*;
import android.os.*;
import android.graphics.*;
import android.view.*;
import android.webkit.WebView;
import org.json.*;
import java.io.*;
import java.util.Locale;
import java.util.concurrent.*;

/** Passive engineering instrumentation. Only a non-secure, focused target Activity content window. */
public final class Observer extends Instrumentation {
  private static final String PKG="com.aneb.probe.prototype", CLS="com.aneb.probe.ui.MainActivity";
  private final Handler ui=new Handler(Looper.getMainLooper());
  private String nonce;
  private Activity a;
  private File dir;
  @Override public void onCreate(Bundle args){super.onCreate(args);nonce=args==null?null:args.getString("session");start();}
  private boolean allowed(){return a!=null && PKG.equals(a.getPackageName()) && !a.isFinishing() && !a.isDestroyed() && a.hasWindowFocus()
    && (a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE)==0;}
  private static Rect box(View v,boolean screen){ Rect r=new Rect(); if(!v.isAttachedToWindow()||!v.isShown()||!v.getLocalVisibleRect(r))return null;
    int[] p=new int[2];if(screen)v.getLocationOnScreen(p);else v.getLocationInWindow(p);r.offset(p[0],p[1]);return r;}
  private static void webs(View v,java.util.List<Rect> out){if(v instanceof WebView){Rect r=box(v,true);if(r!=null)out.add(r);return;}
    if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)webs(g.getChildAt(i),out);}}
  private static JSONArray arr(Rect r){return new JSONArray().put(r.left).put(r.top).put(r.right).put(r.bottom);}
  private static final class Sample {Bitmap bitmap;JSONObject facts;String error;Exception cause;}
  private void request(Sample s,int seq,CountDownLatch done){
    try{
      if(!allowed()){s.error="no_eligible_window";done.countDown();return;}
      View v=a.findViewById(android.R.id.content);Rect screen=box(v,true),src=box(v,false);if(screen==null||src==null||src.isEmpty()){s.error="content_not_visible";done.countDown();return;}
      java.util.List<Rect> players=new java.util.ArrayList<>(); webs(v,players);
      Rect web=players.size()==1&&screen.contains(players.get(0))?players.get(0):null;
      int w=Math.min(600,src.width()),h=Math.max(1,Math.round(src.height()*((float)w/src.width())));
      s.bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
      s.facts=new JSONObject().put("session",nonce).put("seq",seq).put("pid",android.os.Process.myPid()).put("focused",true)
        .put("content_screen",arr(screen)).put("web_screen",web==null?JSONObject.NULL:arr(web)).put("width",w).put("height",h)
        .put("request_boot_ms",SystemClock.elapsedRealtime());
      PixelCopy.request(a.getWindow(),src,s.bitmap,rc->{try{
         if(rc!=PixelCopy.SUCCESS||!allowed()||!screen.equals(box(v,true))){s.error="pixelcopy_or_window_changed_"+rc;return;}
         s.facts.put("complete_boot_ms",SystemClock.elapsedRealtime());
       }catch(Exception e){s.cause=e;}finally{done.countDown();}},ui);
    }catch(Exception e){s.cause=e;done.countDown();}
  }
  private void rename(File f,File out)throws IOException{if(out.exists()||!f.renameTo(out))throw new IOException("publish failed");}
  private void write(String name,String txt)throws IOException{
    File t=new File(dir,name+".part");try(FileOutputStream os=new FileOutputStream(t)){os.write(txt.getBytes("UTF-8"));}rename(t,new File(dir,name));}
  @Override public void onStart(){Bundle result=new Bundle();int code=Activity.RESULT_CANCELED;try{
    if(nonce==null||!nonce.matches("[0-9a-fA-F]{8,64}")||!PKG.equals(getTargetContext().getPackageName()))throw new IOException("invalid scope");
    dir=new File(new File(getTargetContext().getFilesDir(),"aneb-window-qa"),nonce);if(!dir.mkdirs())throw new IOException("new session required");
    Intent i=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(PKG,CLS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    a=startActivitySync(i);long start=SystemClock.elapsedRealtime();int seq=0;
    while(SystemClock.elapsedRealtime()-start<210000 && !a.isDestroyed()&&!new File(dir,"stop").exists()){
      long t=SystemClock.elapsedRealtime();Sample s=new Sample(); CountDownLatch l=new CountDownLatch(1);final int n=seq+1;
      ui.post(()->request(s,n,l));if(!l.await(4,TimeUnit.SECONDS))throw new IOException("window callback timeout");
      if(s.cause!=null)throw s.cause;
      if(s.error==null){String base=String.format(Locale.ROOT,"frame-%04d",n);File part=new File(dir,base+".png.part");
        try(FileOutputStream os=new FileOutputStream(part)){if(!s.bitmap.compress(Bitmap.CompressFormat.PNG,100,os))throw new IOException("encode failed");}
        rename(part,new File(dir,base+".png"));write(base+".json",s.facts.toString());seq=n;
      } else {try(FileOutputStream os=new FileOutputStream(new File(dir,"skipped.tsv"),true)){os.write((t+"\t"+s.error+"\n").getBytes("UTF-8"));}}
      if(s.bitmap!=null)s.bitmap.recycle();SystemClock.sleep(Math.max(1,1000-(SystemClock.elapsedRealtime()-t)));
    }
    result.putInt("frames",seq);code=Activity.RESULT_OK;
  }catch(Exception e){result.putString("error",e.toString());}finally{finish(code,result);}}
}
