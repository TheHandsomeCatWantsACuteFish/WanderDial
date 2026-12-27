package org.airdial.radio;

import android.database.Cursor;

import org.json.*;

import java.net.URI;
import java.util.*;

final class Station {
    final String name, code, area, genre;
    final JSONArray sources;
    // Only present for entries resolved from the active catalog. Never serialize
    // the search index into preferences or a personal backup.
    private final String keywords;

    Station(String name, String code, String area, String genre, JSONArray sources) {
        this(name, code, area, genre, sources, "");
    }

    private Station(String name, String code, String area, String genre, JSONArray sources, String keywords) {
        this.name = name;
        this.code = code;
        this.area = area;
        this.genre = genre;
        this.sources = sources;
        this.keywords = keywords;
    }

    static Station from(Cursor cursor) throws JSONException {
        return new Station(
                cursor.getString(0),
                cursor.getString(1),
                cursor.getString(2),
                cursor.getString(3),
                new JSONArray(cursor.getString(4)), cursor.getString(5));
    }

    static Station from(JSONArray row) throws JSONException {
        return new Station(
                row.getString(0),
                row.getString(1),
                row.getString(2),
                row.getString(3),
                row.getJSONArray(4));
    }

    static Station custom(String title, String address) {
        try {
            URI uri = URI.create(address.trim());
            if (uri.getHost() == null
                    || uri.getUserInfo() != null
                    || address.length() > 4096
                    || !("https".equalsIgnoreCase(uri.getScheme())
                            || "http".equalsIgnoreCase(uri.getScheme()))) return null;
            String name = title.trim().isEmpty() ? uri.getHost() : title.trim();
            if (uri.toASCIIString().length() > 4096) return null;
            String path = uri.getPath().toLowerCase(Locale.ROOT);
            String codec =
                    path.endsWith(".m3u8")
                            ? "HLS"
                            : path.endsWith(".mp3") ? "MP3" : path.endsWith(".aac") ? "AAC" : "音频";
            JSONArray source = new JSONArray().put(uri.toASCIIString()).put(codec).put(0);
            return new Station(
                    name.substring(0, Math.min(name.length(), 100)),
                    "",
                    "",
                    "自定义",
                    new JSONArray().put(source));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    JSONArray json() {
        return new JSONArray().put(name).put(code).put(area).put(genre).put(sources);
    }

    String url(int i) {
        return sources.optJSONArray(i).optString(0);
    }

    int lineFor(String address) {
        for (int i = 0; i < sources.length(); i++) if (url(i).equals(address)) return i;
        return 0;
    }

    String id() {
        // Catalog streams may change order. A custom station can share its URL with one.
        return code.isEmpty() ? url(0) : catalogKey();
    }

    String catalogKey() {
        return code + "\n" + name;
    }

    String format(int i) {
        return sources.optJSONArray(i).optString(1);
    }

    String quality(int i) {
        int rate = sources.optJSONArray(i).optInt(2);
        return format(i) + (rate > 0 ? "  ·  " + rate + " kbps" : "");
    }

    boolean matches(String search) {
        return matches(StationSearch.terms(search));
    }

    boolean matches(List<StationSearch.Term> terms) {
        if (terms.isEmpty()) return true;
        Language.RegionLabel fixed = Language.RegionLabel.find(code, area);
        String text =
                (name + " " + Language.aliases(area) + " " + code + " " + Language.aliases(genre)
                                + " " + new Locale("",code).getDisplayCountry(Locale.SIMPLIFIED_CHINESE)
                                + " " + new Locale("",code).getDisplayCountry(Locale.ENGLISH)
                                + (fixed == null ? "" : " " + fixed.zh + " " + fixed.en)
                                + (fixed == Language.RegionLabel.MO ? " macau" : ""))
                        .toLowerCase(Locale.ROOT);
        String joined = null;
        for (StationSearch.Term word : terms) {
            if (text.contains(word.text) || keywords.contains(word.text)) continue;
            if (word.joined == null) return false;
            if (joined == null) joined = StationSearch.joinName(name.toLowerCase(Locale.ROOT));
            if (!joined.contains(word.joined)) return false;
        }
        return true;
    }
}
