package com.dualcam.v3;
import android.app.Activity;
import android.content.Intent;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.InputStream;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class Main extends Activity {
  static final int ORANGE = 0xFFFF7A00, PANEL = 0xFF121212;
  static final int[] ISOS = {100,125,160,200,250,320,400,500,640,800,1000,1250,1600,2000,2500,3200,4000,5000,6400,8000,10000,12800,16000,20000,25600,32000};
  final Cam[] cams = new Cam[2];

  class Cam {
    final ConcurrentLinkedQueue<Task> tasks = new ConcurrentLinkedQueue<>();
    volatile Ptp ptp;
    volatile Lut lut;
    volatile boolean running;
    volatile long iso = -1;
    EditText ip; ImageView view; TextView hud; Button rec;

    void queue(Task t) { if (running) tasks.add(t); }

    void start() {
      if (running) return;
      running = true;
      String address = ip.getText().toString().trim();
      getPreferences(0).edit().putString("ip" + (this == cams[0] ? 0 : 1), address).apply();
      hud.setText("Conectando…");
      new Thread(() -> loop(address)).start();
    }

    void loop(String address) {
      Ptp p = new Ptp();
      try {
        p.connect(address);
        ptp = p;
        long last = 0;
        while (running) {
          for (Task t; (t = tasks.poll()) != null; ) {
            try { t.run(p); } catch (Ptp.PtpError e) { toast(e.getMessage()); }
          }
          try {
            byte[] j = p.liveView();
            if (j != null) {
              Bitmap b = BitmapFactory.decodeByteArray(j, 0, j.length);
              Lut l = lut;
              if (b != null) { Bitmap shown = l == null ? b : l.apply(b); view.post(() -> view.setImageBitmap(shown)); }
            }
          } catch (Ptp.PtpError e) { Thread.sleep(100); }
          if (System.currentTimeMillis() - last > 500) { last = System.currentTimeMillis(); status(p.op(0x9209, null)); }
        }
      } catch (Exception e) { toast("Cámara: " + e.getMessage()); }
      p.close();
      ptp = null; running = false; tasks.clear();
      hud.post(() -> hud.setText("DESCONECTADA"));
    }

    void status(byte[] d) {
      long f = Ptp.prop(d, 0x5007, 4), s = Ptp.prop(d, 0xD20D, 6), bat = Ptp.prop(d, 0xD218, 1), r = Ptp.prop(d, 0xD21D, 2);
      iso = Ptp.prop(d, 0xD21E, 6);
      String av = f <= 0 || f >= 0xFFFE ? "--" : String.format("%.1f", f / 100f);
      long num = s >> 16, den = s & 0xFFFF;
      String tv = s <= 0 || den == 0 ? "--" : num == 1 ? "1/" + den : (num / (float) den) + "\"";
      String is = iso < 0 ? "--" : (iso & 0xFFFFFF) == 0xFFFFFF ? "AUTO" : "" + (iso & 0xFFFFFF);
      String text = "f/" + av + "   " + tv + "   ISO " + is + (bat >= 0 && bat <= 100 ? "   BAT " + bat + "%" : "");
      hud.post(() -> {
        hud.setText((r == 1 ? "● REC   " : "STBY   ") + text);
        hud.setTextColor(r == 1 ? Color.RED : ORANGE);
      });
    }
  }
  interface Task { void run(Ptp p) throws Exception; }

  void toast(String m) { runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_LONG).show()); }

  LinearLayout box(boolean vertical) {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
    return l;
  }
  Button button(LinearLayout parent, String label, Runnable action) {
    Button b = new Button(this);
    b.setText(label); b.setTextColor(ORANGE); b.setTextSize(11); b.setAllCaps(false);
    b.setPadding(0, 0, 0, 0); b.setMinWidth(0); b.setMinimumWidth(0);
    GradientDrawable g = new GradientDrawable();
    g.setColor(PANEL); g.setStroke(2, ORANGE); g.setCornerRadius(12);
    b.setBackground(g);
    b.setOnClickListener(v -> action.run());
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, (int) (40 * getResources().getDisplayMetrics().density), 1);
    lp.setMargins(3, 3, 3, 3);
    parent.addView(b, lp);
    return b;
  }

  void isoStep(Cam c, int dir) {
    c.queue(p -> {
      long now = c.iso & 0xFFFFFF;
      int i = 0;
      while (i < ISOS.length - 1 && ISOS[i] < now) i++;
      p.set32(0xD21E, ISOS[Math.max(0, Math.min(ISOS.length - 1, i + dir))]);
    });
  }

  View panel(int index) {
    Cam c = cams[index] = new Cam();
    LinearLayout col = box(true), top = box(false), a = box(false), b = box(false);
    c.ip = new EditText(this);
    c.ip.setHint("IP cámara " + (index == 0 ? "A" : "B"));
    c.ip.setText(getPreferences(0).getString("ip" + index, ""));
    c.ip.setTextColor(Color.WHITE); c.ip.setHintTextColor(Color.GRAY); c.ip.setSingleLine(); c.ip.setTextSize(13);
    top.addView(c.ip, new LinearLayout.LayoutParams(0, -2, 2));
    button(top, "Conectar", c::start);
    button(top, "LUT", () -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), index));
    button(top, "LUT off", () -> c.lut = null);
    col.addView(top);
    c.hud = new TextView(this);
    c.hud.setText("DESCONECTADA"); c.hud.setTextColor(ORANGE); c.hud.setTextSize(15);
    c.hud.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); c.hud.setGravity(Gravity.CENTER);
    col.addView(c.hud);
    c.view = new ImageView(this);
    c.view.setBackgroundColor(PANEL);
    col.addView(c.view, new LinearLayout.LayoutParams(-1, 0, 1));
    button(a, "IRIS −", () -> c.queue(p -> p.step(0x5007, -1)));
    button(a, "IRIS +", () -> c.queue(p -> p.step(0x5007, 1)));
    button(a, "SHUT −", () -> c.queue(p -> p.step(0xD20D, -1)));
    button(a, "SHUT +", () -> c.queue(p -> p.step(0xD20D, 1)));
    button(b, "ISO −", () -> isoStep(c, -1));
    button(b, "ISO +", () -> isoStep(c, 1));
    button(b, "ISO auto", () -> c.queue(p -> p.set32(0xD21E, 0xFFFFFF)));
    c.rec = button(b, "● REC", () -> c.queue(p -> p.button(0xD2C8)));
    col.addView(a); col.addView(b);
    return col;
  }

  void find() {
    toast("Buscando cámaras…");
    new Thread(() -> {
      List<String> found = Collections.synchronizedList(new ArrayList<>());
      ExecutorService pool = Executors.newFixedThreadPool(48);
      try {
        for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
          for (InetAddress a : Collections.list(n.getInetAddresses())) {
            if (!(a instanceof Inet4Address) || !a.isSiteLocalAddress()) continue;
            String ip = a.getHostAddress(), base = ip.substring(0, ip.lastIndexOf('.') + 1);
            for (int i = 1; i < 255; i++) {
              String host = base + i;
              if (!host.equals(ip)) pool.execute(() -> {
                try (Socket s = new Socket()) { s.connect(new InetSocketAddress(host, 15740), 500); found.add(host); } catch (Exception ignored) {}
              });
            }
          }
        pool.shutdown();
        pool.awaitTermination(20, TimeUnit.SECONDS);
      } catch (Exception e) { toast(e.getMessage()); }
      runOnUiThread(() -> {
        for (int i = 0; i < Math.min(2, found.size()); i++) cams[i].ip.setText(found.get(i));
        toast("Encontradas: " + found);
      });
    }).start();
  }

  @Override protected void onCreate(Bundle state) {
    super.onCreate(state);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    LinearLayout root = box(true), bar = box(false), row = box(false);
    root.setBackgroundColor(Color.BLACK);
    button(bar, "Buscar cámaras", this::find);
    button(bar, "● REC AMBAS (alterna)", () -> { for (Cam c : cams) c.rec.performClick(); });
    root.addView(bar);
    for (int i = 0; i < 2; i++) row.addView(panel(i), new LinearLayout.LayoutParams(0, -1, 1));
    root.addView(row, new LinearLayout.LayoutParams(-1, 0, 1));
    setContentView(root);
  }

  @Override protected void onActivityResult(int index, int result, Intent data) {
    if (result != RESULT_OK || data == null) return;
    Uri uri = data.getData();
    try (InputStream s = getContentResolver().openInputStream(uri)) {
      cams[index].lut = Lut.load(s);
      toast("LUT cargado");
    } catch (Exception e) { toast("LUT: " + e.getMessage()); }
  }

  @Override protected void onDestroy() {
    for (Cam c : cams) c.running = false;
    super.onDestroy();
  }
}
