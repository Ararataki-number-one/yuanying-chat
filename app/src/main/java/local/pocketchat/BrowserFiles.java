package local.pocketchat;

import android.app.*;
import android.content.*;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.os.*;
import android.webkit.MimeTypeMap;
import android.widget.*;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumDownloadClient;
import com.cefrium.CefriumFileChooserCallback;
import com.cefrium.CefriumFileChooserParams;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.json.*;

/** One-shot website file uploads and native embedded-Chromium downloads (including blob:). */
final class BrowserFiles {
  interface DownloadLifecycle {
    void onDownloadStarted(CefriumBrowser source,int id);
    void onDownloadFinished(CefriumBrowser source,int id);
  }
  static final int FIRST_REQUEST=0x5000,LAST_REQUEST=0x7fff,MAX_FILES=64;
  static final AtomicInteger NEXT_REQUEST=new AtomicInteger(FIRST_REQUEST);
  final Activity activity;final Consumer<String> status;final ChromiumRuntime runtime;
  final Handler main=new Handler(Looper.getMainLooper());
  final ExecutorService publishing=Executors.newSingleThreadExecutor(task->{Thread t=new Thread(task,"cefrium-file-publish");t.setPriority(Thread.MIN_PRIORITY);return t;});
  final ExecutorService metadata=Executors.newSingleThreadExecutor(task->{Thread t=new Thread(task,"chromium-file-list");t.setPriority(Thread.MIN_PRIORITY);return t;});
  final BrowserDownloadStore store;
  final Set<CefriumBrowser> browsers=Collections.newSetFromMap(new IdentityHashMap<>());
  DownloadLifecycle lifecycle;
  Pending pending;long choiceGeneration;volatile boolean destroyed;
  volatile Transfer transfer;
  volatile boolean exportingPdf;
  private volatile CefriumBrowser exportingPdfOwner;
  private long exportPdfGeneration,exportPdfStartedMono;
  private Runnable exportPdfTimeoutTask;
  AlertDialog externalDialog;ReferenceUi.Modal downloadsDialog;

  void setDownloadLifecycle(DownloadLifecycle lifecycle){this.lifecycle=lifecycle;}

  static final class Pending {
    final CefriumBrowser owner;final CefriumFileChooserCallback callback;final int request;final String url;final boolean multiple;
    Pending(CefriumBrowser owner,CefriumFileChooserCallback callback,int request,String url,boolean multiple){
      this.owner=owner;this.callback=callback;this.request=request;this.url=url;this.multiple=multiple;
    }
  }

  BrowserFiles(Activity activity,Consumer<String> status){this(activity,status,null);}
  BrowserFiles(Activity activity,Consumer<String> status,ChromiumRuntime runtime){
    this.activity=activity;this.status=status;this.runtime=runtime;store=new BrowserDownloadStore(activity);
  }

  void bind(CefriumBrowser browser){
    if(browser==null||destroyed)return;
    browsers.add(browser);
    browser.setDownloadClient(new CefriumDownloadClient(){
      @Override public void onBeforeDownload(CefriumBrowser source,CefriumBrowser.DownloadItem item,CefriumBrowser.BeforeDownloadCallback callback){
        onMain(()->beginDownload(source,item,callback));
      }
      @Override public void onDownloadUpdated(CefriumBrowser source,CefriumBrowser.DownloadItem item){
        onMain(()->downloadUpdated(source,item));
      }
    });
  }

  void unbind(CefriumBrowser browser){
    if(browser==null)return;
    browsers.remove(browser);
    cancelFor(browser);
    if(exportingPdf&&exportingPdfOwner==browser){
      resetPdfExportState();
    }
    Transfer current=transfer;
    if(current!=null&&current.source==browser)cancelTransfer(current,"网页已关闭，下载未完成");
  }

  private void resetPdfExportState(){
    exportPdfGeneration++;
    exportingPdf=false;
    exportingPdfOwner=null;
    exportPdfStartedMono=0L;
    if(exportPdfTimeoutTask!=null){main.removeCallbacks(exportPdfTimeoutTask);exportPdfTimeoutTask=null;}
  }

  void message(String text){if(!destroyed&&text!=null)status.accept(text);}
  private void onMain(Runnable action){if(Looper.myLooper()==Looper.getMainLooper())action.run();else main.post(action);}
  private static void cancelCallback(CefriumFileChooserCallback callback){try{if(callback!=null)callback.cancel();}catch(RuntimeException ignored){}}

  void clear(Pending selected,boolean finish){
    if(pending!=selected||selected==null)return;pending=null;
    if(finish)try{activity.finishActivity(selected.request);}catch(RuntimeException ignored){}
    cancelCallback(selected.callback);
  }

  boolean choose(CefriumBrowser source,CefriumFileChooserParams params,CefriumFileChooserCallback callback){
    if(callback==null)return false;
    long generation=++choiceGeneration;clear(pending,true);
    if(destroyed||generation!=choiceGeneration){cancelCallback(callback);return true;}
    String page=safeUrl(source);
    CefriumFileChooserParams.Mode mode=params==null?null:params.getMode();
    if(!webAddress(page)){cancelCallback(callback);message("请等待网页加载后再选择文件");return true;}
    boolean multiple=mode==CefriumFileChooserParams.Mode.OPEN_MULTIPLE;
    if(!multiple&&mode!=CefriumFileChooserParams.Mode.OPEN){cancelCallback(callback);message("此网页请求的文件选择模式暂不支持");return true;}
    int request=BrowserStabilityPolicy.nextRequestCode(NEXT_REQUEST.getAndIncrement(),FIRST_REQUEST,LAST_REQUEST);
    Pending selected=new Pending(source,callback,request,page,multiple);pending=selected;
    String[] accepts=params.getAcceptTypes()==null?new String[0]:params.getAcceptTypes().toArray(new String[0]);
    try{activity.startActivityForResult(chooserIntent(accepts,multiple),request);}
    catch(ActivityNotFoundException unavailable){clear(selected,false);message("设备没有可用的系统文件选择器");}
    catch(SecurityException denied){clear(selected,false);message("系统未允许打开文件选择器");}
    catch(RuntimeException failure){clear(selected,false);message("文件选择器暂时无法打开");}
    return true;
  }

  static Intent chooserIntent(String[] groups,boolean multiple){
    LinkedHashSet<String> types=new LinkedHashSet<>();
    if(groups!=null)for(String group:groups){
      if(group==null||group.length()>4096)continue;
      for(String raw:group.split(",")){
        String type=raw.trim().toLowerCase(Locale.ROOT);
        if(type.startsWith("."))type=MimeTypeMap.getSingleton().getMimeTypeFromExtension(type.substring(1));
        if(type!=null&&type.matches("(?:[a-z0-9.+-]+/(?:[a-z0-9.+-]+|\\*)|\\*/\\*)")&&types.size()<32)types.add(type);
      }
    }
    String type=types.size()==1?types.iterator().next():"*/*";
    Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    if(types.size()>1)intent.putExtra(Intent.EXTRA_MIME_TYPES,types.toArray(new String[0]));
    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multiple);return intent;
  }

  boolean result(int request,int result,Intent data){
    if(request<FIRST_REQUEST||request>LAST_REQUEST)return false;
    Pending selected=pending;if(selected==null||selected.request!=request)return true;
    pending=null;
    if(destroyed||result!=Activity.RESULT_OK||data==null){cancelCallback(selected.callback);return true;}
    if(!Objects.equals(selected.url,safeUrl(selected.owner))){cancelCallback(selected.callback);message("网页已变化，未交付所选文件");return true;}
    try{
      Uri[] uris=selectedUris(data,selected.multiple,this::selectable);
      String[] paths=new String[uris.length];
      for(int i=0;i<uris.length;i++)paths[i]=uris[i].toString();
      selected.callback.select(paths);
    }catch(IOException invalid){cancelCallback(selected.callback);message(invalid.getMessage());}
    catch(RuntimeException gone){message("原网页已关闭，未交付所选文件");}
    return true;
  }

  static Uri[] selectedUris(Intent data,boolean multiple,Predicate<Uri> selectable)throws IOException {
    LinkedHashSet<Uri> uris=new LinkedHashSet<>();
    try{
      ClipData clip=data.getClipData();
      if(clip!=null){if(clip.getItemCount()>MAX_FILES)throw new IOException("一次最多选择 64 个文件");for(int i=0;i<clip.getItemCount();i++){Uri uri=clip.getItemAt(i).getUri();if(uri!=null)uris.add(uri);}}
      if(uris.isEmpty()&&data.getData()!=null)uris.add(data.getData());
    }catch(RuntimeException malformed){throw new IOException("系统返回的文件信息无效，请重新选择",malformed);}
    if(uris.isEmpty()||!multiple&&uris.size()!=1)throw new IOException("请按网页要求重新选择文件");
    for(Uri uri:uris)if(!selectable.test(uri))throw new IOException("请选择系统文件选择器中已授权的文件");
    return uris.toArray(new Uri[0]);
  }

  boolean selectable(Uri uri){return selectable(activity,uri);}
  static boolean selectable(Activity activity,Uri uri){
    try{
      if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null||uri.toString().length()>16384)return false;
      ProviderInfo provider=activity.getPackageManager().resolveContentProvider(uri.getAuthority(),0);
      if(provider==null||provider.applicationInfo==null||provider.applicationInfo.uid==android.os.Process.myUid())return false;
      return activity.checkUriPermission(uri,android.os.Process.myPid(),android.os.Process.myUid(),Intent.FLAG_GRANT_READ_URI_PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED;
    }catch(RuntimeException failure){return false;}
  }

  void cancelFor(CefriumBrowser owner){if(pending!=null&&pending.owner==owner)cancel();}
  void cancel(){++choiceGeneration;clear(pending,true);}
  boolean hasActiveDownload(){return transfer!=null;}
  int downloadingId(){return transfer==null?-1:transfer.id;}
  boolean isDownloadingFrom(CefriumBrowser browser){Transfer current=transfer;return browser!=null&&current!=null&&current.source==browser;}
  void cancelActiveDownload(){Transfer selected=transfer;if(selected!=null)cancelTransfer(selected,"下载已取消");}
  static boolean webAddress(String url){try{BrowserDownloadTransfer.address(url);return true;}catch(IOException invalid){return false;}}

  /** Validates public HTTP(S) or same-origin blob: downloads handled natively inside Chromium 158. */
  static String downloadAddress(String page,String target){
    if(BrowserAddressPolicy.allowed(target))return target;
    if(!BrowserAddressPolicy.allowed(page)||target==null||!target.startsWith("blob:"))return null;
    String inner=target.substring(5);
    if(!BrowserAddressPolicy.allowed(inner))return null;
    try{
      Uri owner=Uri.parse(BrowserAddressPolicy.normalizeInput(page));
      Uri blob=Uri.parse(BrowserAddressPolicy.normalizeInput(inner));
      return Objects.equals(owner.getScheme(),blob.getScheme())&&Objects.equals(owner.getHost(),blob.getHost())
          &&effectivePort(owner)==effectivePort(blob)?page:null;
    }catch(RuntimeException invalid){return null;}
  }

  private static int effectivePort(Uri uri){return uri.getPort()>=0?uri.getPort():"https".equals(uri.getScheme())?443:80;}
  private static String safeUrl(CefriumBrowser browser){try{return browser==null||browser.isClosed()?null:browser.getUrl();}catch(RuntimeException ignored){return null;}}

  private void beginDownload(CefriumBrowser source,CefriumBrowser.DownloadItem item,CefriumBrowser.BeforeDownloadCallback callback){
    if(destroyed||source==null||!browsers.contains(source)){callback.cancel();return;}
    String page=safeUrl(source),target=item.getUrl(),destination=downloadAddress(page,target);
    if(transfer!=null){callback.cancel();message("已有文件正在下载，可在浏览器下载列表中取消");if(lifecycle!=null)lifecycle.onDownloadFinished(source,item.getId());return;}
    if(destination==null||runtime==null||!runtime.allowed()){
      callback.cancel();message(destination==null?"此文件地址无法在此网页保存":"浏览器连接尚未确认，未开始下载");if(lifecycle!=null)lifecycle.onDownloadFinished(source,item.getId());return;
    }
    long expected=item.getTotalBytes();
    int slot=Profiles.slot(activity);
    ChromiumRouteLease.Handle lease=ChromiumRouteLease.acquireDownload(activity,slot);
    if(lease==null){callback.cancel();message("正在应用环境线路，下载尚未开始");if(lifecycle!=null)lifecycle.onDownloadFinished(source,item.getId());return;}
    ChromiumDownloadTasks.Lease taskLease=null;
    Transfer job=null;
    try{
      taskLease=ChromiumDownloadTasks.tryLease(activity,slot);
      if(taskLease==null){lease.close();callback.cancel();message("此环境已有文件正在下载，请稍后重试");if(lifecycle!=null)lifecycle.onDownloadFinished(source,item.getId());return;}
      AppPrefs.requireDownloadNetwork(activity);
      if(expected>BrowserDownloadTransfer.MAX_BYTES)throw new IOException("文件超过 512 MB 下载限额");
      File cache=activity.getCacheDir().getCanonicalFile();
      if(!BrowserDownloadTransfer.hasSpace(cache,expected))throw new IOException("可用存储空间不足");
      File directory=Files.createTempDirectory(cache.toPath(),"cefrium-download-").toFile();
      EnvironmentSpec.Identity owner=ProfileCatalog.get(activity).identity(slot);
      Object stamp=runtime.routeStamp();
      MimeTypeMap types=MimeTypeMap.getSingleton();
      String suggested=item.getSuggestedName()==null?"":item.getSuggestedName().trim();
      if(suggested.isEmpty())suggested=DownloadFileFormat.safeName(Uri.parse(target).getLastPathSegment());
      ChromiumDownloadTasks.Task task=ChromiumDownloadTasks.begin(activity,owner,suggested,
          DownloadFileFormat.mimeForName(suggested,item.getMimeType(),types::getMimeTypeFromExtension),expected);
      job=new Transfer(source,item.getId(),page,target,destination,directory,lease,taskLease,task,owner,stamp,
          item.getSuggestedName(),item.getMimeType());
      if(!downloadCurrent(job))throw new IOException("浏览器连接已变化，未开始下载");
      transfer=job;
      job.controls.attach(activity);
      if(lifecycle!=null)lifecycle.onDownloadStarted(source,item.getId());
      callback.allow(job.payload.getAbsolutePath());
      main.postDelayed(job.monitor,500);
      message("开始下载文件…");
    }catch(Exception failure){
      if(job==null){if(taskLease!=null)taskLease.close();lease.close();}
      else cancelTransfer(job,null);
      callback.cancel();
      message(failure instanceof IOException&&failure.getMessage()!=null?failure.getMessage():"下载暂时无法开始");
      if(job==null&&lifecycle!=null)lifecycle.onDownloadFinished(source,item.getId());
    }
  }

  private void downloadUpdated(CefriumBrowser source,CefriumBrowser.DownloadItem item){
    Transfer job=transfer;
    if(job==null||job.source!=source||job.id!=item.getId()||job.saving)return;
    long count=item.getReceivedBytes(),total=item.getTotalBytes();
    String target=item.getUrl(),destination=downloadAddress(job.page,target);
    if(!downloadCurrent(job)||destination==null||downgrade(job.originalTarget,target)){
      failTransfer(job,"下载连接已变化，文件未保存",false);return;
    }
    if(item.isCanceled()||item.isInterrupted()){
      failTransfer(job,item.isCanceled()?"下载已取消":"下载未完成，文件未保存",item.isCanceled());return;
    }
    if(count>BrowserDownloadTransfer.MAX_BYTES||total>BrowserDownloadTransfer.MAX_BYTES){
      failTransfer(job,"文件超过 512 MB 下载限额",false);return;
    }
    job.task.progress(Math.max(count,0),total,item.getCurrentSpeed(),item.isPaused());
    if(!item.isComplete()){
      if(item.isPaused()){message("下载已暂停");return;}
      long safeCount=Math.max(count,0);
      if(total>0){
        int pct=(int)Math.min(100L,safeCount*100L/total);
        message("正在下载 · "+pct+"% ("+bytes(safeCount)+" / "+bytes(total)+")");
      }else{
        message("正在下载 · "+bytes(safeCount));
      }
      return;
    }
    if(count<0||total>=0&&total!=count||!job.payload.getAbsolutePath().equals(item.getFullPath())){
      failTransfer(job,"文件未下载完整，未保存",false);return;
    }
    CefriumDownloadFormat format;
    try{
      MimeTypeMap types=MimeTypeMap.getSingleton();
      format=CefriumDownloadFormat.resolve(job.suggestedName,job.suggestedMime,
          item.getSuggestedName(),item.getMimeType(),types::getMimeTypeFromExtension,types::getExtensionFromMimeType);
    }catch(IOException mismatch){
      failTransfer(job,mismatch.getMessage(),false);return;
    }
    job.saving=true;
    job.controls.detach();
    main.removeCallbacks(job.monitor);
    String fileName=format.name==null?unnamedFile(format.mime):format.name;
    BrowserDownloadTransfer.Result completed=new BrowserDownloadTransfer.Result(job.payload,target,"",format.mime,count);
    job.task.saving(fileName,format.mime,count);
    try{
      publishing.execute(()->publish(job,completed,fileName,destination));
    }catch(RejectedExecutionException unavailable){
      job.saving=false;
      failTransfer(job,"浏览器已关闭，下载未保存",false);
    }
  }

  private void publish(Transfer job,BrowserDownloadTransfer.Result completed,String fileName,String destination){
    String result;
    JSONObject saved=null;
    try{
      if(!Files.isRegularFile(job.payload.toPath(),LinkOption.NOFOLLOW_LINKS)||Files.size(job.payload.toPath())!=completed.bytes
          ||!job.payload.getCanonicalFile().equals(job.payload))throw new IOException("文件未下载完整，未保存");
      CefriumDownloadFormat.verifyPayload(job.payload,fileName,completed.mime);
      BooleanSupplier valid=()->downloadCurrent(job)&&destination!=null;
      if(!valid.getAsBoolean())throw new IOException("下载连接已变化，文件未保存");
      saved=store.save(completed,fileName,valid,job.task.id,job.owner);
      DownloadNotifications.completed(activity,saved);
      result="已保存 · "+saved.optString("name")+" · 可在下载中心打开";
    }catch(Exception failure){
      if(!(failure instanceof BrowserDownloadStore.Unconfirmed))
        job.task.fail(ChromiumDownloadTasks.failure(failure,job.cancelled));
      result=failure instanceof IOException&&failure.getMessage()!=null?failure.getMessage():"下载失败，文件未保存";
    }finally{
      cleanup(job);
      job.taskLease.close();
      job.lease.close();
    }
    final JSONObject committed=saved;
    final String notice=result;
    main.post(()->{
      if(transfer==job){transfer=null;message(notice);}
      if(!destroyed&&lifecycle!=null)lifecycle.onDownloadFinished(job.source,job.id);
      if(committed!=null&&!destroyed&&!activity.isFinishing()&&!activity.isDestroyed()
          &&(!(activity instanceof BrowserActivity)||((BrowserActivity)activity).foreground)){
        showSavedSheet("文件已下载",committed,"打开文件","分享文件");
      }
    });
  }

  private static String unnamedFile(String mime){
    String extension=MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
    return extension==null?"文件":BrowserDownloadStore.safeName("文件."+extension);
  }

  private static boolean downgrade(String original,String current){
    return original!=null&&current!=null&&original.regionMatches(true,0,"https://",0,8)&&current.regionMatches(true,0,"http://",0,7);
  }

  private boolean downloadCurrent(Transfer job){
    if(destroyed||job.cancelled||runtime==null||!runtime.current(job.routeStamp))return false;
    try{AppPrefs.requireDownloadNetwork(activity);return true;}
    catch(IOException|RuntimeException restricted){return false;}
  }

  private void failTransfer(Transfer job,String reason,boolean cancelled){
    if(job==null||job.cancelled)return;
    job.cancelled=true;
    job.controls.detach();
    main.removeCallbacks(job.monitor);
    try{if(!job.source.isClosed())job.source.cancelDownload(job.id);}catch(RuntimeException ignored){}
    job.task.fail(ChromiumDownloadTasks.failure(new IOException(reason),cancelled));
    if(job.saving)return;
    if(transfer==job)transfer=null;
    cleanup(job);
    main.postDelayed(()->cleanup(job),1500);
    job.taskLease.close();
    job.lease.close();
    if(reason!=null)message(reason);
    if(!destroyed&&lifecycle!=null)lifecycle.onDownloadFinished(job.source,job.id);
  }

  private void cancelTransfer(Transfer job,String reason){failTransfer(job,reason==null?"下载已取消":reason,true);}

  private static void cleanup(Transfer job){
    File[] files=job.directory.listFiles();
    if(files!=null)for(File file:files)file.delete();
    job.directory.delete();
  }

  static String bytes(long value){if(value<1024)return value+" B";return String.format(Locale.ROOT,value<1048576?"%.1f KB":"%.1f MB",value/(value<1048576?1024.0:1048576.0));}

  void showDownloads(){
    if(destroyed)return;
    try{metadata.execute(()->{
      JSONArray rows;
      try{rows=store.rows();}catch(RuntimeException unavailable){main.post(()->message("下载索引暂时无法读取，请稍后重试"));return;}
      JSONArray saved=rows;
      main.post(()->{
        if(destroyed||activity.isFinishing()||activity.isDestroyed())return;
        if(downloadsDialog!=null)downloadsDialog.dismiss();
        ReferenceUi.Modal d=new ReferenceUi.Modal(activity,"浏览器下载").asSheet();
        if(saved.length()==0){
          d.body.addView(ReferenceUi.modalEmpty(activity,"download",
              transfer==null?"暂无已保存文件":"文件正在下载",
              transfer==null?"在浏览器中保存的文件会显示在这里。":"当前文件下载完成后会立即显示在这里。"),
              new android.widget.LinearLayout.LayoutParams(-1,-2));
        }else{
          android.widget.LinearLayout group=ReferenceUi.modalGroup(activity);
          for(int i=0;i<saved.length();i++){
            JSONObject row=saved.optJSONObject(i);if(row==null)continue;
            if(group.getChildCount()>0)group.addView(ReferenceUi.modalDivider(activity,58));
            String fileName=row.optString("name");
            long size=DownloadMetadataValues.bytes(row);
            String sizeText=size>=0?bytes(size):row.has("bytes")?bytes(row.optLong("bytes")):"大小未知";
            android.widget.LinearLayout item=DesignUi.row(activity);item.setGravity(android.view.Gravity.CENTER_VERTICAL);
            item.setMinimumHeight(DesignUi.dp(activity,56));
            item.setPadding(DesignUi.dp(activity,16),DesignUi.dp(activity,11),DesignUi.dp(activity,14),DesignUi.dp(activity,11));
            item.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x10111827,0x1cffffff)),
                new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT),
                new android.graphics.drawable.ColorDrawable(android.graphics.Color.WHITE)));
            android.widget.ImageView icon=new android.widget.ImageView(activity);
            icon.setImageDrawable(new ReferenceUi.IconTileDrawable(activity,DownloadWorkspaceStyle.savedGlyph(fileName),30,false,false));
            icon.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            android.widget.LinearLayout.LayoutParams ip=new android.widget.LinearLayout.LayoutParams(DesignUi.dp(activity,30),DesignUi.dp(activity,30));
            ip.setMarginEnd(DesignUi.dp(activity,12));item.addView(icon,ip);
            android.widget.LinearLayout copy=DesignUi.column(activity);
            android.widget.TextView title=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,fileName,14,ReferenceUi.inkPrimary(),true));
            title.setTypeface(ReferenceUi.TYPE_MEDIUM);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            copy.addView(title);
            android.widget.TextView meta=ReferenceUi.tabular(ReferenceUi.workspaceText(activity,sizeText,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
            meta.setPadding(0,DesignUi.dp(activity,3),0,0);copy.addView(meta);
            item.addView(copy,new android.widget.LinearLayout.LayoutParams(0,-2,1));
            android.widget.ImageView chev=new android.widget.ImageView(activity);
            chev.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
            chev.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            item.addView(chev,new android.widget.LinearLayout.LayoutParams(DesignUi.dp(activity,14),DesignUi.dp(activity,14)));
            item.setClickable(true);item.setFocusable(true);
            ReferenceUi.attachPressScale(item,0.988f);
            item.setOnClickListener(v->{ReferenceUi.hapticClick(v);d.dismiss();open(row);});
            group.addView(item,new android.widget.LinearLayout.LayoutParams(-1,-2));
          }
          d.body.addView(group,new android.widget.LinearLayout.LayoutParams(-1,-2));
        }
        if(transfer!=null)d.buttons("取消当前下载",()->{d.dismiss();cancelActiveDownload();},"",()->{});
        downloadsDialog=d;
        d.show();
      });
    });}catch(RejectedExecutionException ignored){}
  }

  void open(JSONObject row){
    if(row==null)return;
    try{
      Uri uri=Uri.parse(row.optString("uri"));
      if(!"content".equals(uri.getScheme())){message("文件地址不可用");return;}
      Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,row.optString("mime","application/octet-stream")).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      intent.setClipData(ClipData.newRawUri(row.optString("name","文件"),uri));
      activity.startActivity(intent);
    }catch(ActivityNotFoundException unavailable){message("没有可打开此类文件的应用，文件仍保留在下载目录");}
    catch(SecurityException denied){message("文件无法访问，可能已被移除");}
  }

  /** Exports the current Chromium page to PDF, publishes into the shared DownloadLibrary, and offers open/share. */
  void exportPagePdf(CefriumBrowser view,String pageTitle,String pageUrl,EnvironmentSpec.Identity owner){
    if(destroyed||activity.isFinishing()||activity.isDestroyed())return;
    if(view==null||view.isClosed()){message("请先等待网页加载完成后再导出 PDF");return;}
    long nowMono=SystemClock.elapsedRealtime();
    if(exportingPdf&&BrowserStabilityPolicy.isPdfExportTimedOut(exportingPdf,exportPdfStartedMono,nowMono)){
      resetPdfExportState();
    }
    if(exportingPdf){message("正在生成上一份 PDF，请稍候…");return;}
    exportingPdf=true;
    exportingPdfOwner=view;
    exportPdfStartedMono=nowMono;
    final long gen=++exportPdfGeneration;
    String stamp=new java.text.SimpleDateFormat("yyyyMMdd_HHmm",Locale.US).format(new Date());
    String fileName=DownloadFileFormat.pdfExportName(pageTitle,pageUrl,stamp);
    File stagingDir=new File(activity.getCacheDir(),"pdf-exports");
    if(!stagingDir.exists())stagingDir.mkdirs();
    File tempPdf=new File(stagingDir,"export-"+UUID.randomUUID()+".pdf");
    if(exportPdfTimeoutTask!=null)main.removeCallbacks(exportPdfTimeoutTask);
    exportPdfTimeoutTask=()->{
      if(destroyed||exportPdfGeneration!=gen||!exportingPdf)return;
      resetPdfExportState();
      tempPdf.delete();
      message("导出 PDF 超时，请等待页面稳定后重试");
    };
    main.postDelayed(exportPdfTimeoutTask,BrowserStabilityPolicy.PDF_EXPORT_TIMEOUT_MS);
    message("正在生成网页 PDF…");
    try{
      view.printToPdf(tempPdf.getAbsolutePath(),(printedPath,ok)->onMain(()->{
        if(destroyed||exportPdfGeneration!=gen){
          tempPdf.delete();
          if(printedPath!=null&&!printedPath.isEmpty()){File p=new File(printedPath);if(!p.equals(tempPdf))p.delete();}
          return;
        }
        if(exportPdfTimeoutTask!=null){main.removeCallbacks(exportPdfTimeoutTask);exportPdfTimeoutTask=null;}
        File produced=(printedPath!=null&&!printedPath.isEmpty())?new File(printedPath):tempPdf;
        if(!ok||!produced.isFile()||produced.length()<=0L){
          resetPdfExportState();
          tempPdf.delete();
          if(produced!=tempPdf)produced.delete();
          message("导出 PDF 失败，请等待页面完全加载后重试");
          return;
        }
        final File sourceFile=produced;
        final long bytes=sourceFile.length();
        try{
          publishing.execute(()->{
            JSONObject saved=null;String err=null;
            try{
              BrowserDownloadTransfer.Result res=new BrowserDownloadTransfer.Result(
                  sourceFile,pageUrl==null?"":pageUrl,"","application/pdf",bytes);
              saved=store.save(res,fileName,()->!destroyed,UUID.randomUUID().toString(),owner);
            }catch(Exception failure){
              err=failure.getMessage()==null?"PDF 保存失败":failure.getMessage();
            }finally{
              sourceFile.delete();
              if(tempPdf!=sourceFile)tempPdf.delete();
            }
            final JSONObject committed=saved;final String failMsg=err;
            onMain(()->{
              if(exportPdfGeneration==gen)resetPdfExportState();
              if(destroyed||activity.isFinishing()||activity.isDestroyed())return;
              if(committed==null){
                message("导出 PDF 未完成："+(failMsg==null?"未知错误":failMsg));
                return;
              }
              DownloadNotifications.completed(activity,committed);
              message("已保存 PDF："+DownloadMetadataValues.name(committed));
              showSavedSheet("网页 PDF 已保存",committed,"打开 PDF","分享 PDF");
            });
          });
        }catch(RejectedExecutionException closed){
          if(exportPdfGeneration==gen)resetPdfExportState();
          sourceFile.delete();
          if(tempPdf!=sourceFile)tempPdf.delete();
        }
      }));
    }catch(RuntimeException failure){
      if(exportPdfGeneration==gen)resetPdfExportState();
      tempPdf.delete();
      message("当前页面暂不支持导出 PDF");
    }
  }

  private void showSavedSheet(String title,JSONObject committed,String openLabel,String shareLabel){
    ReferenceUi.Modal sheet=new ReferenceUi.Modal(activity,title).asSheet();
    sheet.body.addView(ReferenceUi.modalBanner(activity,"check",
        DownloadMetadataValues.name(committed),
        DownloadTasks.amount(DownloadMetadataValues.bytes(committed))+" · "+DownloadMetadataValues.location(committed),true),
        new LinearLayout.LayoutParams(-1,-2));
    sheet.buttons(openLabel,()->{sheet.dismiss();SavedFileActions.open(activity,committed);},
        shareLabel,()->{sheet.dismiss();SavedFileActions.share(activity,committed);});
    sheet.show();
  }

  void destroy(){
    destroyed=true;
    resetPdfExportState();
    browsers.clear();
    cancel();
    Transfer current=transfer;
    if(current!=null)cancelTransfer(current,null);
    if(externalDialog!=null)try{externalDialog.dismiss();}catch(RuntimeException ignored){}
    if(downloadsDialog!=null)try{downloadsDialog.dismiss();}catch(RuntimeException ignored){}
    main.removeCallbacksAndMessages(null);
    publishing.shutdown();
    metadata.shutdown();
  }

  private final class Transfer {
    final CefriumBrowser source;final int id;
    final String page,originalTarget,destination,suggestedName,suggestedMime;
    final File directory,payload;
    final ChromiumRouteLease.Handle lease;
    final ChromiumDownloadTasks.Lease taskLease;
    final ChromiumDownloadTasks.Task task;
    final DownloadTaskControls controls;
    final EnvironmentSpec.Identity owner;
    final Object routeStamp;
    final Runnable monitor=this::watch;
    volatile boolean cancelled;boolean saving;
    Transfer(CefriumBrowser source,int id,String page,String originalTarget,String destination,File directory,
             ChromiumRouteLease.Handle lease,ChromiumDownloadTasks.Lease taskLease,ChromiumDownloadTasks.Task task,
             EnvironmentSpec.Identity owner,Object routeStamp,String suggestedName,String suggestedMime){
      this.source=source;this.id=id;this.page=page;this.originalTarget=originalTarget;this.destination=destination;
      this.directory=directory;this.lease=lease;this.taskLease=taskLease;this.task=task;this.owner=owner;this.routeStamp=routeStamp;
      this.suggestedName=suggestedName;this.suggestedMime=suggestedMime;
      payload=new File(directory,"payload.part");
      controls=new DownloadTaskControls(task.id,this::control);
    }
    private void control(int command){
      if(destroyed||transfer!=this||saving||cancelled)return;
      try{
        if(command==DownloadTaskControls.CANCEL)cancelActiveDownload();
        else if(command==DownloadTaskControls.PAUSE)source.pauseDownload(id);
        else if(command==DownloadTaskControls.RESUME&&downloadCurrent(this))source.resumeDownload(id);
      }catch(RuntimeException unavailable){message("当前下载状态已变化");}
    }
    private void watch(){
      if(destroyed||transfer!=this||saving||cancelled)return;
      try{
        metadata.execute(()->{
          if(destroyed||transfer!=this||saving||cancelled)return;
          String failReason=null;
          if(!downloadCurrent(this)){
            failReason="下载连接已变化，文件未保存";
          }else{
            File[] files=directory.listFiles();long staged=0;
            if(files!=null)for(File file:files)staged+=file.length();
            if(staged>BrowserDownloadTransfer.MAX_BYTES||!BrowserDownloadTransfer.hasSpace(directory,0)){
              failReason="文件超过下载限额或可用存储空间不足";
            }
          }
          final String reason=failReason;
          main.post(()->{
            if(destroyed||transfer!=this||saving||cancelled)return;
            if(reason!=null){failTransfer(this,reason,false);return;}
            main.postDelayed(monitor,500);
          });
        });
      }catch(RejectedExecutionException ignored){}
    }
  }
}
