package pl.mikrofon.wifi;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.*;
import com.google.zxing.integration.android.IntentIntegrator;
import com.google.zxing.integration.android.IntentResult;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import javax.net.ssl.*;

public class MainActivity extends Activity {
    private static final int MINT = 0xffa5ffd5, INK = 0xff0a0d17;
    private LinearLayout layout;
    private TextView status;
    private Button scan, stop;
    private String pending;
    private Session current;

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }
    private TextView label(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        layout.addView(view);
        return view;
    }
    private Button button(String text, int color, int foreground) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(17);
        b.setTextColor(foreground);
        b.setBackground(shape(color,16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(58));
        lp.topMargin = dp(12);
        layout.addView(b,lp);
        return b;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) pending = state.getString("pending");
        getWindow().setStatusBarColor(INK);
        getWindow().setNavigationBarColor(INK);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{INK,0xff121627,0xff222039}));
        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        layout.setPadding(dp(28),dp(28),dp(28),dp(28));
        scroll.addView(layout);
        setContentView(scroll);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.microphone);
        layout.addView(icon,dp(80),dp(80));
        TextView title = label("Mikrofon",44,Color.WHITE,true);
        title.setPadding(0,dp(16),0,0);
        label("z telefonu.",44,MINT,true);
        TextView help = label("Otwórz odbiornik na komputerze i zeskanuj jego kod. Oba urządzenia połącz z tą samą siecią.",17,0xffc1c6d6,false);
        help.setPadding(0,dp(12),0,dp(16));
        scan = button("Skanuj kod QR",MINT,INK);
        stop = button("Rozłącz",0xff293144,Color.WHITE);
        stop.setVisibility(android.view.View.GONE);
        status = label("Gotowy do połączenia",16,0xffc1c6d6,false);
        status.setPadding(0,dp(18),0,0);
        scan.setOnClickListener(v -> new IntentIntegrator(this)
                .setDesiredBarcodeFormats(java.util.Collections.singletonList("QR_CODE"))
                .setPrompt("Skieruj aparat na kod w oknie odbiornika")
                .setBeepEnabled(false).initiateScan());
        stop.setOnClickListener(v -> disconnect());
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("pending",pending);
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        IntentResult qr = IntentIntegrator.parseActivityResult(request,result,data);
        if (qr == null || qr.getContents() == null) return;
        String code = qr.getContents();
        if (!code.matches("MIC1[|]([0-9]{1,3}[.]){3}[0-9]{1,3}[|][0-9]{1,5}[|][A-F0-9]{64}[|][A-F0-9]{32}")) {
            status.setText("Ten kod nie pochodzi z odbiornika Mikrofon Wi-Fi.");
            return;
        }
        pending = code;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start();
        else requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},42);
    }
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] results) {
        super.onRequestPermissionsResult(request,names,results);
        if (request != 42) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) start();
        else status.setText("Aby przesyłać dźwięk, zezwól aplikacji na używanie mikrofonu.");
    }
    private static class Session {
        final java.net.Socket transport = new java.net.Socket();
        volatile boolean cancelled;
    }
    private void start() {
        if (pending == null || current != null) return;
        String[] parts = pending.split("[|]");
        pending = null;
        Session s = new Session();
        current = s;
        scan.setVisibility(android.view.View.GONE);
        stop.setVisibility(android.view.View.VISIBLE);
        status.setText("Łączenie z komputerem…");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        new Thread(() -> stream(s,parts),"Microphone").start();
    }
    private SSLContext secureContext(String pin) throws Exception {
        X509TrustManager trust = new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            public void checkClientTrusted(X509Certificate[] chain,String auth) throws CertificateException {
                throw new CertificateException();
            }
            public void checkServerTrusted(X509Certificate[] chain,String auth) throws CertificateException {
                try {
                    byte[] digest = MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());
                    StringBuilder hex = new StringBuilder();
                    for (byte b : digest) hex.append(String.format(java.util.Locale.US,"%02X",b & 255));
                    if (!pin.contentEquals(hex)) throw new CertificateException("Nieznany odbiornik");
                } catch (GeneralSecurityException ex) { throw new CertificateException(ex); }
            }
        };
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(null,new TrustManager[]{trust},null);
        return ssl;
    }
    private void stream(Session s,String[] parts) {
        AudioRecord mic = null;
        String message = "Rozłączono";
        try {
            int port = Integer.parseInt(parts[2]);
            InetAddress address = InetAddress.getByName(parts[1]);
            if (address.isLoopbackAddress() || address.isMulticastAddress() || address.isAnyLocalAddress())
                throw new IOException("Nieprawidłowy adres komputera");
            s.transport.connect(new InetSocketAddress(address,port),6000);
            try (SSLSocket socket = (SSLSocket)secureContext(parts[3]).getSocketFactory()
                    .createSocket(s.transport,parts[1],port,true)) {
                socket.setSoTimeout(7000);
                socket.startHandshake();
                OutputStream out = socket.getOutputStream();
                out.write(parts[4].getBytes("US-ASCII"));
                if (socket.getInputStream().read() != 1) throw new IOException("Odbiornik odrzucił połączenie");
                int channel = AudioFormat.CHANNEL_IN_MONO, pcm = AudioFormat.ENCODING_PCM_16BIT;
                int min = AudioRecord.getMinBufferSize(16000,channel,pcm);
                if (min <= 0) throw new IOException("Mikrofon nie obsługuje nagrywania 16 kHz");
                mic = new AudioRecord(MediaRecorder.AudioSource.MIC,16000,channel,pcm,Math.max(min,4096));
                mic.startRecording();
                if (mic.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IOException("Mikrofon jest niedostępny");
                runOnUiThread(() -> { if (current == s) status.setText("Połączono · mikrofon nadaje"); });
                byte[] audio = new byte[640];
                while (!s.cancelled) {
                    int n = mic.read(audio,0,audio.length);
                    if (n <= 0) throw new IOException("Błąd odczytu mikrofonu");
                    out.write(audio,0,n);
                }
            }
        } catch (Exception ex) {
            message = "Nie udało się przesłać dźwięku. Sprawdź odbiornik i sieć Wi-Fi. " + ex.getLocalizedMessage();
        } finally {
            if (mic != null) mic.release();
            try { s.transport.close(); } catch (IOException ignored) { }
            final String result = message;
            runOnUiThread(() -> { if (current == s) reset(result); });
        }
    }
    private void reset(String message) {
        current = null;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        scan.setVisibility(android.view.View.VISIBLE);
        stop.setVisibility(android.view.View.GONE);
        status.setText(message);
    }
    private void disconnect() {
        Session s = current;
        if (s == null) return;
        s.cancelled = true;
        new Thread(() -> { try { s.transport.close(); } catch(IOException ignored) {} }).start();
        reset("Rozłączono");
    }
    @Override protected void onStop() { super.onStop(); disconnect(); }
}
