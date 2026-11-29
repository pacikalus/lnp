package com.mike.folderplay;

import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.BaseDataSource;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DataSpec;

import com.hierynomus.msdtyp.AccessMask;
import com.hierynomus.mssmb2.SMB2CreateDisposition;
import com.hierynomus.mssmb2.SMB2ShareAccess;
import com.hierynomus.smbj.share.DiskShare;
import com.hierynomus.smbj.share.File;

import java.io.IOException;
import java.util.EnumSet;
import java.util.List;

/**
 * Streams a file from an SMB share for ExoPlayer, with random access (seek) via
 * smbj positioned reads. Uses the shared, persistent connection from
 * {@link SmbConnect}; open()/close() only open/close the individual file handle,
 * so seeks and rebuffers no longer pay for an SMB handshake.
 */
@UnstableApi
public final class SmbDataSource extends BaseDataSource {

    public static final class Factory implements DataSource.Factory {
        @Override public DataSource createDataSource() {
            return new SmbDataSource();
        }
    }

    private static final int CHUNK = 1024 * 1024; // read-ahead chunk pulled from SMB per round-trip

    private String host;
    private String shareName;
    private File file;

    private Uri uri;
    private long position;    // next file offset to fetch from SMB
    private long endOffset;   // file offset just past the requested region
    private final byte[] chunk = new byte[CHUNK];
    private int chunkPos;
    private int chunkLen;
    private boolean opened;

    public SmbDataSource() {
        super(/* isNetwork= */ true);
    }

    @Override
    public long open(DataSpec dataSpec) throws IOException {
        this.uri = dataSpec.uri;
        transferInitializing(dataSpec);

        host = uri.getHost();
        List<String> segments = uri.getPathSegments();
        if (host == null || segments.isEmpty()) {
            throw new IOException("Bad smb uri: " + uri);
        }
        shareName = segments.get(0);
        StringBuilder path = new StringBuilder();
        for (int i = 1; i < segments.size(); i++) {
            if (i > 1) path.append('\\');
            path.append(segments.get(i));
        }

        try {
            DiskShare share = SmbConnect.share(host, shareName);
            file = share.openFile(
                    path.toString(),
                    EnumSet.of(AccessMask.GENERIC_READ),
                    null,
                    SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN,
                    null);

            long length = file.getFileInformation().getStandardInformation().getEndOfFile();
            position = dataSpec.position;
            long bytesRemaining = dataSpec.length == C.LENGTH_UNSET
                    ? length - position
                    : dataSpec.length;
            if (bytesRemaining < 0) {
                throw new IOException("Negative length for " + uri);
            }
            endOffset = position + bytesRemaining;
            chunkPos = 0;
            chunkLen = 0;
        } catch (IOException e) {
            SmbConnect.invalidate(host, shareName);
            closeFile();
            throw e;
        } catch (Exception e) {
            SmbConnect.invalidate(host, shareName);
            closeFile();
            throw new IOException("SMB open failed for " + uri, e);
        }

        opened = true;
        transferStarted(dataSpec);
        return endOffset - position;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (length == 0) return 0;

        // Refill the read-ahead chunk with one large SMB read when it runs dry.
        if (chunkPos >= chunkLen) {
            if (position >= endOffset) return C.RESULT_END_OF_INPUT;
            int want = (int) Math.min(chunk.length, endOffset - position);
            int n;
            try {
                n = file.read(chunk, position, 0, want);
            } catch (Exception e) {
                SmbConnect.invalidate(host, shareName);
                throw new IOException("SMB read failed for " + uri, e);
            }
            if (n == -1) return C.RESULT_END_OF_INPUT;
            chunkPos = 0;
            chunkLen = n;
            position += n;
        }

        int toCopy = Math.min(length, chunkLen - chunkPos);
        System.arraycopy(chunk, chunkPos, buffer, offset, toCopy);
        chunkPos += toCopy;
        bytesTransferred(toCopy);
        return toCopy;
    }

    @Override
    public Uri getUri() {
        return uri;
    }

    @Override
    public void close() {
        boolean wasOpened = opened;
        opened = false;
        closeFile();
        if (wasOpened) {
            transferEnded();
        }
    }

    /** Closes only this file handle; the shared share/session stays alive for reuse. */
    private void closeFile() {
        try { if (file != null) file.close(); } catch (Exception ignored) { }
        file = null;
    }
}
