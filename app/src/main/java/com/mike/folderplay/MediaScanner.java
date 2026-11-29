package com.mike.folderplay;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Recursively walks a Storage Access Framework tree (ACTION_OPEN_DOCUMENT_TREE)
 * and collects every audio/video file into a flat, sorted playlist.
 *
 * Uses DocumentsContract queries (one query per directory, batched projection)
 * rather than DocumentFile.listFiles(), which issues a query per child and is
 * far too slow for large movie folders.
 */
public final class MediaScanner {

    private static final String DIR_MIME = DocumentsContract.Document.MIME_TYPE_DIR;

    private MediaScanner() {}

    /** A directory still to be visited, with its folder path for display. */
    private static final class Dir {
        final String docId;
        final String path;
        Dir(String docId, String path) { this.docId = docId; this.path = path; }
    }

    public interface Progress {
        /** Called from the scan thread as files are found. */
        void onCount(int found);
        boolean isCancelled();
    }

    public static List<MediaEntry> scanTree(ContentResolver cr, Uri treeUri, Progress progress) {
        return scanFrom(cr, treeUri, DocumentsContract.getTreeDocumentId(treeUri), "", progress);
    }

    /** Lists one directory level (subfolders + playable files), non-recursively. */
    public static List<DirEntry> listDir(ContentResolver cr, Uri treeUri, String dirDocId) {
        List<DirEntry> dirs = new ArrayList<>();
        List<DirEntry> files = new ArrayList<>();
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId);
        final String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
        };
        Cursor c = null;
        try {
            c = cr.query(childrenUri, projection, null, null, null);
            if (c != null) {
                while (c.moveToNext()) {
                    String docId = c.getString(0);
                    String name = c.getString(1);
                    String mime = c.getString(2);
                    if (name == null) name = "";
                    if (MediaTypes.isHiddenName(name)) continue;
                    if (DIR_MIME.equals(mime)) {
                        dirs.add(DirEntry.dirLocal(name, docId));
                    } else {
                        Boolean video = MediaTypes.kind(mime, name);
                        if (video != null) {
                            Uri fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                            files.add(DirEntry.file(new MediaEntry(fileUri, name, "/", video)));
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
        sortDirs(dirs);
        sortDirs(files);
        dirs.addAll(files); // folders first, then files
        return dirs;
    }

    /** Recursively scans from a given directory document id. */
    public static List<MediaEntry> scanFrom(ContentResolver cr, Uri treeUri,
                                            String startDocId, String startLabel, Progress progress) {
        List<MediaEntry> out = new ArrayList<>();

        Deque<Dir> stack = new ArrayDeque<>();
        stack.push(new Dir(startDocId, startLabel == null ? "" : startLabel));

        final String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
        };

        while (!stack.isEmpty()) {
            if (progress != null && progress.isCancelled()) return out;
            Dir dir = stack.pop();
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dir.docId);

            Cursor c = null;
            try {
                c = cr.query(childrenUri, projection, null, null, null);
                if (c == null) continue;
                while (c.moveToNext()) {
                    if (progress != null && progress.isCancelled()) { return out; }
                    String docId = c.getString(0);
                    String name = c.getString(1);
                    String mime = c.getString(2);
                    if (name == null) name = "";
                    if (MediaTypes.isHiddenName(name)) continue;

                    if (DIR_MIME.equals(mime)) {
                        String childPath = dir.path.isEmpty() ? name : dir.path + "/" + name;
                        stack.push(new Dir(docId, childPath));
                    } else {
                        Boolean video = MediaTypes.kind(mime, name); // null, TRUE=video, FALSE=audio
                        if (video != null) {
                            Uri fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                            out.add(new MediaEntry(fileUri, name,
                                    dir.path.isEmpty() ? "/" : dir.path, video));
                            if (progress != null) progress.onCount(out.size());
                        }
                    }
                }
            } catch (Exception e) {
                // Skip unreadable folders, keep going.
            } finally {
                if (c != null) c.close();
            }
        }

        sort(out);
        return out;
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

    private static void sortDirs(List<DirEntry> list) {
        Collections.sort(list, new Comparator<DirEntry>() {
            @Override public int compare(DirEntry a, DirEntry b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
    }
}
