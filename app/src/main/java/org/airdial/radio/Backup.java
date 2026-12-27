package org.airdial.radio;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

// The same v1 format is used by clients/ui/backup.js. No history, preferences
// or built-in stream addresses travel in a backup.
final class Backup {
    static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int MAX_ROWS = 5000;
    final List<Station> custom = new ArrayList<>(), favorites = new ArrayList<>();

    private static void check(boolean condition) throws JSONException {
        if (!condition) throw new JSONException("Invalid WanderDial backup");
    }

    private static String text(Object value, int max) throws JSONException {
        check(value instanceof String);
        String s = (String) value;
        check(!s.trim().isEmpty() && s.length() <= max);
        for (int i = 0; i < s.length(); i++) check(s.charAt(i) >= 32);
        return s.trim();
    }

    static byte[] encode(List<Station> stations, List<Station> stars) throws JSONException {
        Map<String,Integer> ids = new HashMap<>();
        JSONArray rows = new JSONArray(), refs = new JSONArray();
        check(stations.size() <= MAX_ROWS && stars.size() <= MAX_ROWS);
        for (List<Station> list : Arrays.asList(stations, stars)) {
            for (Station s : list) {
                if (!s.code.isEmpty() || ids.containsKey(s.id())) continue;
                ids.put(s.id(), rows.length());
                JSONArray urls = new JSONArray();
                check(s.sources.length() > 0 && s.sources.length() <= 128);
                for (int i = 0; i < s.sources.length(); i++) {
                    check(Station.custom(s.name, s.url(i)) != null);
                    urls.put(s.url(i));
                }
                rows.put(new JSONObject().put("name", text(s.name, 100)).put("urls", urls));
            }
        }
        check(rows.length() <= MAX_ROWS);
        for (Station s : stars) {
            refs.put(s.code.isEmpty()
                    ? new JSONObject().put("custom", ids.get(s.id()))
                    : new JSONObject().put("code", s.code).put("name", text(s.name, 1024)));
        }
        byte[] data = new JSONObject().put("format", "WanderDial").put("version", 1)
                .put("custom", rows).put("favorites", refs).toString().getBytes(StandardCharsets.UTF_8);
        check(data.length <= MAX_BYTES);
        return data;
    }

    static Backup read(InputStream input) throws IOException, JSONException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n; (n = input.read(buffer)) != -1;) {
            if (bytes.size() + n > MAX_BYTES) throw new IOException("Backup too large");
            bytes.write(buffer, 0, n);
        }
        String json = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        org.json.JSONTokener tokener = new org.json.JSONTokener(json);
        JSONObject root = new JSONObject(tokener);
        check(tokener.nextClean() == 0 && "WanderDial".equals(root.get("format"))
                && Integer.valueOf(1).equals(root.get("version")));
        JSONArray rows = root.getJSONArray("custom"), refs = root.getJSONArray("favorites");
        check(rows.length() <= MAX_ROWS && refs.length() <= MAX_ROWS);
        Backup backup = new Backup();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject entry = rows.getJSONObject(i);
            String name = text(entry.get("name"), 100);
            JSONArray urls = entry.getJSONArray("urls");
            check(urls.length() > 0 && urls.length() <= 128);
            JSONArray sources = new JSONArray();
            for (int j = 0; j < urls.length(); j++) {
                Station line = Station.custom(name, text(urls.get(j), 4096));
                check(line != null);
                sources.put(line.sources.get(0));
            }
            backup.custom.add(new Station(name, "", "", "自定义", sources));
        }
        for (int i = 0; i < refs.length(); i++) {
            JSONObject ref = refs.getJSONObject(i);
            if (ref.has("custom")) {
                check(ref.get("custom") instanceof Integer);
                int index = ref.getInt("custom");
                check(index >= 0 && index < backup.custom.size());
                backup.favorites.add(backup.custom.get(index));
            } else {
                String code = text(ref.get("code"), 2);
                check(code.matches("[A-Z]{2}"));
                // Resolve only against the current local catalog, never URLs from a file.
                backup.favorites.add(new Station(text(ref.get("name"), 1024), code, "", "", new JSONArray()));
            }
        }
        return backup;
    }

    static final class Plan {
        final List<Station> stations = new ArrayList<>(), stars = new ArrayList<>();
        int duplicate, missing;
        boolean empty() { return stations.isEmpty() && stars.isEmpty(); }
    }

    Plan plan(Library library, Map<String,Station> catalog) {
        Plan plan = new Plan();
        Map<String,Station> known = new HashMap<>();
        for (Station row : library.added) known.put(row.id(), row);
        for (Station row : custom) {
            if (known.putIfAbsent(row.id(), row) == null) plan.stations.add(row);
            else plan.duplicate++;
        }
        Set<String> saved = new HashSet<>();
        for (Station row : library.stars) saved.add(row.id());
        for (Station ref : favorites) {
            Station row = ref.code.isEmpty() ? known.get(ref.id()) : catalog.get(ref.catalogKey());
            if (row == null) plan.missing++;
            else if (!saved.add(row.id())) plan.duplicate++;
            else plan.stars.add(row);
        }
        return plan;
    }
}
