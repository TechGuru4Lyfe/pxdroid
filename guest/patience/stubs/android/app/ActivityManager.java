package android.app;
/** Only to compile against; the real one is in the emulated phone. */
public class ActivityManager {
    public static IActivityManager getService() { throw new RuntimeException(); }
}
