package local.pocketchat;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Bundle;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/** Per-environment route retention for embedded Chromium surfaces, downloads, and route mutations. */
final class ChromiumRouteLease {
  static final String REASON="浏览器有网页或下载，已保留线路。关闭相关网页或等待下载完成后，线路可自动应用。";
  private static final Registry[] SLOTS=new Registry[Profiles.MAX];
  private static final Map<Long,Handle> REMOTE_CHANGES=new ConcurrentHashMap<>();
  private static final AtomicLong NEXT_TOKEN=new AtomicLong(1);
  private static final ExecutorService NOTIFIER=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"chromium-lease-notify");t.setDaemon(true);return t;});
  static {
    for(int i=0;i<Profiles.MAX;i++)SLOTS[i]=new Registry();
  }

  private static Registry forSlot(int slot){return SLOTS[slot>=0&&slot<Profiles.MAX?slot:0];}

  static boolean held(){return held(Profiles.processSlot());}
  static boolean held(int slot){return forSlot(slot).held();}
  static boolean held(Context context,int slot){
    if(context==null||slot<0||slot>=Profiles.MAX)return false;
    if(CefriumSetupProvider.isMainProcess(context))return forSlot(slot).held();
    if(!isProcessRunning(context,context.getPackageName()))return false;
    try{
      Bundle args=new Bundle();args.putString("op","held");args.putInt("slot",slot);
      Bundle reply=Profiles.global(context).getContentResolver().call(NetworkBridge.uri(context,0),"chromiumLease",null,args);
      return reply!=null&&reply.getBoolean("held");
    }catch(RuntimeException unavailable){return false;}
  }

  static Snapshot snapshot(){return snapshot(Profiles.processSlot());}
  static Snapshot snapshot(int slot){return forSlot(slot).snapshot();}
  static Handle acquireSurface(){return acquireSurface(Profiles.processSlot());}
  static Handle acquireSurface(int slot){return forSlot(slot).acquireSurface();}
  static Handle acquireSurface(Context context,int slot){return forSlot(slot).acquireSurface(context,slot);}
  static Handle acquireDownload(){return acquireDownload(Profiles.processSlot());}
  static Handle acquireDownload(int slot){return forSlot(slot).acquireDownload();}
  static Handle acquireDownload(Context context,int slot){return forSlot(slot).acquireDownload(context,slot);}
  static Handle tryChange(){return tryChange(Profiles.processSlot());}
  static Handle tryChange(int slot){return forSlot(slot).tryChange();}
  static Handle tryChange(Context context,int slot){
    if(context==null||slot<0||slot>=Profiles.MAX)return forSlot(0).tryChange();
    if(CefriumSetupProvider.isMainProcess(context))return forSlot(slot).tryChange();
    if(!isProcessRunning(context,context.getPackageName()))return forSlot(slot).tryChange();
    try{
      Bundle args=new Bundle();args.putString("op","tryChange");args.putInt("slot",slot);
      Bundle reply=Profiles.global(context).getContentResolver().call(NetworkBridge.uri(context,0),"chromiumLease",null,args);
      long token=reply==null?0L:reply.getLong("token",0L);
      if(token<=0L)return null;
      return new RemoteChangeHandle(Profiles.global(context),slot,token);
    }catch(RuntimeException unavailable){return forSlot(slot).tryChange();}
  }

  static long acquireRemoteChange(int slot){
    Handle handle=forSlot(slot).tryChange();
    if(handle==null)return 0L;
    long token=NEXT_TOKEN.getAndIncrement();
    REMOTE_CHANGES.put(token,handle);
    return token;
  }
  static void releaseRemoteChange(long token){
    Handle handle=REMOTE_CHANGES.remove(token);
    if(handle!=null)handle.close();
  }

  static void addListener(Runnable listener){addListener(Profiles.processSlot(),listener);}
  static void addListener(int slot,Runnable listener){forSlot(slot).addListener(listener);}
  static void removeListener(Runnable listener){removeListener(Profiles.processSlot(),listener);}
  static void removeListener(int slot,Runnable listener){forSlot(slot).removeListener(listener);}

  static boolean isProcessRunning(Context context,String processName){
    try{
      ActivityManager manager=context.getSystemService(ActivityManager.class);
      List<ActivityManager.RunningAppProcessInfo> all=manager==null?null:manager.getRunningAppProcesses();
      if(all!=null)for(ActivityManager.RunningAppProcessInfo p:all)
        if(p.uid==android.os.Process.myUid()&&processName.equals(p.processName))return true;
    }catch(RuntimeException ignored){}
    return false;
  }

  private static void notifyRemoteReleased(Context context,int slot){
    if(context==null||slot<=0||slot>=Profiles.MAX)return;
    Context global=Profiles.global(context);
    String targetProcess=global.getPackageName()+":profile"+slot;
    NOTIFIER.execute(()->{
      boolean hasPending=false;
      try{hasPending=NetworkChanges.pending(Profiles.context(global,slot)).length()>0;}catch(RuntimeException ignored){}
      if(!hasPending&&!isProcessRunning(global,targetProcess))return;
      try{global.getContentResolver().call(NetworkBridge.uri(global,slot),"chromiumLeaseReleased",null,null);}catch(RuntimeException ignored){}
    });
  }

  static final class Snapshot {
    final int surfaces,downloads,changes;final long revision;
    Snapshot(int surfaces,int downloads,int changes,long revision){this.surfaces=surfaces;this.downloads=downloads;this.changes=changes;this.revision=revision;}
    boolean held(){return surfaces>0||downloads>0;}
  }

  static class Handle implements AutoCloseable {
    final Registry registry;final int kind;final Context notifyContext;final int notifySlot;boolean closed;
    Handle(Registry registry,int kind){this(registry,kind,null,-1);}
    Handle(Registry registry,int kind,Context notifyContext,int notifySlot){
      this.registry=registry;this.kind=kind;this.notifyContext=notifyContext;this.notifySlot=notifySlot;
    }
    @Override public void close(){if(registry!=null)registry.release(this);}
  }

  private static final class RemoteChangeHandle extends Handle {
    final Context global;final long token;
    RemoteChangeHandle(Context global,int slot,long token){super(null,2,null,slot);this.global=global;this.token=token;}
    @Override public void close(){
      synchronized(this){if(closed)return;closed=true;}
      NOTIFIER.execute(()->{
        try{
          Bundle args=new Bundle();args.putString("op","releaseChange");args.putLong("token",token);
          global.getContentResolver().call(NetworkBridge.uri(global,0),"chromiumLease",null,args);
        }catch(RuntimeException ignored){}
      });
    }
  }

  static final class Registry {
    private int surfaces,downloads,changes;private long revision;
    private final Set<Runnable> listeners=new LinkedHashSet<>();
    synchronized boolean held(){return surfaces>0||downloads>0;}
    synchronized Snapshot snapshot(){return new Snapshot(surfaces,downloads,changes,revision);}
    synchronized void addListener(Runnable listener){listeners.add(listener);}
    synchronized void removeListener(Runnable listener){listeners.remove(listener);}
    Handle acquireSurface(){return acquire(0,null,-1);}
    Handle acquireSurface(Context context,int slot){return acquire(0,context,slot);}
    Handle acquireDownload(){return acquire(1,null,-1);}
    Handle acquireDownload(Context context,int slot){return acquire(1,context,slot);}
    Handle tryChange(){return acquire(2,null,-1);}
    private Handle acquire(int kind,Context notifyContext,int notifySlot){
      Handle handle;List<Runnable> notify;
      synchronized(this){
        if(kind==2?held():changes>0)return null;
        handle=new Handle(this,kind,notifyContext,notifySlot);
        if(kind==0)surfaces++;else if(kind==1)downloads++;else changes++;
        revision++;notify=new ArrayList<>(listeners);
      }
      notifyListeners(notify);return handle;
    }
    private void release(Handle handle){
      List<Runnable> notify;boolean becameIdle;
      synchronized(this){
        if(handle.closed)return;handle.closed=true;
        boolean wasHeld=held();
        if(handle.kind==0)surfaces--;else if(handle.kind==1)downloads--;else changes--;
        becameIdle=wasHeld&&!held();
        revision++;notify=new ArrayList<>(listeners);
      }
      notifyListeners(notify);
      if(becameIdle&&handle.notifySlot>0&&handle.notifyContext!=null)notifyRemoteReleased(handle.notifyContext,handle.notifySlot);
    }
    private static void notifyListeners(List<Runnable> listeners){for(Runnable listener:listeners)try{listener.run();}catch(RuntimeException ignored){}}
  }
}
