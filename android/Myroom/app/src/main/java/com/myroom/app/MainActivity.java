package com.myroom.app;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import android.content.SharedPreferences;
import okhttp3.*;
import org.json.JSONObject;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    private static final String DEFAULT_SERVER = "wss://YOUR-WORKER.workers.dev/ws/";
    private EditText serverInput, keyInput;
    private TextView status;
    private Button mainButton, unpairButton;
    private OkHttpClient client;
    private WebSocket socket;
    private SharedPreferences prefs;
    private boolean linked = false;
    private boolean closing = false;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        getWindow().setStatusBarColor(Color.rgb(17,19,21));
        getWindow().setNavigationBarColor(Color.rgb(17,19,21));
        prefs = getSharedPreferences("myroom", MODE_PRIVATE);
        client = new OkHttpClient.Builder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS).build();

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setPadding(24, 50, 24, 24);
        page.setBackgroundColor(Color.rgb(17,19,21));

        TextView title = new TextView(this);
        title.setText("MYROOM");
        title.setTextColor(Color.WHITE);
        title.setTextSize(25);
        title.setGravity(Gravity.CENTER);
        page.addView(title, matchWrap());

        status = new TextView(this);
        status.setText("Не подключено");
        status.setTextColor(Color.rgb(224,177,91));
        status.setTextSize(15);
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sp = matchWrap(); sp.topMargin = 24; sp.bottomMargin = 24;
        page.addView(status, sp);

        serverInput = new EditText(this);
        serverInput.setSingleLine(true);
        serverInput.setTextColor(Color.WHITE);
        serverInput.setHintTextColor(Color.GRAY);
        serverInput.setHint("wss://ваш-сервер.workers.dev/ws/");
        serverInput.setText(prefs.getString("server", DEFAULT_SERVER));
        page.addView(serverInput, matchWrap());

        keyInput = new EditText(this);
        keyInput.setSingleLine(true);
        keyInput.setTextColor(Color.WHITE);
        keyInput.setHintTextColor(Color.GRAY);
        keyInput.setHint("Секретный ключ с компьютера");
        keyInput.setText(prefs.getString("key", ""));
        LinearLayout.LayoutParams kp = matchWrap(); kp.topMargin = 10;
        page.addView(keyInput, kp);

        mainButton = new Button(this);
        mainButton.setText("ВЫКЛЮЧИТЬ ПК");
        LinearLayout.LayoutParams bp = matchWrap(); bp.topMargin = 25;
        page.addView(mainButton, bp);
        mainButton.setOnClickListener(v -> {
            if (socket != null && linked) {
                try { socket.send(new JSONObject().put("type","shutdown").toString()); }
                catch (Exception e) { setStatus("Ошибка отправки команды", false); }
            } else {
                connect();
            }
        });

        unpairButton = new Button(this);
        unpairButton.setText("Отвязать");
        page.addView(unpairButton, matchWrap());
        unpairButton.setOnClickListener(v -> unpair());

        TextView note = new TextView(this);
        note.setText("Для первой привязки введите ключ, показанный на ПК.");
        note.setTextColor(Color.GRAY); note.setTextSize(12); note.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams np = matchWrap(); np.topMargin = 22;
        page.addView(note, np);

        setContentView(page);
        if (!prefs.getString("key", "").isEmpty()) connect();
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(-1, -2);
    }

    private void setStatus(String text, boolean ok) {
        runOnUiThread(() -> status.setTextColor(ok ? Color.rgb(120,198,139) : Color.rgb(224,177,91)));
        runOnUiThread(() -> status.setText(text));
    }

    private void connect() {
        String base = serverInput.getText().toString().trim();
        String key = keyInput.getText().toString().trim().toLowerCase();
        if (base.isEmpty() || key.length() != 32) {
            setStatus("Введите адрес сервера и 32-значный ключ", false); return;
        }
        if (!base.endsWith("/")) base += "/";
        prefs.edit().putString("server", base).putString("key", key).apply();
        setStatus("Подключение…", false);
        Request request = new Request.Builder().url(base + key + "?role=phone").build();
        if (socket != null) socket.cancel();
        socket = client.newWebSocket(request, new WebSocketListener() {
            @Override public void onOpen(WebSocket ws, Response response) {
                linked = true; setStatus("Связано с компьютером", true);
            }
            @Override public void onMessage(WebSocket ws, String text) {
                try {
                    String type = new JSONObject(text).optString("type");
                    if (type.equals("unpair")) {
                        linked = false;
                        prefs.edit().remove("key").apply();
                        runOnUiThread(() -> keyInput.setText(""));
                        setStatus("Связь отвязана", false);
                        ws.close(1000, "unpaired");
                    } else if (type.equals("peer_offline")) {
                        setStatus("Компьютер не в сети", false);
                    } else if (type.equals("peer_online")) {
                        linked = true; setStatus("Связано с компьютером", true);
                    } else if (type.equals("waiting")) {
                        linked = false; setStatus("Ожидаем подключения ПК…", false);
                    }
                } catch (Exception ignored) {}
            }
            @Override public void onFailure(WebSocket ws, Throwable t, Response r) {
                linked = false; setStatus("Нет связи · повторное подключение…", false);
                scheduleReconnect();
            }
            @Override public void onClosed(WebSocket ws, int code, String reason) {
                linked = false;
                if (!closing && !prefs.getString("key", "").isEmpty()) scheduleReconnect();
            }
        });
    }

    private void scheduleReconnect() {
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(() -> {
            if (!closing && !prefs.getString("key", "").isEmpty()) connect();
        }, 3000);
    }

    private void unpair() {
        handler.removeCallbacksAndMessages(null);
        if (socket != null) {
            try { socket.send(new JSONObject().put("type","unpair").toString()); } catch (Exception ignored) {}
            socket.close(1000, "unpaired");
        }
        socket = null; linked = false;
        prefs.edit().remove("key").apply();
        keyInput.setText("");
        setStatus("Не привязано", false);
    }

    @Override protected void onDestroy() {
        closing = true;
        handler.removeCallbacksAndMessages(null);
        if (socket != null) socket.close(1000, "app closed");
        client.dispatcher().executorService().shutdown();
        super.onDestroy();
    }
}
