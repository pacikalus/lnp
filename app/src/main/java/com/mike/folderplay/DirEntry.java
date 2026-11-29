package com.mike.folderplay;

/** One row in the folder browser: a subfolder to enter/play, or a playable file. */
public class DirEntry {
    public final String name;
    public final boolean isDir;

    // dir navigation keys (one applies depending on source)
    public final String localDocId; // local SAF directory document id
    public final String smbPath;    // smb directory path, backslash-separated, "" = share root

    // file
    public final MediaEntry file;   // non-null when !isDir

    private DirEntry(String name, boolean isDir, String localDocId, String smbPath, MediaEntry file) {
        this.name = name;
        this.isDir = isDir;
        this.localDocId = localDocId;
        this.smbPath = smbPath;
        this.file = file;
    }

    public static DirEntry dirLocal(String name, String docId) {
        return new DirEntry(name, true, docId, null, null);
    }

    public static DirEntry dirSmb(String name, String path) {
        return new DirEntry(name, true, null, path, null);
    }

    public static DirEntry file(MediaEntry e) {
        return new DirEntry(e.name, false, null, null, e);
    }
}
