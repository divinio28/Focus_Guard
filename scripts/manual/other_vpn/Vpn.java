package t;
public class Vpn extends android.net.VpnService {
    private android.os.ParcelFileDescriptor tun;
    public int onStartCommand(android.content.Intent i, int f, int id) {
        tun = new Builder().addAddress("10.9.9.1", 32).addRoute("192.0.2.0", 24).establish();
        return START_NOT_STICKY;
    }
}
