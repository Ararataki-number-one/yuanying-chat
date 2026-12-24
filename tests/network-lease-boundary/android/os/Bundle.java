package android.os;

public class Bundle {
  public void putInt(String key, int value) { throw new AssertionError(key); }
  public void putString(String key, String value) { throw new AssertionError(key); }
  public void putLong(String key, long value) { throw new AssertionError(key); }
  public boolean getBoolean(String key) { throw new AssertionError(key); }
  public long getLong(String key, long fallback) { throw new AssertionError(key); }
}
