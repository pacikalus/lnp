package com.pacikalus.lnp;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds the current playlist in memory so it can be handed from the browse
 * screen to the player without stuffing thousands of content:// URIs through
 * an Intent (which would risk TransactionTooLargeException).
 */
public final class PlaylistHolder {
    public static List<MediaEntry> items = new ArrayList<>();
    public static String title = "Local Network Play";
    // SMB credentials for the current source (used by the in-app VLC fallback).
    public static String smbUser = "", smbPass = "", smbDomain = "";

    private PlaylistHolder() {}

    public static void set(String title, List<MediaEntry> items) {
        PlaylistHolder.title = title;
        PlaylistHolder.items = items;
    }
}
