package com.pacikalus.lnp;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Persists the home-screen favorites in SharedPreferences as a JSON array. */
public final class FavoritesStore {

    private static final String PREFS = "folderplay_favorites";
    private static final String KEY = "list";

    private final SharedPreferences prefs;

    public FavoritesStore(Context ctx) {
        prefs = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String newId() {
        return UUID.randomUUID().toString();
    }

    public List<Favorite> getAll() {
        List<Favorite> out = new ArrayList<>();
        String raw = prefs.getString(KEY, null);
        if (raw != null) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    out.add(Favorite.fromJson(arr.getJSONObject(i)));
                }
            } catch (Exception ignored) { }
        }
        return out;
    }

    public void saveAll(List<Favorite> list) {
        JSONArray arr = new JSONArray();
        try {
            for (Favorite f : list) arr.put(f.toJson());
        } catch (Exception ignored) { }
        prefs.edit().putString(KEY, arr.toString()).apply();
    }

    public void add(Favorite f) {
        List<Favorite> list = getAll();
        list.add(f);
        saveAll(list);
    }

    public void update(Favorite f) {
        List<Favorite> list = getAll();
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(f.id)) { list.set(i, f); saveAll(list); return; }
        }
    }

    public Favorite get(String id) {
        for (Favorite f : getAll()) if (f.id.equals(id)) return f;
        return null;
    }

    public void remove(String id) {
        List<Favorite> list = getAll();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).id.equals(id)) list.remove(i);
        }
        saveAll(list);
    }

    public boolean hasLocal(String treeUri) {
        for (Favorite f : getAll()) {
            if (Favorite.TYPE_LOCAL.equals(f.type) && treeUri.equals(f.treeUri)) return true;
        }
        return false;
    }

}
