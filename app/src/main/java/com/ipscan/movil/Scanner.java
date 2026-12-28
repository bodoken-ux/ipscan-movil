package com.ipscan.movil;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Escanea un rango IPv4 con ping, conexiones TCP, DNS inverso y NetBIOS. */
class Scanner {

    static class Host {
        final long ip;
        boolean alive;
        double ms = -1;
        String name = "";
        String mac = "";
        final List<Integer> ports = new ArrayList<>();

        Host(long ip) {
            this.ip = ip;
        }
    }

    /** Se llama desde hilos de trabajo, no desde el hilo de la interfaz. */
    interface Listener {
        void onHost(Host host, int done, int total);
    }

    private static final int THREADS = 64;
    private static final int TCP_TIMEOUT_MS = 500;
    private static final Pattern PING_TIME = Pattern.compile("time[=<]([0-9.]+)");

    private final ExecutorService pool = Executors.newFixedThreadPool(THREADS);
    private volatile boolean stopped = false;

    void start(long from, long to, final List<Integer> ports, final Listener listener) {
        final int total = (int) (to - from + 1);
        final AtomicInteger done = new AtomicInteger();
        for (long i = from; i <= to; i++) {
            final long ip = i;
            pool.execute(() -> {
                if (stopped) return;
                Host host = new Host(ip);
                try {
                    scan(host, ports);
                } catch (Exception ignored) {
                    // Un equipo que falla no debe detener el resto del escaneo.
                }
                if (!stopped) listener.onHost(host, done.incrementAndGet(), total);
            });
        }
        pool.shutdown();
    }

    void stop() {
        stopped = true;
        pool.shutdownNow();
    }

    private void scan(Host host, List<Integer> ports) throws IOException {
        String ip = format(host.ip);
        host.ms = ping(ip);
        host.alive = host.ms >= 0;
        for (int port : ports) {
            if (stopped) return;
            long start = System.nanoTime();
            boolean answered = false;
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(ip, port), TCP_TIMEOUT_MS);
                host.ports.add(port);
                answered = true;
            } catch (IOException e) {
                // "Conexión rechazada" significa que el equipo existe.
                answered = String.valueOf(e.getMessage()).contains("ECONNREFUSED");
            }
            if (answered) {
                host.alive = true;
                if (host.ms < 0) host.ms = (System.nanoTime() - start) / 1e6;
            }
        }
        if (!host.alive || stopped) return;
        netbios(host, ip);
        if (host.name.isEmpty()) {
            String dns = InetAddress.getByName(ip).getCanonicalHostName();
            if (!dns.equals(ip)) host.name = dns;
        }
    }

    private static double ping(String ip) {
        Process process = null;
        try {
            process = new ProcessBuilder("/system/bin/ping", "-n", "-c", "1", "-W", "1", ip)
                    .redirectErrorStream(true).start();
            double result = -1;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    Matcher m = PING_TIME.matcher(line);
                    if (m.find()) result = Double.parseDouble(m.group(1));
                }
            }
            return result;
        } catch (IOException | NumberFormatException e) {
            return -1;
        } finally {
            if (process != null) process.destroy();
        }
    }

    /** Consulta de estado NetBIOS: da nombre y MAC en equipos Windows y Samba. */
    private static void netbios(Host host, String ip) {
        byte[] query = new byte[50];
        query[0] = 0x12;
        query[1] = 0x34;
        query[5] = 1;
        query[12] = 0x20;
        query[13] = 'C';
        query[14] = 'K';
        for (int i = 15; i < 45; i++) query[i] = 'A';
        query[47] = 0x21;
        query[49] = 1;
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(500);
            socket.connect(InetAddress.getByName(ip), 137);
            socket.send(new DatagramPacket(query, query.length));
            byte[] b = new byte[1024];
            DatagramPacket reply = new DatagramPacket(b, b.length);
            socket.receive(reply);
            int length = reply.getLength();
            if (length < 57) return;
            int count = b[56] & 0xff;
            int macAt = 57 + count * 18;
            for (int i = 0; i < count && 57 + i * 18 + 18 <= length; i++) {
                int at = 57 + i * 18;
                boolean group = (b[at + 16] & 0x80) != 0;
                if (b[at + 15] == 0 && !group) {
                    host.name = new String(b, at, 15, StandardCharsets.ISO_8859_1).trim();
                    break;
                }
            }
            if (macAt + 6 <= length) {
                String mac = String.format(Locale.ROOT, "%02X:%02X:%02X:%02X:%02X:%02X",
                        b[macAt], b[macAt + 1], b[macAt + 2],
                        b[macAt + 3], b[macAt + 4], b[macAt + 5]);
                if (!mac.equals("00:00:00:00:00:00")) host.mac = mac;
            }
        } catch (IOException ignored) {
            // La mayoría de los equipos que no son Windows no responde.
        }
    }

    static String format(long ip) {
        return ((ip >> 24) & 255) + "." + ((ip >> 16) & 255) + "."
                + ((ip >> 8) & 255) + "." + (ip & 255);
    }

    /** Devuelve -1 si el texto no es una IPv4 válida. */
    static long parse(String text) {
        String[] parts = text.trim().split("\\.", -1);
        if (parts.length != 4) return -1;
        long ip = 0;
        for (String part : parts) {
            if (!part.matches("[0-9]{1,3}")) return -1;
            int n = Integer.parseInt(part);
            if (n > 255) return -1;
            ip = ip * 256 + n;
        }
        return ip;
    }
}
