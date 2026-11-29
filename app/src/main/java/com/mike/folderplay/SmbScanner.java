package com.mike.folderplay;

import android.net.Uri;
import android.util.Log;

import com.hierynomus.msfscc.FileAttributes;
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation;
import com.hierynomus.smbj.share.DiskShare;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;

/**
 * Recursively lists an SMB (CIFS) share and collects every audio/video file,
 * addressing each as an smb://host/share/path URI that {@link SmbDataSource}
 * can open for playback. Connects as guest/anonymous, SMB2/3.
 */
public final class SmbScanner {

    private SmbScanner() {}

    public static final class Result {
        public final List<MediaEntry> items;
        public final String error; // null on success
        Result(List<MediaEntry> items, String error) { this.items = items; this.error = error; }
    }

    public static final class ListResult {
        public final List<DirEntry> entries; // folders first, then files
        public final String error;
        ListResult(List<DirEntry> entries, String error) { this.entries = entries; this.error = error; }
    }

    /** Lists one directory level of the share (subfolders + playable files), non-recursively. */
    public static ListResult list(String host, String shareName, String dirPath) {
        List<DirEntry> dirs = new ArrayList<>();
        List<DirEntry> files = new ArrayList<>();
        String path = dirPath == null ? "" : dirPath.replace('/', '\\');
        try {
            DiskShare share = SmbConnect.share(host, shareName);

            for (FileIdBothDirectoryInformation info : share.list(path)) {
                String nm = info.getFileName();
                if (nm == null || nm.equals(".") || nm.equals("..")) continue;
                long attr = info.getFileAttributes();
                if (isHidden(nm, attr)) continue;
                boolean isDir = (attr & FileAttributes.FILE_ATTRIBUTE_DIRECTORY.getValue()) != 0;
                String child = path.isEmpty() ? nm : path + "\\" + nm;
                if (isDir) {
                    dirs.add(DirEntry.dirSmb(nm, child));
                } else {
                    Boolean video = MediaTypes.kindByName(nm);
                    if (video != null) {
                        Uri uri = buildUri(host, shareName, child);
                        String folder = path.isEmpty() ? "/" : path.replace('\\', '/');
                        files.add(DirEntry.file(new MediaEntry(uri, nm, folder, video)));
                    }
                }
            }
        } catch (Exception e) {
            SmbConnect.invalidate(host, shareName);
            Log.e("FolderPlaySMB", "list failed for \\\\" + host + "\\" + shareName + "\\" + path, e);
            String msg = e.getMessage();
            return new ListResult(dirs, "Could not reach \\\\" + host + "\\" + shareName
                    + (msg != null ? "  (" + msg + ")" : ""));
        }
        sortByName(dirs);
        sortByName(files);
        dirs.addAll(files);
        return new ListResult(dirs, null);
    }

    public static Result scan(String host, String shareName, String startPath,
                              MediaScanner.Progress progress) {
        List<MediaEntry> out = new ArrayList<>();
        try {
            DiskShare share = SmbConnect.share(host, shareName);

            Deque<String> stack = new ArrayDeque<>();
            stack.push(startPath == null ? "" : startPath.replace('/', '\\'));

            while (!stack.isEmpty()) {
                if (progress != null && progress.isCancelled()) break;
                String dir = stack.pop();
                List<FileIdBothDirectoryInformation> entries;
                try {
                    entries = share.list(dir);
                } catch (Exception e) {
                    continue; // unreadable folder, keep going
                }
                for (FileIdBothDirectoryInformation info : entries) {
                    if (progress != null && progress.isCancelled()) break;
                    String nm = info.getFileName();
                    if (nm == null || nm.equals(".") || nm.equals("..")) continue;

                    long attr = info.getFileAttributes();
                    if (isHidden(nm, attr)) continue;
                    boolean isDir = (attr & FileAttributes.FILE_ATTRIBUTE_DIRECTORY.getValue()) != 0;
                    String child = dir.isEmpty() ? nm : dir + "\\" + nm;

                    if (isDir) {
                        stack.push(child);
                    } else {
                        Boolean video = MediaTypes.kindByName(nm);
                        if (video != null) {
                            Uri uri = buildUri(host, shareName, child);
                            String folder = dir.isEmpty() ? "/" : dir.replace('\\', '/');
                            out.add(new MediaEntry(uri, nm, folder, video));
                            if (progress != null) progress.onCount(out.size());
                        }
                    }
                }
            }

        } catch (Exception e) {
            SmbConnect.invalidate(host, shareName);
            Log.e("FolderPlaySMB", "scan failed for \\\\" + host + "\\" + shareName, e);
            String msg = e.getMessage();
            return new Result(out, "Could not reach \\\\" + host + "\\" + shareName
                    + (msg != null ? "  (" + msg + ")" : ""));
        }

        sort(out);
        return new Result(out, null);
    }

    /** Builds smb://host/share/seg/seg from a backslash-separated share-relative path. */
    public static Uri buildUri(String host, String share, String backslashPath) {
        Uri.Builder b = new Uri.Builder().scheme("smb").authority(host).appendPath(share);
        if (backslashPath != null) {
            for (String seg : backslashPath.split("\\\\")) {
                if (!seg.isEmpty()) b.appendPath(seg);
            }
        }
        return b.build();
    }

    private static void sort(List<MediaEntry> list) {
        Collections.sort(list, new Comparator<MediaEntry>() {
            @Override public int compare(MediaEntry a, MediaEntry b) {
                int f = a.folder.compareToIgnoreCase(b.folder);
                if (f != 0) return f;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
    }

    private static boolean isHidden(String name, long attr) {
        return MediaTypes.isHiddenName(name)
                || (attr & FileAttributes.FILE_ATTRIBUTE_HIDDEN.getValue()) != 0;
    }

    private static void sortByName(List<DirEntry> list) {
        Collections.sort(list, new Comparator<DirEntry>() {
            @Override public int compare(DirEntry a, DirEntry b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
    }
}
