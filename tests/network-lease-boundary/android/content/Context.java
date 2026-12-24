package android.content;

/** These JVM fixtures exercise local route leases only. */
public class Context {
  public <T> T getSystemService(Class<T> type) { throw new AssertionError(type); }
  public String getPackageName() { throw new AssertionError("unexpected Android package lookup"); }
  public ContentResolver getContentResolver() { throw new AssertionError("unexpected Android IPC"); }
}
