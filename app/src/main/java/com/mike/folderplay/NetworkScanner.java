package com.mike.folderplay;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Scans the local /24 subnet for hosts with the SMB port (445) open. */
public final class NetworkScanner {

    private NetworkScanner() {}

    public static final class Host {
        public final String ip;
        public String name; // reverse-resolved, may stay null
        Host(String ip) { this.ip = ip; }
        public String display() { return name != null ? name + "  (" + ip + ")" : ip; }
    }

    public interface Progress {
        void onProgress(int done, int total);
        boolean isCancelled();
    }

    public static List<Host> scan(Progress progress) {
        final List<Host> found = Collections.synchronizedList(new ArrayList<Host>());
        String local = localIpv4();
        if (local == null) return found;

        final String prefix = local.substring(0, local.lastIndexOf('.') + 1);
        final AtomicInteger done = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(48);

        for (int i = 1; i <= 254; i++) {
            final String ip = prefix + i;
            pool.submit(new Runnable() {
                @Override public void run() {
                    if (progress == null || !progress.isCancelled()) {
                        if (isOpen(ip, 445, 300)) {
                            found.add(new Host(ip));
                        }
                    }
                    if (progress != null) progress.onProgress(done.incrementAndGet(), 254);
                }
            });
        }
        pool.shutdown();
        try { pool.awaitTermination(40, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}

        // Resolve names for the few hosts we found.
        for (Host h : found) {
            try {
                String n = InetAddress.getByName(h.ip).getCanonicalHostName();
                if (n != null && !n.equals(h.ip)) h.name = n;
            } catch (Exception ignored) {}
        }

        Collections.sort(found, new Comparator<Host>() {
            @Override public int compare(Host a, Host b) {
                return lastOctet(a.ip) - lastOctet(b.ip);
            }
        });
        return found;
    }

    private static int lastOctet(String ip) {
        try { return Integer.parseInt(ip.substring(ip.lastIndexOf('.') + 1)); }
        catch (Exception e) { return 0; }
    }

    private static boolean isOpen(String ip, int port, int timeoutMs) {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(ip, port), timeoutMs);
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            try { s.close(); } catch (Exception ignored) {}
        }
    }

    /** First site-local IPv4 of an up, non-loopback interface. */
    public static String localIpv4() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (ni.isLoopback() || !ni.isUp()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }
}
