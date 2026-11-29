package com.mike.folderplay;

import android.net.Uri;

/** One playable file found during a folder scan. */
public class MediaEntry {
    public final Uri uri;
    public final String name;    // display name, e.g. "episode01.mkv"
    public final String folder;  // relative folder path for the subtitle line
    public final boolean isVideo; // true = video, false = audio

    public MediaEntry(Uri uri, String name, String folder, boolean isVideo) {
        this.uri = uri;
        this.name = name;
        this.folder = folder;
        this.isVideo = isVideo;
    }
}
