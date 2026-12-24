package android.app;

public abstract class ActivityManager {
  public static class RunningAppProcessInfo {
    public int uid;
    public String processName;
  }
  public abstract java.util.List<RunningAppProcessInfo> getRunningAppProcesses();
}
