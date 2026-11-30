package com.pacikalus.lnp;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** A saved home-screen entry: a local folder, an SMB share, or a saved playlist. */
public class Favorite {
    public static final String TYPE_LOCAL = "local";
    public static final String TYPE_SMB = "smb";
    public static final String TYPE_PLAYLIST = "playlist";

    public String id;
    public String type;
    public String label;

    // local
    public String treeUri;

    // smb
    public String host;
    public String share;
    public String path; // subfolder within the share, "" = whole share
    public String username = ""; // empty = guest / anonymous
    public String password = "";
    public String domain = "";

    // playlist
    public List<MediaEntry> items; // the saved tracks (null unless TYPE_PLAYLIST)

    public static Favorite local(String id, String label, String treeUri) {
        Favorite f = new Favorite();
        f.id = id; f.type = TYPE_LOCAL; f.label = label; f.treeUri = treeUri;
        return f;
    }

    public static Favorite smb(String id, String label, String host, String share, String path) {
        return smb(id, label, host, share, path, "", "", "");
    }

    public static Favorite smb(String id, String label, String host, String share, String path,
                               String username, String password, String domain) {
        Favorite f = new Favorite();
        f.id = id; f.type = TYPE_SMB; f.label = label;
        f.host = host; f.share = share; f.path = path == null ? "" : path;
        f.username = username == null ? "" : username;
        f.password = password == null ? "" : password;
        f.domain = domain == null ? "" : domain;
        return f;
    }

    /** A saved playlist of media items (credentials used to play SMB items). */
    public static Favorite playlist(String id, String label, List<MediaEntry> items,
                                    String username, String password, String domain) {
        Favorite f = new Favorite();
        f.id = id; f.type = TYPE_PLAYLIST; f.label = label;
        f.items = items;
        f.username = username == null ? "" : username;
        f.password = password == null ? "" : password;
        f.domain = domain == null ? "" : domain;
        return f;
    }

    public boolean isSmb() { return TYPE_SMB.equals(type); }
    public boolean isPlaylist() { return TYPE_PLAYLIST.equals(type); }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("type", type);
        o.put("label", label);
        o.put("treeUri", treeUri == null ? "" : treeUri);
        o.put("host", host == null ? "" : host);
        o.put("share", share == null ? "" : share);
        o.put("path", path == null ? "" : path);
        o.put("username", username == null ? "" : username);
        o.put("password", password == null ? "" : password);
        o.put("domain", domain == null ? "" : domain);
        if (items != null) {
            JSONArray arr = new JSONArray();
            for (MediaEntry e : items) arr.put(e.toJson());
            o.put("items", arr);
        }
        return o;
    }

    public static Favorite fromJson(JSONObject o) {
        Favorite f = new Favorite();
        f.id = o.optString("id");
        f.type = o.optString("type", TYPE_LOCAL);
        f.label = o.optString("label");
        f.treeUri = o.optString("treeUri", "");
        f.host = o.optString("host", "");
        f.share = o.optString("share", "");
        f.path = o.optString("path", "");
        f.username = o.optString("username", "");
        f.password = o.optString("password", "");
        f.domain = o.optString("domain", "");
        JSONArray arr = o.optJSONArray("items");
        if (arr != null) {
            f.items = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject io = arr.optJSONObject(i);
                if (io != null) f.items.add(MediaEntry.fromJson(io));
            }
        }
        return f;
    }
}
