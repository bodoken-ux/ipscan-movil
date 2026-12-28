package com.ipscan.movil;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Enciende equipos por red (Wake-on-LAN) y mide la velocidad de la conexion. */
class Net {

    /** Envia la trama magica de Wake-on-LAN a la MAC indicada. */
    static void wake(String mac, String broadcast) throws IOException {
        byte[] address = new byte[6];
        String clean = mac.replace(":", "").replace("-", "").replace(".", "");
        if (clean.length() != 12) throw new IOException("MAC no valida");
        for (int i = 0; i < 6; i++) {
            address[i] = (byte) Integer.parseInt(clean.substring(i * 2, i * 2 + 2), 16);
        }
        byte[] packet = new byte[102];
        for (int i = 0; i < 6; i++) packet[i] = (byte) 0xFF;
        for (int i = 1; i <= 16; i++) {
            System.arraycopy(address, 0, packet, i * 6, 6);
        }
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            InetAddress target = InetAddress.getByName(broadcast);
            socket.send(new DatagramPacket(packet, packet.length, target, 9));
            socket.send(new DatagramPacket(packet, packet.length, target, 7));
        }
    }

    /** Un salto del recorrido de ida y vuelta, con el nombre y los tiempos. */
    static class Hop {
        int ttl;
        String ip = "*";
        String name = "";
        double ms = -1;
        boolean answered;

        String label() {
            if (!answered) return ttl + "  *  sin respuesta";
            String extra = name.isEmpty() ? "" : "  " + name;
            return ttl + "  " + ip + extra + String.format(java.util.Locale.getDefault(),
                    "  %.1f ms", ms);
        }
    }

    /** Compara la lista de saltos con el intento anterior para marcar lo que cambio. */
    static void compare(List<Hop> previous, List<Hop> current) {
        for (int i = 0; i < current.size() && i < previous.size(); i++) {
            Hop before = previous.get(i);
            Hop now = current.get(i);
            now.name = now.name.equals(before.name) ? "" : now.name;
            if (now.answered && before.answered && now.ip.equals(before.ip)) {
                now.ip = now.ip + String.format(java.util.Locale.getDefault(), "  (antes %.1f ms)", before.ms);
            }
        }
    }

    private static final Pattern TTL = Pattern.compile("ttl=(\\d+)");
    private static final Pattern TIME = Pattern.compile("time[=<]([0-9.]+)");

    /** Recorre la ruta hasta el destino subiendo el TTL. Avisa por el callback. */
    interface HopListener {
        void onHop(Hop hop, int limit);
    }

    static List<Hop> traceroute(String destination, int limit, HopListener listener) {
        List<Hop> hops = new ArrayList<>();
        String lastIp = "";
        for (int ttl = 1; ttl <= limit; ttl++) {
            Hop hop = new Hop();
            hop.ttl = ttl;
            try {
                Process process = new ProcessBuilder("/system/bin/ping", "-n", "-c", "1",
                        "-W", "1", "-t", String.valueOf(ttl), destination)
                        .redirectErrorStream(true).start();
                byte[] out = readAll(process.getInputStream());
                String text = new String(out, java.nio.charset.StandardCharsets.UTF_8);
                Matcher ip = Pattern.compile("From ([0-9.]+)").matcher(text);
                if (ip.find()) {
                    hop.ip = ip.group(1);
                    hop.answered = true;
                } else {
                    Matcher reply = Pattern.compile("bytes from ([0-9.]+)").matcher(text);
                    if (reply.find()) {
                        hop.ip = reply.group(1);
                        hop.answered = true;
                    }
                }
                Matcher time = TIME.matcher(text);
                if (time.find()) {
                    hop.ms = Double.parseDouble(time.group(1));
                }
                Matcher stated = TTL.matcher(text);
                if (stated.find()) {
                    // El TTL que devuelve el destino sirve para contar saltos restantes.
                }
                process.waitFor();
            } catch (IOException | InterruptedException e) {
                hop.answered = false;
            }
            if (hop.answered && hop.ms >= 0) {
                try {
                    String name = InetAddress.getByName(hop.ip).getCanonicalHostName();
                    if (!name.equals(hop.ip)) hop.name = name;
                } catch (IOException ignored) {
                    // Sin nombre inverso disponible.
                }
            }
            hops.add(hop);
            if (listener != null) listener.onHop(hop, limit);
            if (hop.answered && hop.ip.equals(destination)) break;
            if (hop.answered && hop.ip.equals(lastIp)) {
                // Dos saltos seguidos iguales: el destino no contesta mas alla.
                break;
            }
            if (hop.answered) lastIp = hop.ip;
            if (hop.answered) continue;
            if (ttl >= limit) break;
        }
        return hops;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int read;
        while ((read = in.read(chunk)) > 0) buffer.write(chunk, 0, read);
        return buffer.toByteArray();
    }

    /** Resultado de una prueba de velocidad. */
    static class Speed {
        double downMbps = -1;
        double upMbps = -1;
        double latencyMs = -1;
        String server = "";
    }

    /** Prueba contra un servidor de la red local: subida byte a byte, sin tocar internet. */
    static void speedLan(String host, Speed result, Progress progress) {
        if (host == null || host.isEmpty()) {
            result.server = "sin servidor";
            return;
        }
        result.server = host;
        try {
            // Latencia: el tiempo de establecer la conexion, medida cinco veces.
            double best = -1;
            for (int i = 0; i < 5; i++) {
                long start = System.nanoTime();
                try (Socket socket = new Socket()) {
                    socket.connect(new InetSocketAddress(host, 80), 800);
                }
                double ms = (System.nanoTime() - start) / 1e6;
                if (best < 0 || ms < best) best = ms;
            }
            result.latencyMs = best;
        } catch (IOException e) {
            result.latencyMs = -1;
        }
        if (progress != null) progress.onProgress("Subida en curso...");
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, 80), 1500);
            socket.setSoTimeout(3000);
            OutputStream out = socket.getOutputStream();
            byte[] block = new byte[32 * 1024];
            long start = System.nanoTime();
            long total = 0;
            while (System.nanoTime() - start < 3_000_000_000L && total < 20L * 1024 * 1024) {
                out.write(block);
                total += block.length;
            }
            out.flush();
            double seconds = (System.nanoTime() - start) / 1e9;
            result.upMbps = total * 8 / seconds / 1e6;
        } catch (IOException e) {
            result.upMbps = -1;
        }
        if (progress != null) progress.onProgress("Bajada en curso...");
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, 80), 1500);
            socket.setSoTimeout(3000);
            InputStream in = socket.getInputStream();
            byte[] chunk = new byte[32 * 1024];
            long start = System.nanoTime();
            long total = 0;
            try {
                while (System.nanoTime() - start < 3_000_000_000L && total < 20L * 1024 * 1024) {
                    int read = in.read(chunk);
                    if (read <= 0) break;
                    total += read;
                }
            } catch (IOException ignored) {
                // Se agoto el tiempo o el servidor corto: vale lo medido.
            }
            if (total > 0) {
                double seconds = (System.nanoTime() - start) / 1e9;
                result.downMbps = total * 8 / seconds / 1e6;
            }
        } catch (IOException e) {
            result.downMbps = -1;
        }
    }

    /** Prueba contra un archivo publico, en un solo flujo. */
    static void speedInternet(String url, long bytes, Speed result, Progress progress) {
        result.server = url;
        try {
            long start = System.nanoTime();
            HttpURLConnection head = (HttpURLConnection) new URL(url).openConnection();
            head.setConnectTimeout(5000);
            head.setReadTimeout(5000);
            head.connect();
            result.latencyMs = (System.nanoTime() - start) / 1e6;
            head.disconnect();
        } catch (IOException e) {
            result.latencyMs = -1;
        }
        if (progress != null) progress.onProgress("Midiendo bajada...");
        try {
            HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(6000);
            connection.connect();
            try (InputStream in = connection.getInputStream()) {
                byte[] chunk = new byte[32 * 1024];
                long start = System.nanoTime();
                long total = 0;
                int read;
                while (total < bytes && (read = in.read(chunk)) > 0) {
                    total += read;
                    if (System.nanoTime() - start > 10_000_000_000L) break;
                }
                double seconds = (System.nanoTime() - start) / 1e9;
                if (total > 0 && seconds > 0) result.downMbps = total * 8 / seconds / 1e6;
            }
            connection.disconnect();
        } catch (IOException e) {
            result.downMbps = -1;
        }
    }

    /** Avisos de progreso de la prueba de velocidad. */
    interface Progress {
        void onProgress(String text);
    }
}
