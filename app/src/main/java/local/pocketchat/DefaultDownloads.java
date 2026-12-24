package local.pocketchat;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import org.json.*;
import java.io.*;
import java.util.*;

/** App-owned default destinations. Existing names are never overwritten. */
final class DefaultDownloads {
  static String directory(Context c){return Environment.DIRECTORY_DOWNLOADS+"/元婴期院士/窗口_"+(Profiles.slot(c)+1)+"/";}
  static String description(Context c){return Build.VERSION.SDK_INT>=29?directory(c):"应用内文件/窗口_"+(Profiles.slot(c)+1)+"（可在下载页打开、分享或另存为）";}
  static final class Target {
    final Context c;final Uri uri;final String name,location;final File file,part;
    Target(Context c,Uri uri,String name,String location,File file){this.c=c;this.uri=uri;this.name=name;this.location=location;this.file=file;part=file==null?null:new File(file.getParentFile(),"payload.part");}
    OutputStream output()throws IOException{if(file!=null)return new FileOutputStream(part);OutputStream out=c.getContentResolver().openOutputStream(uri,"w");if(out==null)throw new IOException("默认下载目录无法写入");return out;}
    void publish()throws IOException{if(file!=null){if(!part.renameTo(file))throw new IOException("文件保存失败");return;}ContentValues values=new ContentValues();values.put(MediaStore.MediaColumns.IS_PENDING,0);if(c.getContentResolver().update(uri,values,null,null)!=1)throw new IOException("文件保存确认失败");}
    void abort(){try{if(file!=null){part.delete();file.delete();file.getParentFile().delete();}else c.getContentResolver().delete(uri,null,null);}catch(Exception ignored){}}
  }
  static Target create(Context c,String name,String mime)throws IOException {
    if(Build.VERSION.SDK_INT<29)return local(c,name);
    Uri pending=null;
    try{
      ContentResolver resolver=c.getContentResolver();
      String requested=uniqueName(c,name);
      ContentValues values=new ContentValues();
      values.put(MediaStore.MediaColumns.DISPLAY_NAME,requested);
      values.put(MediaStore.MediaColumns.MIME_TYPE,mime);
      values.put(MediaStore.MediaColumns.RELATIVE_PATH,directory(c));
      values.put(MediaStore.MediaColumns.IS_PENDING,1);
      pending=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
      if(pending==null)throw new IOException("默认下载目录不可用");
      try(Cursor row=resolver.query(pending,new String[]{MediaStore.MediaColumns.DISPLAY_NAME},null,null,null)){
        String actual=row!=null&&row.moveToFirst()?row.getString(0):null;
        if(!DownloadFileFormat.keepsExtension(requested,actual))throw new IOException("默认下载目录无法保留文件扩展名");
        return new Target(c,pending,actual,directory(c)+actual,null);
      }
    }catch(IOException|RuntimeException unavailable){
      if(pending!=null)try{c.getContentResolver().delete(pending,null,null);}catch(RuntimeException cleanup){unavailable.addSuppressed(cleanup);}
      try{return local(c,name);}catch(IOException|RuntimeException localFailure){localFailure.addSuppressed(unavailable);throw localFailure;}
    }
  }
  static String uniqueName(Context c,String name)throws IOException {
    if (Build.VERSION.SDK_INT < 29) throw new IOException("当前系统不支持公共下载目录");
    for(int i=0;i<10000;i++){
      String candidate=DownloadFileFormat.numberedName(name,i);
      try(Cursor row=c.getContentResolver().query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,new String[]{MediaStore.MediaColumns._ID},MediaStore.MediaColumns.RELATIVE_PATH+"=? AND "+MediaStore.MediaColumns.DISPLAY_NAME+"=?",new String[]{directory(c),candidate},null)){
        if(row==null)throw new IOException("无法确认默认文件名");
        if(!row.moveToFirst())return candidate;
      }
    }
    throw new IOException("同名文件过多，请在下载管理中另存为");
  }
  static Target local(Context c,String name)throws IOException {
    String clean=DownloadFileFormat.safeName(name);String id=UUID.randomUUID().toString();File folder=new File(c.getFilesDir(),"saved-downloads/"+id);if(!folder.mkdirs())throw new IOException("应用文件目录无法创建");Uri uri=new Uri.Builder().scheme("content").authority(c.getPackageName()+".saved-downloads").appendPath(String.valueOf(Profiles.slot(c))).appendPath(id).appendPath(clean).build();return new Target(c,uri,clean,"应用内文件/窗口_"+(Profiles.slot(c)+1)+"/"+clean,new File(folder,clean));
  }
  static void recover(Context c,JSONObject task)throws Exception{
    if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper())throw new IllegalStateException("Download recovery must run off the main thread");
    String pending=task.optString("pendingDestination");if(pending.isEmpty())return;
    SavedFileDeletion.lease(c,Uri.parse(pending),()->{recoverOwned(c,task);return null;});
  }
  /** Caller retains the destination lease through metadata publication. */
  static void recoverOwned(Context c,JSONObject task){String pending=task.optString("pendingDestination");if(pending.isEmpty())return;boolean saved=false,verified=false;Uri uri=Uri.parse(pending);try{
    if(Build.VERSION.SDK_INT>=29&&"media".equals(uri.getAuthority())){try(Cursor row=c.getContentResolver().query(uri,new String[]{MediaStore.MediaColumns.IS_PENDING,MediaStore.MediaColumns.RELATIVE_PATH,MediaStore.MediaColumns.OWNER_PACKAGE_NAME},null,null,null)){if(row!=null){if(!row.moveToFirst())verified=true;else if(directory(c).equals(row.getString(1))&&c.getPackageName().equals(row.getString(2))){saved=row.getInt(0)==0;verified=saved||c.getContentResolver().delete(uri,null,null)==1;}}}}
    else if((c.getPackageName()+".saved-downloads").equals(uri.getAuthority())){File file=SavedDownloadProvider.resolve(c,uri);if(uri.getPathSegments().get(0).equals(String.valueOf(Profiles.slot(c)))){saved=file.isFile();verified=true;if(!saved){new File(file.getParentFile(),"payload.part").delete();file.getParentFile().delete();}}}
    if(saved){JSONObject recovered=J.parse(task.toString());DownloadTasks.put(recovered,"uri",pending);saved=!DownloadLibrary.get(c).isRemoved(recovered);}
    if(saved){DownloadTasks.put(task,"state","saved","reason","","uri",pending,"location",task.optString("pendingLocation"),"name",task.optString("pendingName",task.optString("name","文件")));JSONObject facts=SavedDownloadMetadata.describe(c,uri);for(String key:new String[]{"actualName","actualMime"})if(facts.has(key))DownloadTasks.put(task,key,facts.opt(key));DownloadMetadataValues.checked(task,DownloadMetadataValues.bytes(facts),facts.optString("sizeSource","provider-size"),facts.optString("metadataResult","unknown"));}
  }catch(Exception ignored){verified=false;}if(verified)DownloadTaskRevisions.clearPending(task);else DownloadTasks.put(task,"state","paused","reason","保存结果待确认；请查看原保存位置或重试核验。");}
}
