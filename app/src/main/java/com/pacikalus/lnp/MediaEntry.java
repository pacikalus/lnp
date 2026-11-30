package com.pacikalus.lnp;

import android.net.Uri;

import org.json.JSONException;
import org.json.JSONObject;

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

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("uri", uri.toString());
        o.put("name", name);
        o.put("folder", folder);
        o.put("video", isVideo);
        return o;
    }

    public static MediaEntry fromJson(JSONObject o) {
        return new MediaEntry(
                Uri.parse(o.optString("uri")),
                o.optString("name"),
                o.optString("folder", "/"),
                o.optBoolean("video", true));
    }
}
