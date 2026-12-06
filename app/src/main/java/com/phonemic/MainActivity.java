package com.phonemic;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Collections;

/**
 * PhoneMic: streams the phone's microphone to a PC over TCP.
 * Audio format: raw PCM, 48000 Hz, mono, 16-bit signed little-endian.
 * The phone listens on a port; the PC receiver connects to it
 * (over USB via "adb forward", or over Wi-Fi to the phone's IP).
 */
public class MainActivity extends Activity {

    private static final int SAMPLE_RATE = 48000;
    private static final int FRAME_SAMPLES = 960; // 20 ms per packet
    private static final int DEFAULT_PORT = 5555;
    private static final int REQ_MIC = 1;

    private EditText portInput;
    private SeekBar gainBar;
    private TextView gainLabel;
    private TextView statusText;
    private TextView ipText;
    private ProgressBar levelBar;
    private CheckBox voiceMode;
    private Button toggleButton;

    private volatile boolean running = false;
    private volatile float gain = 1.0f;
    private volatile ServerSocket serverSocket;
    private volatile Socket clientSocket;
    private Thread worker;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        refreshIp();
        setStatus("Stopped");
    }

    // ---------- UI ----------

    private ScrollView buildUi() {
        int pad = dp(20);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("PhoneMic");
        title.setTextSize(28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        ipText = new TextView(this);
        ipText.setTextSize(16);
        ipText.setPadding(0, dp(8), 0, dp(16));
        root.addView(ipText);

        TextView portLabel = new TextView(this);
        portLabel.setText("Port");
        root.addView(portLabel);

        portInput = new EditText(this);
        portInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        portInput.setText(String.valueOf(DEFAULT_PORT));
        root.addView(portInput, matchWrap());

        gainLabel = new TextView(this);
        gainLabel.setPadding(0, dp(16), 0, 0);
        root.addView(gainLabel);

        // Gain 1.0x .. 8.0x in 0.1 steps
        gainBar = new SeekBar(this);
        gainBar.setMax(70);
        gainBar.setProgress(10); // 2.0x default boost
        gainBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) { updateGain(p); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        root.addView(gainBar, matchWrap());
        updateGain(gainBar.getProgress());

        voiceMode = new CheckBox(this);
        voiceMode.setText("Voice chat mode (noise + echo reduction)");
        voiceMode.setChecked(true);
        voiceMode.setPadding(0, dp(8), 0, dp(8));
        root.addView(voiceMode);

        TextView levelLabel = new TextView(this);
        levelLabel.setText("Mic level");
        levelLabel.setPadding(0, dp(8), 0, 0);
        root.addView(levelLabel);

        levelBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        levelBar.setMax(100);
        root.addView(levelBar, matchWrap());

        toggleButton = new Button(this);
        toggleButton.setText("Start");
        toggleButton.setTextSize(20);
        toggleButton.setOnClickListener(v -> {
            if (running) stopStreaming(); else checkPermissionAndStart();
        });
        LinearLayout.LayoutParams btnLp = matchWrap();
        btnLp.topMargin = dp(20);
        root.addView(toggleButton, btnLp);

        statusText = new TextView(this);
        statusText.setTextSize(16);
        statusText.setGravity(Gravity.CENTER_HORIZONTAL);
        statusText.setPadding(0, dp(16), 0, 0);
        root.addView(statusText, matchWrap());

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        return scroll;
    }

    private void updateGain(int progress) {
        gain = 1.0f + progress / 10.0f;
        gainLabel.setText(String.format("Boost: %.1fx", gain));
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void setStatus(String s) {
        runOnUiThread(() -> statusText.setText(s));
    }

    private void refreshIp() {
        StringBuilder sb = new StringBuilder("Phone IP (for Wi-Fi): ");
        boolean found = false;
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address) {
                        if (found) sb.append(", ");
                        sb.append(a.getHostAddress());
                        found = true;
                    }
                }
            }
        } catch (Exception ignored) { }
        if (!found) sb.append("not on Wi-Fi (USB still works)");
        ipText.setText(sb.toString());
    }

    // ---------- Permission ----------

    private void checkPermissionAndStart() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
        } else {
            startStreaming();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_MIC) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
                startStreaming();
            } else {
                setStatus("Microphone permission denied. Allow it in Settings > Apps > PhoneMic.");
            }
        }
    }

    // ---------- Streaming ----------

    private void startStreaming() {
        int port;
        try {
            port = Integer.parseInt(portInput.getText().toString().trim());
            if (port < 1024 || port > 65535) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            setStatus("Port must be a number from 1024 to 65535");
            return;
        }
        final int finalPort = port;
        final int source = voiceMode.isChecked()
                ? MediaRecorder.AudioSource.VOICE_COMMUNICATION
                : MediaRecorder.AudioSource.MIC;

        running = true;
        toggleButton.setText("Stop");
        portInput.setEnabled(false);
        voiceMode.setEnabled(false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        refreshIp();

        worker = new Thread(() -> serverLoop(finalPort, source), "PhoneMic");
        worker.start();
    }

    private void stopStreaming() {
        running = false;
        closeQuietly(clientSocket);
        closeQuietly(serverSocket);
        resetUi("Stopped");
    }

    private void resetUi(String status) {
        runOnUiThread(() -> {
            toggleButton.setText("Start");
            portInput.setEnabled(true);
            voiceMode.setEnabled(true);
            levelBar.setProgress(0);
            statusText.setText(status);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        });
    }

    private void serverLoop(int port, int source) {
        String endStatus = "Stopped";
        try (ServerSocket ss = new ServerSocket()) {
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(port));
            serverSocket = ss;
            while (running) {
                setStatus("Waiting for PC on port " + port + "...\nKeep this app open while you play.");
                Socket s = ss.accept();
                clientSocket = s;
                s.setTcpNoDelay(true);
                setStatus("Streaming to PC");
                String err = streamTo(s, source);
                closeQuietly(s);
                clientSocket = null;
                if (err != null) {
                    endStatus = err;
                    break;
                }
            }
        } catch (IOException e) {
            if (running) endStatus = "Network error: " + e.getMessage();
        } finally {
            boolean wasRunning = running;
            running = false;
            serverSocket = null;
            if (wasRunning || !"Stopped".equals(endStatus)) resetUi(endStatus);
        }
    }

    /** Returns null when the PC disconnects (keep waiting), or an error message to stop. */
    @SuppressLint("MissingPermission") // permission is checked before streaming starts
    private String streamTo(Socket socket, int source) {
        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf <= 0) return "This phone doesn't support 48 kHz recording";

        AudioRecord rec;
        try {
            rec = new AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(minBuf, FRAME_SAMPLES * 2) * 2);
        } catch (Exception e) {
            return "Couldn't open the mic: " + e.getMessage();
        }
        if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
            rec.release();
            return "Couldn't open the mic (another app may be using it)";
        }

        short[] samples = new short[FRAME_SAMPLES];
        byte[] bytes = new byte[FRAME_SAMPLES * 2];
        long lastUi = 0;
        int peak = 0;

        try {
            OutputStream out = socket.getOutputStream();
            rec.startRecording();
            while (running) {
                int n = rec.read(samples, 0, samples.length);
                if (n <= 0) continue;
                float g = gain;
                for (int i = 0; i < n; i++) {
                    int v = Math.round(samples[i] * g);
                    if (v > 32767) v = 32767;
                    else if (v < -32768) v = -32768;
                    int a = Math.abs(v);
                    if (a > peak) peak = a;
                    bytes[2 * i] = (byte) (v & 0xFF);
                    bytes[2 * i + 1] = (byte) ((v >> 8) & 0xFF);
                }
                out.write(bytes, 0, n * 2);

                long now = System.currentTimeMillis();
                if (now - lastUi > 100) {
                    final int level = peak * 100 / 32767;
                    runOnUiThread(() -> levelBar.setProgress(level));
                    peak = 0;
                    lastUi = now;
                }
            }
        } catch (IOException e) {
            // PC disconnected; go back to waiting
            if (running) setStatus("PC disconnected");
        } finally {
            try { rec.stop(); } catch (Exception ignored) { }
            rec.release();
            runOnUiThread(() -> levelBar.setProgress(0));
        }
        return null;
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c == null) return;
        try { c.close(); } catch (IOException ignored) { }
    }

    @Override
    protected void onDestroy() {
        running = false;
        closeQuietly(clientSocket);
        closeQuietly(serverSocket);
        super.onDestroy();
    }
}
