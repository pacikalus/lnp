package com.pacikalus.lnp;

import com.hierynomus.mssmb2.SMB2Dialect;
import com.hierynomus.smbj.SMBClient;
import com.hierynomus.smbj.SmbConfig;
import com.hierynomus.smbj.auth.AuthenticationContext;
import com.hierynomus.smbj.connection.Connection;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.share.DiskShare;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Shared SMB connection manager. Keeps ONE persistent client/connection/session/
 * share per host+share for the whole process, reused by the scanner, the folder
 * lister and the player's data source. This is what fixes playback buffering:
 * without it, every ExoPlayer open()/seek/rebuffer did a full SMB handshake.
 *
 * On Android, negotiating SMB3 with an anonymous session makes smbj try to derive
 * signing/encryption keys from a null session key ("SecretKey.getEncoded() on a
 * null object reference"), so we pin SMB 2.1 and disable signing/encryption.
 */
public final class SmbConnect {

    private SmbConnect() {}

    private static SMBClient client;
    private static final Map<String, DiskShare> SHARES = new HashMap<>();
    private static final Map<String, AuthenticationContext> CREDS = new HashMap<>();

    /** Register credentials for a host (empty username = guest/anonymous). */
    public static synchronized void register(String host, String username,
                                             String password, String domain) {
        if (host == null) return;
        if (username == null || username.isEmpty()) {
            CREDS.remove(host);
        } else {
            CREDS.put(host, new AuthenticationContext(
                    username,
                    (password == null ? "" : password).toCharArray(),
                    (domain == null || domain.isEmpty()) ? null : domain));
        }
        // Force reconnect of any cached shares on this host with the new identity.
        SHARES.keySet().removeIf(k -> k.startsWith(host + "|"));
    }

    private static AuthenticationContext authFor(String host) {
        AuthenticationContext ac = CREDS.get(host);
        return ac != null ? ac : auth();
    }

    private static SmbConfig config() {
        return SmbConfig.builder()
                .withDialects(SMB2Dialect.SMB_2_1, SMB2Dialect.SMB_2_0_2)
                .withSigningRequired(false)
                .withEncryptData(false)
                .withDfsEnabled(false)
                .withReadBufferSize(1024 * 1024)   // larger SMB reads = fewer round-trips
                .withReadTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
                .build();
    }

    private static AuthenticationContext auth() {
        return AuthenticationContext.anonymous();
    }

    /** Returns a connected DiskShare, reusing the cached one when still alive. */
    public static synchronized DiskShare share(String host, String shareName) throws IOException {
        String key = host + "|" + shareName;
        DiskShare cached = SHARES.get(key);
        if (cached != null && cached.isConnected()) {
            return cached;
        }
        try {
            return openShare(host, shareName, key);
        } catch (Exception first) {
            // The cached TCP connection may be half-open: smbj still thinks it's
            // alive, but the next write fails ("Broken pipe"). This happens after
            // a failed anonymous SRVSVC enumeration, which the server drops the
            // socket on. Evict the dead connection and retry once, fresh.
            resetConnection(host);
            try {
                return openShare(host, shareName, key);
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException(e);
            }
        }
    }

    private static DiskShare openShare(String host, String shareName, String key) throws IOException {
        if (client == null) {
            client = new SMBClient(config());
        }
        Connection conn = client.connect(host);
        Session session = conn.authenticate(authFor(host));
        DiskShare ds = (DiskShare) session.connectShare(shareName);
        SHARES.put(key, ds);
        return ds;
    }

    /** Drops the cached share so the next call reconnects (used after an I/O error). */
    public static synchronized void invalidate(String host, String shareName) {
        SHARES.remove(host + "|" + shareName);
    }

    /** Force-closes the TCP connection to a host and drops its cached shares, so the
     *  next connect starts from a clean handshake. Used after a broken pipe or a
     *  failed share enumeration that may have poisoned the socket. */
    public static synchronized void resetConnection(String host) {
        SHARES.keySet().removeIf(k -> k.startsWith(host + "|"));
        if (client == null) return;
        try {
            Connection c = client.connect(host); // returns the cached (possibly dead) one
            c.close();                           // close() evicts it from the client cache
        } catch (Exception ignore) {
            // nothing cached, or it was already gone
        }
    }

    /** A fresh authenticated session to a host (TCP connection is reused by the client).
     *  Used for share enumeration (DCE/RPC over IPC$). Caller closes the session. */
    public static synchronized Session sessionFor(String host) throws IOException {
        if (client == null) {
            client = new SMBClient(config());
        }
        Connection conn = client.connect(host);
        return conn.authenticate(authFor(host));
    }
}
