package android.app;
/** Only to compile against; the real one is in the emulated phone. */
public interface IActivityManager extends android.os.IInterface {
    void setActivityController(IActivityController c, boolean imAMonkey) throws android.os.RemoteException;
}
