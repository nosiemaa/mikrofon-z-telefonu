package pl.mikrofon.telefon;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.os.*;
import android.view.WindowManager;
import android.widget.*;
import java.io.*;
import java.util.*;

public class MicActivity extends Activity {
    private static final UUID SERIAL = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    private TextView status;
    private Button start, stop;
    private Spinner computers;
    private final List<BluetoothDevice> paired = new ArrayList<>();
    private Session active;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(40, 100, 40, 40);
        TextView title = new TextView(this);
        title.setTextSize(28);
        title.setText("Mikrofon z telefonu");
        computers = new Spinner(this);
        start = new Button(this); start.setText("Uruchom mikrofon");
        stop = new Button(this); stop.setText("Zatrzymaj"); stop.setEnabled(false);
        status = new TextView(this);
        layout.addView(title); layout.addView(computers); layout.addView(start);
        layout.addView(stop); layout.addView(status); setContentView(layout);
        start.setOnClickListener(v -> begin());
        stop.setOnClickListener(v -> finishSession());
    }

    private boolean allowed(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    @Override protected void onResume() {
        super.onResume();
        if (Build.VERSION.SDK_INT < 31 || allowed(Manifest.permission.BLUETOOTH_CONNECT)) refresh();
        else status.setText("Zezwól na Bluetooth, aby wybrać sparowany komputer.");
    }

    private void refresh() {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        paired.clear();
        List<String> names = new ArrayList<>();
        if (adapter != null && adapter.isEnabled()) {
            paired.addAll(adapter.getBondedDevices());
            for (BluetoothDevice device : paired) names.add(device.getName() + " · " + device.getAddress());
        }
        computers.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        status.setText(names.isEmpty() ? "Włącz Bluetooth i sparuj komputer w ustawieniach telefonu." : "Wybierz komputer i uruchom mikrofon.");
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != 1) return;
        for (int result : results) if (result != PackageManager.PERMISSION_GRANTED) {
            status.setText("Aplikacja potrzebuje dostępu do mikrofonu i Bluetooth. Możesz go nadać w ustawieniach."); return;
        }
        refresh();
    }

    private void begin() {
        ArrayList<String> needs = new ArrayList<>();
        if (!allowed(Manifest.permission.RECORD_AUDIO)) needs.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 31 && !allowed(Manifest.permission.BLUETOOTH_CONNECT)) needs.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (!needs.isEmpty()) { requestPermissions(needs.toArray(new String[0]), 1); return; }
        int index = computers.getSelectedItemPosition();
        if (index < 0 || index >= paired.size()) { refresh(); return; }
        active = new Session(paired.get(index));
        start.setEnabled(false); computers.setEnabled(false); stop.setEnabled(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        status.setText("Oczekiwanie. Otwórz port telefonu w odbiorniku Windows.");
        active.start();
    }

    private void finishSession() {
        Session previous = active;
        active = null;
        if (previous != null) previous.cancelSession();
        start.setEnabled(true); computers.setEnabled(true); stop.setEnabled(false);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        status.setText("Mikrofon zatrzymany.");
    }
    @Override protected void onStop() { finishSession(); super.onStop(); }

    private class Session extends Thread {
        final BluetoothDevice computer;
        BluetoothServerSocket listener;
        BluetoothSocket peer;
        boolean cancelled;
        Session(BluetoothDevice computer) { this.computer = computer; }
        synchronized void cancelSession() {
            cancelled = true;
            try { if (listener != null) listener.close(); } catch (IOException ignored) {}
            try { if (peer != null) peer.close(); } catch (IOException ignored) {}
        }
        public void run() {
            AudioRecord recorder = null;
            String result = "Rozłączono.";
            try {
                synchronized (this) {
                    if (cancelled) return;
                    listener = BluetoothAdapter.getDefaultAdapter().listenUsingRfcommWithServiceRecord("Mikrofon z telefonu", SERIAL);
                }
                while (true) {
                    BluetoothSocket candidate = listener.accept();
                    synchronized (this) {
                        if (cancelled || !computer.equals(candidate.getRemoteDevice())) {
                            candidate.close();
                            if (cancelled) return;
                            continue;
                        }
                        peer = candidate; break;
                    }
                }
                int channel = AudioFormat.CHANNEL_IN_MONO, pcm = AudioFormat.ENCODING_PCM_16BIT;
                int minimum = AudioRecord.getMinBufferSize(16000, channel, pcm);
                if (minimum <= 0) throw new IOException("Telefon nie obsługuje nagrywania 16 kHz.");
                recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, 16000, channel, pcm, Math.max(minimum, 3200));
                recorder.startRecording();
                runOnUiThread(() -> { if (active == this) status.setText("Mikrofon aktywny. Zostaw aplikację otwartą."); });
                OutputStream output = peer.getOutputStream();
                byte[] frame = new byte[640];
                while (true) {
                    int count = recorder.read(frame, 0, frame.length);
                    if (count <= 0) throw new IOException("Błąd odczytu mikrofonu.");
                    output.write(frame, 0, count);
                }
            } catch (Exception e) { result = "Zakończono połączenie: " + e.getMessage(); }
            finally {
                if (recorder != null) recorder.release();
                cancelSession();
                final String message = result;
                runOnUiThread(() -> { if (active == this) { finishSession(); status.setText(message); } });
            }
        }
    }
}
