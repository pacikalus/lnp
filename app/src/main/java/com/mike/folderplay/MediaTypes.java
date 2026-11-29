package com.mike.folderplay;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Shared audio/video detection used by both the local and SMB scanners. */
public final class MediaTypes {

    private MediaTypes() {}

    public static final Set<String> VIDEO_EXT = new HashSet<>(Arrays.asList(
            "mp4", "mkv", "avi", "mov", "m4v", "webm", "flv", "wmv", "mpg", "mpeg",
            "ts", "m2ts", "3gp", "ogv", "vob", "divx"));

    public static final Set<String> AUDIO_EXT = new HashSet<>(Arrays.asList(
            "mp3", "flac", "aac", "m4a", "ogg", "oga", "opus", "wav", "wma",
            "alac", "aiff", "ape", "mka", "ac3"));

    /** Hidden by Unix convention (dotfile). SMB hidden attribute is checked separately. */
    public static boolean isHiddenName(String name) {
        return name == null || name.startsWith(".");
    }

    /** @return null if not media, TRUE for video, FALSE for audio. mime may be null. */
    public static Boolean kind(String mime, String name) {
        if (mime != null) {
            if (mime.startsWith("video/")) return Boolean.TRUE;
            if (mime.startsWith("audio/")) return Boolean.FALSE;
        }
        return kindByName(name);
    }

    public static Boolean kindByName(String name) {
        if (name == null) return null;
        String lower = name.toLowerCase(Locale.US);
        int dot = lower.lastIndexOf('.');
        if (dot < 0) return null;
        String ext = lower.substring(dot + 1);
        if (VIDEO_EXT.contains(ext)) return Boolean.TRUE;
        if (AUDIO_EXT.contains(ext)) return Boolean.FALSE;
        return null;
    }
}
