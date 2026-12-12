package com.pacikalus.lnp;

import android.media.MediaDataSource;
import android.net.Uri;

import com.hierynomus.msdtyp.AccessMask;
import com.hierynomus.mssmb2.SMB2CreateDisposition;
import com.hierynomus.mssmb2.SMB2ShareAccess;
import com.hierynomus.smbj.share.DiskShare;
import com.hierynomus.smbj.share.File;

import java.io.IOException;
import java.util.EnumSet;
import java.util.List;

/**
 * Random-access reader over an smb://host/share/path file for
 * {@link android.media.MediaMetadataRetriever}, so the player can pull a song's
 * title/artist/embedded cover art from a network share. Uses the shared
 * persistent connection from {@link SmbConnect}. Playback itself is done by
 * libVLC, which speaks smb:// natively.
 */
public final class SmbMediaDataSource extends MediaDataSource {

    private final File file;
    private final long size;

    public SmbMediaDataSource(Uri uri) throws IOException {
        String host = uri.getHost();
        List<String> segs = uri.getPathSegments();
        if (host == null || segs.isEmpty()) throw new IOException("Bad smb uri: " + uri);
        StringBuilder path = new StringBuilder();
        for (int i = 1; i < segs.size(); i++) {
            if (i > 1) path.append('\\');
            path.append(segs.get(i));
        }
        try {
            DiskShare share = SmbConnect.share(host, segs.get(0));
            file = share.openFile(path.toString(),
                    EnumSet.of(AccessMask.GENERIC_READ), null,
                    SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null);
            size = file.getFileInformation().getStandardInformation().getEndOfFile();
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("SMB open failed for " + uri, e);
        }
    }

    @Override
    public int readAt(long position, byte[] buffer, int offset, int size) throws IOException {
        if (position >= this.size) return -1;
        try {
            return file.read(buffer, position, offset, size);
        } catch (Exception e) {
            throw new IOException("SMB read failed", e);
        }
    }

    @Override public long getSize() { return size; }

    @Override public void close() {
        try { file.close(); } catch (Exception ignored) { }
    }
}
