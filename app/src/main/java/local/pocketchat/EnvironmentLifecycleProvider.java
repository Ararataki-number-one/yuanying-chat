package local.pocketchat;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;

/** Routes local lifecycle calls to the selected environment process. */
public class EnvironmentLifecycleProvider extends ContentProvider {
  @Override public boolean onCreate(){return true;}
  @Override public String getType(Uri uri){throw new UnsupportedOperationException();}
  @Override public Cursor query(Uri uri,String[] projection,String selection,String[] selectionArgs,String sortOrder){throw new UnsupportedOperationException();}
  @Override public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
  @Override public int delete(Uri uri,String selection,String[] selectionArgs){throw new UnsupportedOperationException();}
  @Override public int update(Uri uri,ContentValues values,String selection,String[] selectionArgs){throw new UnsupportedOperationException();}

  @Override public Bundle call(String method,String arg,Bundle extras){
    if(!"appVisibility".equals(method))return super.call(method,arg,extras);
    if(Binder.getCallingUid()!=Process.myUid())throw new SecurityException("仅应用可读取界面状态");
    Bundle value=AppVisibility.snapshot();
    if(extras==null||extras.getInt("expectedPid",-1)!=Process.myPid())value.putBoolean("known",false);
    return value;
  }
  public static final class Profile1 extends EnvironmentLifecycleProvider {}
  public static final class Profile2 extends EnvironmentLifecycleProvider {}
  public static final class Profile3 extends EnvironmentLifecycleProvider {}
  public static final class Profile4 extends EnvironmentLifecycleProvider {}
  public static final class Profile5 extends EnvironmentLifecycleProvider {}
  public static final class Profile6 extends EnvironmentLifecycleProvider {}
  public static final class Profile7 extends EnvironmentLifecycleProvider {}
}
