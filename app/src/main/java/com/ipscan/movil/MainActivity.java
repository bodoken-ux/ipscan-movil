package com.ipscan.movil;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.net.Inet4Address;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.TreeSet;

public class MainActivity extends Activity {

    private static final int MAX_HOSTS = 4096;
    private static final int GREEN = Color.rgb(76, 201, 120);
    private static final int GREY = Color.rgb(150, 155, 165);

    private final TreeMap<Long, Scanner.Host> results = new TreeMap<>();
    private final List<Scanner.Host> visible = new ArrayList<>();
    private final HostAdapter adapter = new HostAdapter();

    private EditText from;
    private EditText to;
    private EditText ports;
    private Button scanButton;
    private CheckBox onlyAlive;
    private ProgressBar progress;
    private TextView status;
    private Scanner scanner;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(12), dp(14), 0);

        TextView title = new TextView(this);
        title.setText("IP Scan Movil");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        from = field("IP inicial", "");
        to = field("IP final", "");
        root.addView(row(from, to));
        ports = field("Puertos separados por comas", "21,22,23,80,443,445,3389,8080");
        root.addView(ports);

        scanButton = button("Escanear", v -> toggleScan());
        root.addView(row(scanButton, button("Mi red", v -> detectNetwork(true)),
                button("Exportar", v -> export())));

        onlyAlive = new CheckBox(this);
        onlyAlive.setText("Mostrar solo equipos activos");
        onlyAlive.setChecked(true);
        onlyAlive.setOnCheckedChangeListener((v, checked) -> refresh());
        root.addView(onlyAlive);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(progress, new LinearLayout.LayoutParams(-1, -2));
        status = new TextView(this);
        status.setTextColor(GREY);
        status.setPadding(0, dp(4), 0, dp(6));
        root.addView(status);

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> showHost(visible.get(position)));
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        if (Build.VERSION.SDK_INT >= 35) {
            // Desde Android 15 la app se dibuja bajo las barras del sistema.
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(dp(14) + bars.left, dp(12) + bars.top,
                        dp(14) + bars.right, bars.bottom);
                return insets;
            });
        }
        setContentView(root);
        detectNetwork(true);
    }

    @Override
    protected void onDestroy() {
        if (scanner != null) scanner.stop();
        super.onDestroy();
    }

    /** Usa la Wi-Fi o Ethernet; con fill, rellena ademas el rango. */
    private void detectNetwork(boolean fill) {
        ConnectivityManager cm =
                (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        for (Network network : cm.getAllNetworks()) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(network);
            LinkProperties link = cm.getLinkProperties(network);
            if (caps == null || link == null) continue;
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) continue;
            for (LinkAddress address : link.getLinkAddresses()) {
                if (!(address.getAddress() instanceof Inet4Address)) continue;
                // Evita que el trafico salga por datos moviles si la Wi-Fi no tiene Internet.
                cm.bindProcessToNetwork(network);
                if (fill) {
                    String mine = address.getAddress().getHostAddress();
                    int prefix = Math.min(30, Math.max(24, address.getPrefixLength()));
                    long size = 1L << (32 - prefix);
                    long base = Scanner.parse(mine) / size * size;
                    from.setText(Scanner.format(base + 1));
                    to.setText(Scanner.format(base + size - 2));
                    status.setText("Tu IP: " + mine + "/" + address.getPrefixLength());
                }
                return;
            }
        }
        cm.bindProcessToNetwork(null);
        if (fill) status.setText("Sin Wi-Fi detectada. Conectate o escribe el rango a mano.");
    }

    private void toggleScan() {
        if (scanner != null) {
            scanner.stop();
            finishScan("Detenido");
            return;
        }
        long start = Scanner.parse(from.getText().toString());
        long end = Scanner.parse(to.getText().toString());
        if (start < 0 || end < start) {
            toast("Rango de IP no valido");
            return;
        }
        if (end - start + 1 > MAX_HOSTS) {
            toast("El maximo es de " + MAX_HOSTS + " direcciones");
            return;
        }
        List<Integer> portList = parsePorts();
        if (portList == null) {
            toast("Lista de puertos no valida");
            return;
        }
        detectNetwork(false);
        results.clear();
        refresh();
        progress.setMax((int) (end - start + 1));
        progress.setProgress(0);
        scanButton.setText("Detener");
        status.setText("Escaneando...");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        final Scanner current = new Scanner();
        scanner = current;
        current.start(start, end, portList, (host, done, total) -> runOnUiThread(() -> {
            if (scanner != current) return;
            results.put(host.ip, host);
            if (host.alive || !onlyAlive.isChecked()) refresh();
            // Las llamadas pueden llegar desordenadas: cuenta lo recibido.
            progress.setProgress(results.size());
            status.setText(results.size() + " de " + total + " - " + countAlive() + " activos");
            if (results.size() == total) finishScan("Terminado");
        }));
    }

    private void finishScan(String message) {
        scanner = null;
        scanButton.setText("Escanear");
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        status.setText(message + " - " + countAlive() + " activos de "
                + results.size() + " comprobados");
    }

    private List<Integer> parsePorts() {
        TreeSet<Integer> set = new TreeSet<>();
        for (String part : ports.getText().toString().split("[,\\s]+")) {
            if (part.isEmpty()) continue;
            if (!part.matches("[0-9]{1,5}")) return null;
            int port = Integer.parseInt(part);
            if (port < 1 || port > 65535) return null;
            set.add(port);
        }
        return new ArrayList<>(set);
    }

    private int countAlive() {
        int count = 0;
        for (Scanner.Host host : results.values()) if (host.alive) count++;
        return count;
    }

    private void refresh() {
        visible.clear();
        for (Scanner.Host host : results.values()) {
            if (host.alive || !onlyAlive.isChecked()) visible.add(host);
        }
        adapter.notifyDataSetChanged();
    }

    private static String describe(Scanner.Host host) {
        if (!host.alive) return "Sin respuesta";
        StringBuilder text = new StringBuilder();
        text.append(String.format(Locale.getDefault(), "%.1f ms", host.ms));
        if (!host.name.isEmpty()) text.append(" - ").append(host.name);
        if (!host.mac.isEmpty()) text.append("\nMAC: ").append(host.mac);
        text.append("\nPuertos: ").append(host.ports.isEmpty() ? "ninguno abierto" : join(host.ports));
        return text.toString();
    }

    private static String join(List<Integer> list) {
        StringBuilder text = new StringBuilder();
        for (int port : list) {
            if (text.length() > 0) text.append(", ");
            text.append(port);
        }
        return text.toString();
    }

    private void showHost(final Scanner.Host host) {
        final String ip = Scanner.format(host.ip);
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle(ip)
                .setMessage(describe(host))
                .setPositiveButton("Copiar IP", (d, w) -> {
                    ClipboardManager clipboard =
                            (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    clipboard.setPrimaryClip(ClipData.newPlainText("IP", ip));
                    toast("IP copiada");
                })
                .setNegativeButton("Cerrar", null);
        final String url = webUrl(host, ip);
        if (url != null) {
            dialog.setNeutralButton("Abrir web", (d, w) -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (ActivityNotFoundException e) {
                    toast("No hay navegador instalado");
                }
            });
        }
        dialog.show();
    }

    private static String webUrl(Scanner.Host host, String ip) {
        if (host.ports.contains(80)) return "http://" + ip;
        if (host.ports.contains(443)) return "https://" + ip;
        if (host.ports.contains(8080)) return "http://" + ip + ":8080";
        return null;
    }

    private void export() {
        if (visible.isEmpty()) {
            toast("No hay resultados que exportar");
            return;
        }
        StringBuilder csv = new StringBuilder("IP;Estado;Ping ms;Nombre;MAC;Puertos\n");
        for (Scanner.Host host : visible) {
            csv.append(Scanner.format(host.ip)).append(';')
                    .append(host.alive ? "Activo" : "Sin respuesta").append(';')
                    .append(host.alive ? String.format(Locale.ROOT, "%.1f", host.ms) : "").append(';')
                    .append(host.name.replace(';', ' ')).append(';')
                    .append(host.mac).append(';')
                    .append(join(host.ports)).append('\n');
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, "Resultados IP Scan");
        send.putExtra(Intent.EXTRA_TEXT, csv.toString());
        startActivity(Intent.createChooser(send, "Exportar resultados"));
    }

    private EditText field(String hint, String value) {
        EditText edit = new EditText(this);
        edit.setHint(hint);
        edit.setText(value);
        edit.setSingleLine(true);
        edit.setTextSize(15);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        return edit;
    }

    private Button button(String text, View.OnClickListener action) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setOnClickListener(action);
        return button;
    }

    private LinearLayout row(View... views) {
        LinearLayout row = new LinearLayout(this);
        for (View view : views) row.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private class HostAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return visible.size();
        }

        @Override
        public Object getItem(int position) {
            return visible.get(position);
        }

        @Override
        public long getItemId(int position) {
            return visible.get(position).ip;
        }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            LinearLayout box = (LinearLayout) recycled;
            if (box == null) {
                box = new LinearLayout(MainActivity.this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setPadding(dp(4), dp(10), dp(4), dp(10));
                TextView ip = new TextView(MainActivity.this);
                ip.setTextSize(17);
                ip.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                box.addView(ip);
                box.addView(new TextView(MainActivity.this));
            }
            Scanner.Host host = visible.get(position);
            TextView ip = (TextView) box.getChildAt(0);
            ip.setText("* " + Scanner.format(host.ip));
            ip.setTextColor(host.alive ? GREEN : GREY);
            ((TextView) box.getChildAt(1)).setText(describe(host));
            return box;
        }
    }
}
