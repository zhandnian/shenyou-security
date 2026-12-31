package rikka.shizuku;
public final /* synthetic */ class Shizuku$$ExternalSyntheticLambda0 implements Runnable {
    public final /* synthetic */ Shizuku.OnBinderReceivedListener f$0;

    public /* synthetic */ Shizuku$$ExternalSyntheticLambda0(Shizuku.OnBinderReceivedListener onBinderReceivedListener) {
        this.f$0 = onBinderReceivedListener;
    }

    @Override // java.lang.Runnable
    public final void run() {
        this.f$0.onBinderReceived();
    }
}
