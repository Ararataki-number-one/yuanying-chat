package local.pocketchat;

import android.content.Context;
import android.os.Bundle;
import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardOpenOption;
import org.json.JSONObject;

/** Removes an old embedded Chromium profile only during an explicit reset or delete. */
final class ChromiumProfileCleanup {
  private static final String RETRY_MESSAGE="旧浏览器资料仍被占用，重新打开应用后可继续清理。";
  private static final String ENGINE_DIRECTORY="cefrium-browser";
  private static final String ENGINE_LOCK="cefrium-browser.lock";
  private static EngineLease heldEngine;
  private ChromiumProfileCleanup() {}

  static final class Deferred extends IOException {
    Deferred(){super(RETRY_MESSAGE);}
  }

  static synchronized void holdEngine(Context context)throws IOException {
    if(heldEngine!=null)return;
    EngineLease lease=acquire(trustedRoot(context));
    if(lease==null)throw new IOException("Chromium 资料锁正被占用，请稍后重试");
    heldEngine=lease;
  }

  static File dataDirectory(Context context)throws IOException {
    File directory=new File(trustedRoot(context),ENGINE_DIRECTORY);
    if(Files.isSymbolicLink(directory.toPath())||!absent(directory)&&!directory.isDirectory())
      throw new IOException("Chromium 目录无效，清理尚未确认");
    return directory;
  }

  static File profileDirectory(Context context,EnvironmentSpec.Identity identity)throws IOException {
    return new File(dataDirectory(context),"profile-env-"+identity.environmentId+"-"+identity.generation);
  }

  static EnvironmentSpec.Identity previous(EnvironmentSpec.Identity current)throws IOException {
    if(current.generation<=0)throw new IOException("环境资料代际无效");
    return new EnvironmentSpec.Identity(current.slot,current.generation-1,current.environmentId);
  }

  /** Confirm the old identity came from an active durable reset/delete transaction. */
  static void requireRetired(Context context,EnvironmentSpec.Identity older)throws IOException {
    JSONObject row=ProfileCatalog.get(context).item(older.slot);
    boolean resetting=row.optBoolean("created")&&row.optBoolean("resetting")&&!row.optBoolean("deleting");
    boolean deleting=!row.optBoolean("created")&&row.optBoolean("deleting")&&!row.optBoolean("resetting");
    if(!(resetting||deleting)||older.generation==Integer.MAX_VALUE||row.optInt("generation",-1)!=older.generation+1
        ||!older.environmentId.equals(row.optString("environmentId")))
      throw new IOException("Chromium 清理对应的环境已变化");
  }

  static synchronized void clearRetired(Context context,EnvironmentSpec.Identity older)throws IOException {
    requireRetired(context,older);
    if(absent(dataDirectory(context)))return;
    try(EngineLease lease=acquire(trustedRoot(context))){
      if(lease==null){
        // Main process holds the live Chromium engine. Ask it to close & delete this profile directly.
        Bundle args=new Bundle();
        args.putInt("slot",older.slot);
        args.putInt("generation",older.generation);
        args.putString("environmentId",older.environmentId);
        Bundle reply;
        try{
          reply=Profiles.global(context).getContentResolver().call(NetworkBridge.uri(context,0),"deleteCefriumProfile",null,args);
        }catch(RuntimeException unavailable){
          throw new Deferred();
        }
        if(reply==null||!reply.getBoolean("deleted"))throw new Deferred();
        File target=profileDirectory(context,older);
        if(reply.getBoolean("deferredOnDisk")){
          // Profile was opened in the live main-process Chromium engine: cookies & site data
          // have been wiped, sessions closed, and Cefrium scheduled physical deletion in
          // pending-delete for the next cold start.
          if(!absent(target)&&!CefriumEngine.isPendingDeleteScheduled(dataDirectory(context),CefriumEngine.profileName(older)))
            throw new Deferred();
          return;
        }
        if(!absent(target))throw new IOException("旧浏览器资料尚未清理");
        return;
      }
      requireRetired(context,older);
      File target=profileDirectory(context,older);
      EnvironmentBrowserData.erase(target);
      if(!absent(target))throw new IOException("旧浏览器资料尚未清理");
    }
  }

  private static File trustedRoot(Context context)throws IOException {
    File root=Profiles.global(context).getNoBackupFilesDir();
    if(Files.isSymbolicLink(root.toPath())||!root.isDirectory())throw new IOException("应用资料目录无效");
    return root.getCanonicalFile();
  }

  private static boolean absent(File file){return Files.notExists(file.toPath(),LinkOption.NOFOLLOW_LINKS);}

  private static EngineLease acquire(File root)throws IOException {
    FileChannel channel=FileChannel.open(new File(root,ENGINE_LOCK).toPath(),StandardOpenOption.CREATE,
      StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
    try{
      FileLock lock=channel.tryLock();
      if(lock!=null)return new EngineLease(channel,lock);
    }catch(OverlappingFileLockException occupied){
      // Another caller in this process already owns the exact lock.
    }catch(IOException|RuntimeException unavailable){channel.close();throw unavailable;}
    channel.close();
    return null;
  }

  private static final class EngineLease implements AutoCloseable {
    final FileChannel channel;
    final FileLock lock;
    EngineLease(FileChannel channel,FileLock lock){this.channel=channel;this.lock=lock;}
    @Override public void close()throws IOException{try{lock.release();}finally{channel.close();}}
  }
}
