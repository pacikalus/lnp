package com.pacikalus.lnp;

import android.util.Log;

import com.hierynomus.smbj.session.Session;
import com.rapid7.client.dcerpc.mssrvs.ServerService;
import com.rapid7.client.dcerpc.mssrvs.dto.NetShareInfo0;
import com.rapid7.client.dcerpc.transport.RPCTransport;
import com.rapid7.client.dcerpc.transport.SMBTransportFactories;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Lists the shares available on an SMB host. Tries real enumeration via the
 * SRVSVC DCE/RPC service (works on Samba guest and many NAS boxes); if that
 * is refused or unavailable, falls back to probing common share names.
 */
public final class SmbShares {

    private SmbShares() {}

    private static final String[] COMMON = {
            "Share", "share", "Public", "public", "Media", "media", "Movies",
            "movies", "Music", "music", "Video", "Videos", "Data", "data",
            "Files", "files", "Shared", "shared", "home", "homes", "nas",
            "storage", "Downloads", "downloads", "Backup", "backup"
    };

    public static final class Result {
        public final List<String> shares;
        public final boolean authRequired; // host refused anonymous access -> ask for login
        Result(List<String> shares, boolean authRequired) {
            this.shares = shares; this.authRequired = authRequired;
        }
    }

    /** Lists visible share names (hidden/admin shares ending in $ excluded). */
    public static Result list(String host) {
        Set<String> out = new LinkedHashSet<>();
        boolean auth = false;

        // 1) Real enumeration via SRVSVC.
        try {
            Session session = SmbConnect.sessionFor(host);
            RPCTransport transport = SMBTransportFactories.SRVSVC.getTransport(session);
            ServerService srv = new ServerService(transport);
            for (NetShareInfo0 info : srv.getShares0()) {
                String n = info.getNetName();
                if (n == null || n.isEmpty() || n.endsWith("$")) continue;
                out.add(n);
            }
            session.close();
        } catch (Throwable t) {
            Log.w("LNP-SMB", "SRVSVC share enum failed for " + host + ": " + t);
            if (looksLikeAuth(t)) auth = true;
            // The failed DCE/RPC call can leave the TCP connection half-open, so a
            // following probe would fail with "Broken pipe". Start the probe fresh.
            SmbConnect.resetConnection(host);
        }

        // 2) Fallback: probe common names if enumeration gave nothing.
        if (out.isEmpty()) {
            for (String name : COMMON) {
                try {
                    SmbConnect.share(host, name); // throws if the share isn't reachable
                    out.add(name);
                } catch (Throwable t) {
                    if (looksLikeAuth(t)) auth = true;
                }
            }
        }

        // If we actually found shares, auth clearly isn't blocking us.
        if (!out.isEmpty()) auth = false;
        return new Result(new ArrayList<>(out), auth);
    }

    /** Heuristic: does this error chain indicate the host needs a username/password? */
    private static boolean looksLikeAuth(Throwable t) {
        while (t != null) {
            String s = (t.getClass().getName() + " " + t.getMessage()).toUpperCase(Locale.US);
            if (s.contains("LOGON_FAILURE") || s.contains("ACCESS_DENIED")
                    || s.contains("ACCOUNT") || s.contains("PASSWORD")
                    || s.contains("AUTHENTIC") || s.contains("CREDENTIAL")
                    || s.contains("NOT_SUPPORTED_ANONYMOUS")) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }
}
