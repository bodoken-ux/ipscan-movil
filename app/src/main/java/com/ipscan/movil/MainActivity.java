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
import android.net.RouteInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private static final int MAX_HOSTS = 4096;
    private static final int COLOR_LIGHT = 0xFF101418;
    private static final int COLOR_DARK = 0xFFE6E8EB;
    private static final int GREEN = Color.rgb(76, 201, 120);
    private static final int GREY = Color.rgb(150, 155, 165);

    /** MAC de ejemplo para probar el encendido sin depender de NetBIOS. */
    private static final String DEMO_MAC = "AA:BB:CC:DD:EE:FF";
    /** Archivo publico que se descarga para medir la velocidad de internet. */
    private static final String SPEED_URL =
            "https://speed.cloudflare.com/__down?bytes=25000000";

    private final TreeMap<Long, Scanner.Host> results = new TreeMap<>();
    private final List<Scanner.Host> visible = new ArrayList<>();
    private final HostAdapter adapter = new HostAdapter();
    private final ExecutorService jobs = Executors.newSingleThreadExecutor();

    private EditText from;
    private EditText to;
    private EditText ports;
    private Button scanButton;
    private Button toolsButton;
    private CheckBox onlyAlive;
    private ProgressBar progress;
    private TextView status;
    private Scanner scanner;
    private boolean dark;
    private int accent;
    private int dim;
    private List<Net.Hop> lastHops;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        dark = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        accent = dark ? COLOR_DARK : COLOR_LIGHT;
        dim = GREY;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(12), dp(14), 0);

        TextView title = new TextView(this);
        title.setText("IP Scan Movil");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(accent);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Toca cualquier titulo o dato para ver su explicacion");
        subtitle.setTextSize(12);
        subtitle.setTextColor(dim);
        subtitle.setPadding(0, 0, 0, dp(6));
        root.addView(subtitle);

        from = field("IP inicial", "");
        to = field("IP final", "");
        root.addView(row(from, to));
        ports = field("Puertos separados por comas", "21,22,23,80,443,445,3389,8080");
        root.addView(ports);

        scanButton = button("Escanear", v -> toggleScan());
        toolsButton = button("Mas herramientas", v -> showTools());
        root.addView(row(scanButton, button("Mi red", v -> detectNetwork(true)), toolsButton));

        onlyAlive = new CheckBox(this);
        onlyAlive.setText("Mostrar solo equipos activos");
        onlyAlive.setChecked(true);
        onlyAlive.setTextColor(accent);
        onlyAlive.setOnCheckedChangeListener((v, checked) -> refresh());
        root.addView(onlyAlive);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(progress, new LinearLayout.LayoutParams(-1, -2));
        status = new TextView(this);
        status.setTextColor(dim);
        status.setPadding(0, dp(4), 0, dp(6));
        root.addView(status);

        ListView list = new ListView(this);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> showHost(visible.get(position)));
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        if (Build.VERSION.SDK_INT >= 35) {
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
        jobs.shutdownNow();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- utilidades

    private LinearLayout page(String titulo, String explicacion) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(10));
        box.addView(heading(titulo, explicacion));
        return box;
    }

    private TextView heading(String titulo, String explicacion) {
        TextView text = new TextView(this);
        text.setText(titulo + "\n" + explicacion);
        text.setTextSize(14);
        text.setTextColor(accent);
        text.setPadding(0, 0, 0, dp(10));
        return text;
    }

    private TextView label(String titulo, String explicacion) {
        TextView text = new TextView(this);
        text.setText(titulo + "\n" + explicacion);
        text.setTextSize(14);
        text.setTextColor(accent);
        text.setPadding(0, dp(12), 0, dp(4));
        return text;
    }

    private TextView result() {
        TextView text = new TextView(this);
        text.setTextSize(13);
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextColor(accent);
        text.setPadding(0, dp(8), 0, dp(8));
        return text;
    }

    private void setAccent(View view, int color) {
        if (view instanceof TextView) ((TextView) view).setTextColor(color);
    }

    private void showTools() {
        LinearLayout box = page("Mas herramientas",
                "Aqui estan el encendido de equipos, el recorrido de la red, "
                        + "las pruebas de velocidad y el historial de escaneos.");
        box.addView(button("Encender un equipo (Wake-on-LAN)", v -> wakeDialog()));
        box.addView(button("Ver el recorrido de la red (saltos y tiempos)",
                v -> tracerouteDialog()));
        box.addView(button("Test de velocidad de la red privada", v -> speedLanDialog()));
        box.addView(button("Test de velocidad de internet", v -> speedInternetDialog()));
        box.addView(button("Historial de escaneos", v -> historyDialog()));
        new AlertDialog.Builder(this)
                .setTitle("Mas herramientas")
                .setView(scroll(box))
                .setNegativeButton("Cerrar", null)
                .show();
    }

    private android.widget.ScrollView scroll(View child) {
        android.widget.ScrollView view = new android.widget.ScrollView(this);
        view.addView(child);
        return view;
    }

    // ---------------------------------------------------------------- Wake-on-LAN

    private void wakeDialog() {
        LinearLayout box = page("Encender un equipo (Wake-on-LAN)",
                "Envia una senal a un equipo apagado para que se encienda. "
                        + "El equipo debe tener la opcion activada en su tarjeta de red.");
        EditText mac = field("MAC del equipo", lastMac());
        EditText broadcast = field("Direccion de difusion", broadcastAddress());
        box.addView(label("Direccion MAC", "Es el identificador de la tarjeta de red. "
                + "En muchos equipos aparece en el listado tras escanear; si no, "
                + "puedes escribirla a mano."));
        box.addView(mac);
        box.addView(label("Direccion de difusion", "La direccion que llega a todos los "
                + "equipos de tu red, normalmente la tuya terminada en .255."));
        box.addView(broadcast);
        TextView out = result();
        box.addView(out);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Wake-on-LAN")
                .setView(scroll(box))
                .setPositiveButton("Enviar", null)
                .setNegativeButton("Cerrar", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = mac.getText().toString().trim();
            if (value.equals(DEMO_MAC)) {
                out.setText("Sin MAC real: primero escanea la red y elige un equipo "
                        + "que muestre su MAC.");
                return;
            }
            final String target = broadcast.getText().toString().trim();
            sendWake(value, target, out::setText);
        });
    }

    /** Primera MAC encontrada al escanear, o un ejemplo si no hay ninguna. */
    private String lastMac() {
        for (Scanner.Host host : results.values()) {
            if (!host.mac.isEmpty()) return host.mac;
        }
        return DEMO_MAC;
    }

    private String broadcastAddress() {
        String mine = currentIp();
        if (mine == null) return "255.255.255.255";
        return mine.substring(0, mine.lastIndexOf('.')) + ".255";
    }

    // ---------------------------------------------------------------- recorrido

    private void tracerouteDialog() {
        LinearLayout box = page("Recorrido de la red",
                "Muestra por que equipos pasa la conexion hasta un destino y "
                        + "cuanto tarda cada salto. Si repites la prueba, senala "
                        + "lo que ha cambiado respecto a la vez anterior.");
        EditText destination = field("Destino", currentGateway());
        destination.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.addView(label("Destino", "Puede ser una direccion de internet, "
                + "como 8.8.8.8, o un equipo de tu propia red."));
        box.addView(destination);
        TextView out = result();
        box.addView(out);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Recorrido de la red")
                .setView(scroll(box))
                .setPositiveButton("Empezar", null)
                .setNegativeButton("Cerrar", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            v.setEnabled(false);
            String target = destination.getText().toString().trim();
            out.setText("Siguiendo la ruta hasta " + target + "...");
            final List<Net.Hop> previous = lastHops;
            jobs.execute(() -> {
                List<Net.Hop> hops = Net.traceroute(target, 20, null);
                if (previous != null) Net.compare(previous, hops);
                lastHops = hops;
                runOnUiThread(() -> {
                    StringBuilder text = new StringBuilder();
                    for (Net.Hop hop : hops) {
                        text.append(hop.label()).append('\n');
                    }
                    if (hops.isEmpty()) text.append("No se pudo seguir la ruta.");
                    out.setText(text.toString());
                    v.setEnabled(true);
                });
            });
        });
    }

    // ---------------------------------------------------------------- velocidad

    private void speedLanDialog() {
        LinearLayout box = page("Velocidad de la red privada",
                "Mide la velocidad entre el movil y un equipo de tu red que "
                        + "ofrezca una pagina web. Sirve para saber si el Wi-Fi "
                        + "va fino o si el problema esta en internet.");
        EditText host = field("Equipo dentro de tu red", currentGateway());
        box.addView(label("Equipo de prueba", "Necesita tener abierta una pagina web "
                + "(el puerto 80). El router suele valer."));
        box.addView(host);
        TextView out = result();
        box.addView(out);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Velocidad de la red privada")
                .setView(scroll(box))
                .setPositiveButton("Medir", null)
                .setNegativeButton("Cerrar", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            v.setEnabled(false);
            String target = host.getText().toString().trim();
            jobs.execute(() -> {
                Net.Speed speed = new Net.Speed();
                Net.speedLan(target, speed, text -> runOnUiThread(() -> out.setText(text)));
                runOnUiThread(() -> {
                    out.setText(report("Red privada", target, speed,
                            "Si la bajada falla es normal: la mayoria de equipos "
                                    + "no envian datos sin pedirselos."));
                    v.setEnabled(true);
                });
            });
        });
    }

    private void speedInternetDialog() {
        LinearLayout box = page("Velocidad de internet",
                "Descarga un archivo pequeno para calcular la velocidad de bajada "
                        + "de tu conexion. Gasta unos pocos megas de datos.");
        TextView out = result();
        out.setText("Esta prueba usa unos 25 MB de tu tarifa de datos. "
                + "Mejor con Wi-Fi.");
        box.addView(out);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Velocidad de internet")
                .setView(scroll(box))
                .setPositiveButton("Medir", null)
                .setNegativeButton("Cerrar", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            v.setEnabled(false);
            jobs.execute(() -> {
                Net.Speed speed = new Net.Speed();
                Net.speedInternet(SPEED_URL, 25_000_000, speed,
                        text -> runOnUiThread(() -> out.setText(text)));
                runOnUiThread(() -> {
                    out.setText(report("Internet", "servidor de pruebas", speed,
                            "La velocidad depende de la hora y de la red."));
                    v.setEnabled(true);
                });
            });
        });
    }

    private static String report(String titulo, String target, Net.Speed speed, String nota) {
        StringBuilder text = new StringBuilder();
        text.append("Prueba: ").append(titulo).append('\n');
        text.append("Destino: ").append(target).append('\n');
        text.append(speed.latencyMs >= 0
                ? String.format(Locale.getDefault(), "Respuesta: %.1f ms\n", speed.latencyMs)
                : "Respuesta: no medida\n");
        text.append(speed.downMbps >= 0
                ? String.format(Locale.getDefault(), "Bajada: %.1f Mbps\n", speed.downMbps)
                : "Bajada: no medida\n");
        text.append(speed.upMbps >= 0
                ? String.format(Locale.getDefault(), "Subida: %.1f Mbps\n", speed.upMbps)
                : "Subida: no medida\n");
        text.append('\n').append(nota);
        return text.toString();
    }

    // ---------------------------------------------------------------- historial

    private void historyDialog() {
        LinearLayout box = page("Historial de escaneos",
                "Compara el ultimo escaneo con el actual y guarda una copia "
                        + "de los resultados para abrirla luego.");
        TextView out = result();
        out.setText(historyText());
        box.addView(out);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Historial de escaneos")
                .setView(scroll(box))
                .setPositiveButton("Guardar copia", null)
                .setNegativeButton("Cerrar", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            shareResults("Resultados IP Scan.csv");
            toast("Elige donde guardar el archivo");
        });
    }

    private String historyText() {
        StringBuilder text = new StringBuilder();
        text.append("Ultimo escaneo: ").append(lastScan).append('\n');
        text.append("Equipos vistos: ").append(knownHosts.size()).append('\n');
        text.append("Puertos abiertos por equipo:\n");
        for (Scanner.Host host : results.values()) {
            if (!host.alive) continue;
            String ports = host.ports.isEmpty() ? "ninguno" : join(host.ports);
            text.append(Scanner.format(host.ip)).append(": ").append(ports).append('\n');
        }
        text.append('\n').append(history.compare());
        return text.toString();
    }

    private final ScanHistory history = new ScanHistory();
    private final TreeSet<String> knownHosts = new TreeSet<>();
    private ScanHistory.Entry lastEntry;
    private String lastScan = "todavia no has escaneado";

    /** Guarda el resultado del escaneo y lo compara con el anterior. */
    private void saveHistory() {
        lastScan = new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
                .format(new java.util.Date());
        ScanHistory.Entry entry = new ScanHistory.Entry();
        entry.time = lastScan;
        for (Scanner.Host host : results.values()) {
            if (!host.alive) continue;
            String ip = Scanner.format(host.ip);
            entry.hosts.add(ip);
            knownHosts.add(ip);
            for (int port : host.ports) entry.ports.add(port);
        }
        lastEntry = entry;
        history.add(entry);
    }

    /** Clase pequena que compara escaneos sin necesitar archivos. */
    private static class ScanHistory {
        static class Entry {
            String time = "";
            final TreeSet<String> hosts = new TreeSet<>();
            final TreeSet<Integer> ports = new TreeSet<>();
        }

        final List<Entry> entries = new ArrayList<>();

        void add(Entry entry) {
            entries.add(entry);
            while (entries.size() > 10) entries.remove(0);
        }

        String compare() {
            if (entries.size() < 2) return "Cuando hagas un segundo escaneo te dire "
                    + "que equipos han aparecido y que puertos son nuevos.";
            Entry before = entries.get(entries.size() - 2);
            Entry now = entries.get(entries.size() - 1);
            StringBuilder text = new StringBuilder();
            TreeSet<String> nuevos = new TreeSet<>(now.hosts);
            nuevos.removeAll(before.hosts);
            TreeSet<String> idos = new TreeSet<>(before.hosts);
            idos.removeAll(now.hosts);
            TreeSet<Integer> puertos = new TreeSet<>(now.ports);
            puertos.removeAll(before.ports);
            text.append("Comparado con ").append(before.time).append(":\n");
            text.append("Equipos nuevos: ")
                    .append(nuevos.isEmpty() ? "ninguno" : String.join(", ", nuevos))
                    .append('\n');
            text.append("Equipos que ya no responden: ")
                    .append(idos.isEmpty() ? "ninguno" : String.join(", ", idos))
                    .append('\n');
            text.append("Puertos nuevos: ")
                    .append(puertos.isEmpty() ? "ninguno" : join(new ArrayList<>(puertos)));
            return text.toString();
        }
    }

    // ---------------------------------------------------------------- red y escaneo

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

    /** Datos de la Wi-Fi o Ethernet elegida; null si no hay. */
    private LinkProperties currentLink() {
        detectNetwork(false);
        ConnectivityManager cm =
                (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        Network network = cm.getBoundNetworkForProcess();
        return network == null ? null : cm.getLinkProperties(network);
    }

    private String currentIp() {
        LinkProperties link = currentLink();
        if (link == null) return null;
        for (LinkAddress address : link.getLinkAddresses()) {
            if (address.getAddress() instanceof Inet4Address) {
                return address.getAddress().getHostAddress();
            }
        }
        return null;
    }

    private String currentGateway() {
        LinkProperties link = currentLink();
        if (link != null) {
            for (RouteInfo route : link.getRoutes()) {
                if (route.isDefaultRoute() && route.getGateway() instanceof Inet4Address) {
                    return route.getGateway().getHostAddress();
                }
            }
        }
        return "8.8.8.8";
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
            progress.setProgress(results.size());
            status.setText(results.size() + " de " + total + " - " + countAlive() + " activos");
            if (results.size() == total) finishScan("Terminado");
        }));
    }

    private void finishScan(String message) {
        scanner = null;
        scanButton.setText("Escanear");
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        saveHistory();
        status.setText(message + " - " + countAlive() + " activos de "
                + results.size() + " comprobados");
        buzz();
    }

    /** Avisa con una vibracion corta de que el escaneo ha acabado. */
    private void buzz() {
        Vibrator vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator == null || !vibrator.hasVibrator()) {
            toast("Escaneo terminado");
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(VibrationEffect.createOneShot(220,
                        VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(220);
            }
        } catch (RuntimeException ignored) {
            // Un aviso que falla nunca debe cerrar la app.
        }
        toast("Escaneo terminado");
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
        if (!host.mac.isEmpty()) {
            text.append("\nMAC: ").append(host.mac);
            String vendedor = Vendors.name(host.mac);
            if (!vendedor.isEmpty()) text.append(" (").append(vendedor).append(')');
        }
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
        final String vendedor = Vendors.name(host.mac);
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
        if (!host.mac.isEmpty()) {
            dialog.setNegativeButton("Encender", (d, w) -> wakeFrom(host));
        }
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
        AlertDialog shown = dialog.create();
        shown.show();
        if (!vendedor.isEmpty()) toast("Fabricante: " + vendedor);
    }

    private void wakeFrom(Scanner.Host host) {
        sendWake(host.mac, broadcastAddress(), this::toast);
    }

    private interface Message {
        void show(String text);
    }

    /** Android prohibe usar la red en el hilo de la interfaz: se envia en segundo plano. */
    private void sendWake(final String mac, final String broadcast, final Message message) {
        jobs.execute(() -> {
            String text;
            try {
                Net.wake(mac, broadcast);
                text = "Senal de encendido enviada a " + mac;
            } catch (Exception e) {
                text = "No se pudo enviar: " + e.getMessage();
            }
            final String shown = text;
            runOnUiThread(() -> message.show(shown));
        });
    }

    private static String webUrl(Scanner.Host host, String ip) {
        if (host.ports.contains(80)) return "http://" + ip;
        if (host.ports.contains(443)) return "https://" + ip;
        if (host.ports.contains(8080)) return "http://" + ip + ":8080";
        return null;
    }

    private void shareResults(String name) {
        if (visible.isEmpty()) {
            toast("No hay resultados que exportar");
            return;
        }
        StringBuilder csv = new StringBuilder("IP;Estado;Ping ms;Nombre;MAC;Fabricante;Puertos\n");
        for (Scanner.Host host : visible) {
            csv.append(Scanner.format(host.ip)).append(';')
                    .append(host.alive ? "Activo" : "Sin respuesta").append(';')
                    .append(host.alive ? String.format(Locale.ROOT, "%.1f", host.ms) : "").append(';')
                    .append(host.name.replace(';', ' ')).append(';')
                    .append(host.mac).append(';')
                    .append(Vendors.name(host.mac)).append(';')
                    .append(join(host.ports)).append('\n');
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/csv");
        send.putExtra(Intent.EXTRA_SUBJECT, name);
        send.putExtra(Intent.EXTRA_TEXT, csv.toString());
        startActivity(Intent.createChooser(send, "Exportar resultados"));
    }

    // ---------------------------------------------------------------- interfaz

    private EditText field(String hint, String value) {
        EditText edit = new EditText(this);
        edit.setHint(hint);
        edit.setText(value);
        edit.setSingleLine(true);
        edit.setTextSize(15);
        edit.setTextColor(accent);
        edit.setHintTextColor(dim);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        return edit;
    }

    private Button button(String text, View.OnClickListener action) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextSize(13);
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
                TextView detail = new TextView(MainActivity.this);
                detail.setTextSize(13);
                detail.setTextColor(accent);
                box.addView(detail);
            }
            Scanner.Host host = visible.get(position);
            TextView ip = (TextView) box.getChildAt(0);
            ip.setText("* " + Scanner.format(host.ip));
            ip.setTextColor(host.alive ? GREEN : dim);
            ((TextView) box.getChildAt(1)).setText(describe(host));
            return box;
        }
    }
}
