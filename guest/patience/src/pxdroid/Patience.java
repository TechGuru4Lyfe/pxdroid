package pxdroid;

import android.app.ActivityManager;
import android.app.IActivityController;
import android.app.IActivityManager;
import android.content.Intent;

/**
 * Runs inside the emulated phone, started by px.sh. Everything takes longer on an emulated processor. Before Android
 * calls an app or itself stuck it asks an "activity controller", if there is one; this one answers: wait.
 * (Android's own "am monitor" cannot do it, its answer "wait" kills the app.) Crashes go the usual way.
 */
public final class Patience extends IActivityController.Stub {
    public static void main(String[] a) throws Exception {
        IActivityManager am = ActivityManager.getService();
        am.setActivityController(new Patience(), false);
        // px.sh starts it again when Android's system process does
        while (am.asBinder().pingBinder()) Thread.sleep(3000);
    }

    public boolean activityStarting(Intent i, String pkg) { return true; }
    public boolean activityResuming(String pkg) { return true; }
    public boolean appCrashed(String p, int pid, String s, String l, long t, String trace) { return true; }
    public int appEarlyNotResponding(String p, int pid, String annotation) { return 0; }
    public int appNotResponding(String p, int pid, String stats) { return 1; }
    public int systemNotResponding(String msg) { return 1; }
}
