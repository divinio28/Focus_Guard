package t;
public class Main extends android.app.Activity {
    protected void onCreate(android.os.Bundle b) {
        super.onCreate(b);
        if (android.net.VpnService.prepare(this) == null) startService(new android.content.Intent(this, Vpn.class));
    }
}
