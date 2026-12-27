package org.airdial.radio;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.*;

import java.io.*;
import java.util.*;

final class Library {
    private final SharedPreferences prefs;
    // Keep the URL in memory, but persist only an index into the saved station.
    private final Map<String, String> lastStreams = new HashMap<>();
    final List<Station> stars, recent, added;

    Library(Context context) {
        prefs = context.getSharedPreferences("radio", Context.MODE_PRIVATE);
        stars = read("favorites");
        recent = read("recent");
        added = read("custom");
    }

    private List<Station> read(String key) {
        ArrayList<Station> result = new ArrayList<>();
        try {
            JSONArray all = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < all.length(); i++) {
                try {
                    JSONArray saved = all.getJSONArray(i);
                    Station row = Station.from(saved);
                    if (row.sources.length() == 0) continue;
                    for (int j = 0; j < row.sources.length(); j++) {
                        JSONArray route = row.sources.getJSONArray(j);
                        route.getString(0);
                        route.getString(1);
                    }
                    int source = saved.optInt(5, -1);
                    if (key.equals("recent") && source >= 0 && source < row.sources.length()) {
                        lastStreams.putIfAbsent(row.id(), row.url(source));
                    }
                    result.add(row);
                } catch (JSONException invalidRow) {
                    // A single unreadable saved entry should not hide all later entries.
                }
            }
        } catch (JSONException ignored) {
        }
        return result;
    }

    private void save(String key, List<Station> rows) {
        SharedPreferences.Editor editor = prefs.edit();
        write(editor, key, rows);
        editor.apply();
    }

    private void write(SharedPreferences.Editor editor, String key, List<Station> rows) {
        JSONArray out = new JSONArray();
        for (Station item : rows) {
            JSONArray saved = item.json();
            if (key.equals("recent")) saved.put(preferred(item));
            out.put(saved);
        }
        editor.putString(key, out.toString());
    }

    private void saveCustomChanges() {
        SharedPreferences.Editor editor = prefs.edit();
        write(editor, "custom", added);
        write(editor, "favorites", stars);
        write(editor, "recent", recent);
        editor.apply();
    }

    boolean liked(Station item) {
        for (Station s : stars) if (s.id().equals(item.id())) return true;
        return false;
    }

    void like(Station item) {
        if (!stars.removeIf(s -> s.id().equals(item.id()))) stars.add(0, item);
        save("favorites", stars);
    }

    int preferred(Station item) {
        String url = lastStreams.get(item.id());
        return url == null ? 0 : item.lineFor(url);
    }

    void played(Station item) {
        played(item, 0);
    }

    void played(Station item, int source) {
        lastStreams.put(item.id(), item.url(source));
        recent.removeIf(s -> s.id().equals(item.id()));
        recent.add(0, item);
        while (recent.size() > 80) lastStreams.remove(recent.remove(recent.size() - 1).id());
        save("recent", recent);
    }

    void clearRecent() {
        lastStreams.clear();
        recent.clear();
        save("recent", recent);
    }

    void refreshCatalog(Map<String, Station> replacements) {
        if (replacements.isEmpty()) return;
        updateList("favorites", stars, replacements);
        Map<String, String> refreshed = new HashMap<>();
        for (Station old : recent) {
            Station next = old.code.isEmpty() ? old : replacements.getOrDefault(old.catalogKey(), old);
            String url = lastStreams.get(old.id());
            if (url != null && next.url(next.lineFor(url)).equals(url)) refreshed.putIfAbsent(next.id(), url);
        }
        lastStreams.clear();
        lastStreams.putAll(refreshed);
        updateList("recent", recent, replacements);
    }

    private void updateList(String key, List<Station> list, Map<String, Station> replacements) {
        // Preserve user-defined stations and entries with no verified replacement.
        Set<String> seen = new HashSet<>();
        ListIterator<Station> it = list.listIterator();
        while (it.hasNext()) {
            Station old = it.next();
            if (old.code.isEmpty()) continue;
            Station next = replacements.get(old.catalogKey());
            if (next == null) continue;
            if (seen.add(next.id())) it.set(next);
            else it.remove();
        }
        save(key, list);
    }

    void add(List<Station> items) {
        LinkedHashMap<String, Station> unique = new LinkedHashMap<>();
        for (Station item : items) unique.put(item.id(), item);
        for (Station row : added) {
            Station incoming = unique.get(row.id());
            if (incoming != null && incoming.sources.length() == 1 && row.sources.length() > 1)
                unique.put(row.id(), new Station(incoming.name, "", row.area, row.genre, row.sources));
        }
        replaceReferences(unique);
        for (Station item : added) if (!unique.containsKey(item.id())) unique.put(item.id(), item);
        added.clear();
        added.addAll(unique.values());
        saveCustomChanges();
    }

    // A renamed stream keeps its place in every list. A changed URL also changes its ID.
    boolean edit(Station old, Station next) {
        if (!old.code.isEmpty() || !next.code.isEmpty()) return false;
        int index = -1;
        for (int i = 0; i < added.size(); i++) {
            Station row = added.get(i);
            if (row.id().equals(old.id()) && row.name.equals(old.name)) index = i;
            else if (row.id().equals(next.id())) return false;
        }
        if (index < 0) return false;
        added.set(index, next);
        replaceReferences(Collections.singletonMap(old.id(), next));
        saveCustomChanges();
        return true;
    }

    private void replaceReferences(Map<String, Station> changes) {
        stars.replaceAll(row -> changes.getOrDefault(row.id(), row));
        recent.replaceAll(row -> {
            Station next = changes.get(row.id());
            if (next == null) return row;
            String url = lastStreams.remove(row.id());
            if (url != null) lastStreams.put(next.id(), next.url(next.lineFor(url)));
            return next;
        });
    }

    void remove(Station item) {
        lastStreams.remove(item.id());
        added.removeIf(s -> s.id().equals(item.id()));
        stars.removeIf(s -> s.id().equals(item.id()));
        recent.removeIf(s -> s.id().equals(item.id()));
        saveCustomChanges();
    }

    void merge(Backup.Plan plan) {
        added.addAll(plan.stations);
        stars.addAll(plan.stars);
        SharedPreferences.Editor editor = prefs.edit();
        write(editor, "custom", added);
        write(editor, "favorites", stars);
        editor.apply();
    }

    static final class PlaylistError extends IOException {
        final int messageId;
        PlaylistError(int messageId) { this.messageId = messageId; }
    }

    // Commas inside quoted attributes belong to the metadata. Keep commas in the title.
    private static String playlistTitle(String line) {
        boolean quoted = false;
        for (int i = 8; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"' && line.charAt(i - 1) != '\\') quoted = !quoted;
            if (ch == ',' && !quoted) return line.substring(i + 1).trim();
        }
        return "";
    }

    static List<Station> parse(Reader input) throws IOException {
        BufferedReader reader = new BufferedReader(input);
        Map<String, Station> rows = new LinkedHashMap<>();
        String line, name = "";
        int size = 0;
        while ((line = reader.readLine()) != null) {
            size += line.length() + 1;
            if (size > 1024 * 1024) throw new PlaylistError(R.string.too_large);
            line = line.replace("\ufeff", "").trim();
            if (line.regionMatches(true, 0, "#EXT-X-", 0, 7)) throw new PlaylistError(R.string.segments);
            if (line.regionMatches(true, 0, "#EXTINF:", 0, 8)) {
                name = playlistTitle(line);
            } else if (!line.isEmpty() && !line.startsWith("#")) {
                Station station = Station.custom(name, line);
                if (station != null) rows.put(station.id(), station);
                if (rows.size() > 1000) throw new PlaylistError(R.string.limit);
                name = "";
            }
        }
        return new ArrayList<>(rows.values());
    }
}
