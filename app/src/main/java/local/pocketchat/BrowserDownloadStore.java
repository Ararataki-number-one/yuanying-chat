package local.pocketchat;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import java.io.*;
import java.security.MessageDigest;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Browser destinations publish into the shared saved-file library, with no second index. */
final class BrowserDownloadStore {
  static final class Unconfirmed extends IOException {Unconfirmed(Throwable cause){super("保存结果待确认，请在下载中心核对",cause);}}
  final Context context;
  BrowserDownloadStore(Context context){this.context=context.getApplicationContext();}
  static String directory(int slot){return "Download/元婴期浏览器/窗口_"+(slot+1)+"/";}
  String directory(){return directory(Profiles.slot(context));}
  static String safeName(String value){return DownloadFileFormat.safeName(value);}
  static final class Target {
    final Context context;final Uri uri;final String name,location;final File file,part;
    Target(Context c,Uri uri,String name,String location,File file){context=c;this.uri=uri;this.name=name;this.location=location;this.file=file;part=file==null?null:new File(file.getParentFile(),"payload.part");}
    OutputStream output()throws IOException {if(file!=null)return new FileOutputStream(part);OutputStream out=context.getContentResolver().openOutputStream(uri,"w");if(out==null)throw new IOException("下载目录无法写入");return out;}
    void publish()throws IOException {if(file!=null){if(!part.renameTo(file))throw new IOException("文件保存失败");}else{ContentValues values=new ContentValues();values.put(MediaStore.MediaColumns.IS_PENDING,0);if(context.getContentResolver().update(uri,values,null,null)!=1)throw new IOException("文件保存未确认");}}
    boolean abort(){
      try{
        if(file==null)return context.getContentResolver().delete(uri,null,null)==1;
        if(part.exists())part.delete();
        if(file.exists())file.delete();
        file.getParentFile().delete();
        return !part.exists()&&!file.exists();
      }catch(RuntimeException ignored){return false;}
    }
  }
  // Keep the API 28 local destination for browser-files host recovery fixtures.
  @SuppressWarnings("ObsoleteSdkInt")
  Target create(String requested,String mime)throws IOException {
    String name=safeName(requested);
    if(Build.VERSION.SDK_INT<29)return createLocal(name);
    Uri pending=null;
    try{
      ContentResolver resolver=context.getContentResolver();
      ContentValues values=new ContentValues();
      values.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
      values.put(MediaStore.MediaColumns.MIME_TYPE,mime);
      values.put(MediaStore.MediaColumns.RELATIVE_PATH,directory());
      values.put(MediaStore.MediaColumns.IS_PENDING,1);
      pending=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
      if(pending==null)throw new IOException("下载目录不可用");
      try(Cursor row=resolver.query(pending,new String[]{MediaStore.MediaColumns.DISPLAY_NAME},null,null,null)){
        String actual=row!=null&&row.moveToFirst()?row.getString(0):null;
        if(!DownloadFileFormat.keepsExtension(name,actual))throw new IOException("下载目录无法保留文件扩展名");
        return new Target(context,pending,actual,directory()+actual,null);
      }
    }catch(IOException|RuntimeException unavailable){
      if(pending!=null)try{context.getContentResolver().delete(pending,null,null);}catch(RuntimeException cleanup){unavailable.addSuppressed(cleanup);}
      try{return createLocal(name);}catch(IOException|RuntimeException localFailure){localFailure.addSuppressed(unavailable);throw localFailure;}
    }
  }
  private Target createLocal(String name)throws IOException {
    String id=UUID.randomUUID().toString();File folder=new File(context.getFilesDir(),"saved-downloads/"+id);if(!folder.mkdirs())throw new IOException("应用下载目录无法创建");
    Uri uri=new Uri.Builder().scheme("content").authority(context.getPackageName()+".saved-downloads").appendPath(String.valueOf(Profiles.slot(context))).appendPath(id).appendPath(name).build();
    return new Target(context,uri,name,"浏览器应用内下载/"+name,new File(folder,name));
  }
  JSONObject save(BrowserDownloadTransfer.Result result,String requested,BooleanSupplier valid)throws IOException {
    return save(result,requested,valid,UUID.randomUUID().toString(),null);
  }
  JSONObject save(BrowserDownloadTransfer.Result result,String requested,BooleanSupplier valid,String id,EnvironmentSpec.Identity owner)throws IOException {
    return save(result,requested,valid,id,owner,null);
  }
  JSONObject save(BrowserDownloadTransfer.Result result,String requested,BooleanSupplier valid,String id,EnvironmentSpec.Identity owner,String sourceLabel)throws IOException {
    return save(result,requested,valid,id,owner,sourceLabel,null);
  }
  JSONObject save(BrowserDownloadTransfer.Result result,String requested,BooleanSupplier valid,String id,EnvironmentSpec.Identity owner,String sourceLabel,String expectedSha)throws IOException {
    Target target=create(requested,result.mime);boolean[] entered={false};
    try{return SavedFileDeletion.lease(context,target.uri,()->{entered[0]=true;return saveOwned(target,result,valid,id,owner,sourceLabel,expectedSha);});}
    catch(IOException failed){throw failed;}
    catch(Exception failed){throw new IOException("下载保存未完成，请在下载中心核对",failed);}
    finally{if(!entered[0])target.abort();}
  }
  /** Caller retains the same URI publication lease through library confirmation or rollback. */
  private JSONObject saveOwned(Target target,BrowserDownloadTransfer.Result result,BooleanSupplier valid,String id,EnvironmentSpec.Identity owner,String sourceLabel,String expectedSha)throws Exception {
    DownloadLibrary library=null;JSONObject row=new JSONObject();boolean indexAttempted=false;File receipt=null;
    try{
      library=DownloadLibrary.get(context);
      int slot=Profiles.slot(context);
      ProfileCatalog catalog=ProfileCatalog.get(context);
      JSONObject environment=catalog.item(slot);
      if(owner!=null&&(owner.slot!=slot||!owner.environmentId.equals(environment.optString("environmentId"))
          ||owner.generation!=environment.optInt("generation")))throw new IOException("下载环境已变化，文件未保存");
      row.put("slot",slot);row.put("id",id);row.put("state","saved");row.put("name",target.name);row.put("mime",result.mime);row.put("uri",target.uri.toString());row.put("location",target.location);
      row.put("environmentId",environment.optString("environmentId"));row.put("environmentGeneration",environment.optInt("generation"));row.put("environmentName",environment.optString("name"));
      if(sourceLabel!=null&&!sourceLabel.trim().isEmpty())row.put("sourceLabel",sourceLabel.trim());
      MessageDigest digest=DownloadPublicationJournal.sha256();long bytes=0;
      try(InputStream in=new FileInputStream(result.file);OutputStream out=target.output()){
        byte[] buffer=new byte[65536];int count;
        while((count=in.read(buffer))!=-1){
          if(!valid.getAsBoolean())throw new IOException("下载已取消或连接已变化，文件未保存");
          out.write(buffer,0,count);digest.update(buffer,0,count);bytes+=count;
        }
        if(out instanceof FileOutputStream)((FileOutputStream)out).getFD().sync();
      }
      if(bytes!=result.bytes||!valid.getAsBoolean())throw new IOException("文件保存未完成");
      row.put("time",library.publicationTime(target.uri));row.put("actualName",target.name);row.put("actualMime",result.mime);DownloadMetadataValues.checked(row,bytes,"published-copy","known");
      byte[] hash=digest.digest();
      if(expectedSha!=null)PeerAccess.verify(result.bytes,bytes,expectedSha,hash);
      receipt=DownloadPublicationJournal.prepare(context,row,hash);
      if(owner!=null&&!owner.equals(catalog.identity(slot)))throw new IOException("下载环境已变化，文件未保存");
      if(!valid.getAsBoolean())throw new IOException("文件保存已取消");
      target.publish();
      if(!valid.getAsBoolean())throw new IOException("文件保存已取消");
      // Index commit is final: the file and its pending task transition together.
      indexAttempted=true;library.addBrowserPublication(context,row);JSONObject saved=library.saved(row);
      if(saved==null||DownloadMetadataValues.bytes(saved)!=bytes)throw new IOException("下载索引未能确认，文件未保存");
      DownloadPublicationJournal.forget(receipt);
      return saved;
    }catch(Exception failure){
      try{
        boolean removed;
        if(!indexAttempted)removed=target.abort();
        else{
          JSONObject saved=library.saved(row);
          if(saved!=null){SavedFileDeletion.remove(context,saved);removed=true;}
          else removed=!library.indexed(target.uri)&&target.abort();
        }
        if(removed)DownloadPublicationJournal.forget(receipt);
        else if(receipt!=null)throw new IOException("未能确认保存文件已撤销");
      }catch(Exception cleanup){IOException uncertain=new Unconfirmed(failure);uncertain.addSuppressed(cleanup);throw uncertain;}
      throw failure;
    }
  }
  JSONArray rows(){
    DownloadPublicationJournal.recover(context);
    JSONArray selected=new JSONArray(),saved=DownloadLibrary.get(context).list();int slot=Profiles.slot(context);
    for(int i=0;i<saved.length();i++){JSONObject row=saved.optJSONObject(i);if(row!=null&&row.optInt("slot",-1)==slot)selected.put(row);}
    return selected;
  }
}
