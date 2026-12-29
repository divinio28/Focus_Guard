package test.probe;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** Asks a web server once, and logs what happened under the number it was started with. */
public class Main extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String number = getIntent().getStringExtra("n");
        new Thread(() -> Log.i("FocusProbe", "#" + number + " " + ask())).start();
    }

    private static String ask() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("example.com", 80), 8000);
            socket.setSoTimeout(8000);
            socket.getOutputStream()
                    .write("GET / HTTP/1.0\r\nHost: example.com\r\n\r\n"
                            .getBytes(StandardCharsets.US_ASCII));
            return String.valueOf(new BufferedReader(
                            new InputStreamReader(socket.getInputStream(), "US-ASCII"))
                    .readLine());
        } catch (IOException error) {
            return "failed: " + error;
        }
    }
}
