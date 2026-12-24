package local.pocketchat;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import org.json.JSONObject;

/** Notification and document picker results stay bound to the owning Activity. */
public class DownloadCenterActivity extends ThemedActivity {
  SavedFileActions actions;
  private DownloadsComposeScreen screen;
  private long notificationRequest;
  private JSONObject pendingReceipt;
  private boolean readingReceipt;
  private final Handler handler=new Handler(Looper.getMainLooper());

  @Override public void onCreate(Bundle state){
    super.onCreate(state);
    actions=SavedFileActions.restore(this,state);
    if(actions==null)actions=new SavedFileActions(this);
    if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
    screen=new DownloadsComposeScreen(this,state);
    setContentView(screen.view());
    if(state==null||state.getBoolean("downloadNoticePending"))openNotifiedFile(getIntent());
  }
  @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);openNotifiedFile(intent);}
  private void openNotifiedFile(Intent intent){
    notificationRequest++;
    readingReceipt=false;
    pendingReceipt=DownloadNotifications.receipt(intent);
    presentNotifiedFile();
  }
  private void presentNotifiedFile(){
    if(pendingReceipt==null||readingReceipt||!AppLockManager.canPresentSheet(this))return;
    // Keep only the receipt while locked. Re-read the publication on return.
    JSONObject receipt=pendingReceipt;
    long request=notificationRequest;
    readingReceipt=true;
    actions.worker.execute(()->{
      JSONObject saved=null;
      try{saved=DownloadLibrary.get(this).saved(receipt);}catch(RuntimeException unavailable){}
      JSONObject row=saved;
      handler.post(()->{
        if(request!=notificationRequest||isFinishing()||isDestroyed())return;
        readingReceipt=false;
        if(!AppLockManager.canPresentSheet(this))return;
        pendingReceipt=null;
        if(row==null){showProblem("这条下载记录已变更或无法读取，请从列表重新选择。");return;}
        if(actions.exporting!=null||actions.busy){showProblem("请完成当前文件操作，再从下载列表打开此文件。");return;}
        showProblem("");actions.show(row);
      });
    });
  }
  void showProblem(String message){screen.problem(message);}
  void refresh(){screen.refresh();}
  @Override protected void onSaveInstanceState(Bundle state){
    super.onSaveInstanceState(state);
    state.putBoolean("downloadNoticePending",pendingReceipt!=null);
    actions.saveState(state);
    screen.save(state);
  }
  @Override protected void onResume(){super.onResume();screen.resume();handler.post(this::presentNotifiedFile);}
  @Override public void onWindowFocusChanged(boolean focused){
    super.onWindowFocusChanged(focused);
    if(focused)presentNotifiedFile();
  }
  @Override protected void onPause(){screen.pause();super.onPause();}
  @Override protected void onActivityResult(int request,int result,Intent data){
    super.onActivityResult(request,result,data);
    if(request==SavedFileActions.EXPORT)actions.result(result,data);
  }
  @Override protected void onDestroy(){
    handler.removeCallbacksAndMessages(null);
    screen.close();
    actions.close();
    super.onDestroy();
  }
}
