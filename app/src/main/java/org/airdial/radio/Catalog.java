package org.airdial.radio;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONException;
import org.json.JSONArray;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Owned by one background executor. Never decompress or scan the catalogue on the main thread. */
final class Catalog implements AutoCloseable {
    static final int PAGE = 80;
    private final File file;
    private SQLiteDatabase db;
    final Map<String, Integer> regions = new LinkedHashMap<>(), provinces = new LinkedHashMap<>();
    int count;

    Catalog(Context context) {
        file = new File(context.getNoBackupFilesDir(), "stations.db");
    }

    List<Station> starter(Context context) {
        if (file.isFile() || new CatalogUpdates(context).cached() != null) return Collections.emptyList();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("starter.txt"), StandardCharsets.UTF_8))) {
            if (!BuildConfig.CATALOG_SHA.equals(reader.readLine())) return Collections.emptyList();
            List<Station> page = new ArrayList<>();
            String line;
            while (page.size() < PAGE && (line = reader.readLine()) != null)
                page.add(Station.from(new JSONArray(line)));
            return page;
        } catch (IOException | JSONException e) {
            return Collections.emptyList(); // The full database is still usable.
        }
    }

    void open(Context context) throws Exception {
        CatalogUpdates updates = new CatalogUpdates(context);
        File cached = updates.cached();
        if (cached != null) {
            try {
                read(cached);
                return;
            } catch (RuntimeException broken) {
                close();
                updates.reset();
            }
        }
        long stamp =
                context.getPackageManager()
                        .getPackageInfo(context.getPackageName(), 0)
                        .lastUpdateTime;
        if (file.isFile() && (stamp == 0 || file.lastModified() == stamp)) {
            try {
                read(file);
                return;
            } catch (RuntimeException broken) {
                // A matching timestamp doesn't guarantee a usable local copy.
                close();
            }
        }
        File temp = File.createTempFile("snapshot", ".part", file.getParentFile());
        try {
            try (InputStream input =
                            new GZIPInputStream(
                                    context.getAssets().open("stations.pack"), 65536);
                    OutputStream out = new FileOutputStream(temp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = input.read(buf)) != -1) out.write(buf, 0, n);
            }
            if (stamp != 0) temp.setLastModified(stamp);
            if (!temp.renameTo(file)) throw new IOException("Cannot publish the directory");
        } finally {
            if (temp.exists()) temp.delete();
        }
        read(file);
    }

    private void read(File snapshot) {
        db =
                SQLiteDatabase.openDatabase(
                        snapshot.getPath(),
                        null,
                        SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS);
        if (db.getVersion() != 3) throw new IllegalStateException("Incompatible catalog");
        regions.clear();
        provinces.clear();
        counts("SELECT code,count(*) AS n FROM stations GROUP BY code ORDER BY n DESC", regions);
        counts(
                "SELECT area,count(*) AS n FROM stations WHERE code='CN' AND area<>'' GROUP BY area"
                    + " ORDER BY n DESC",
                provinces);
        count = 0;
        for (int n : regions.values()) count += n;
        if (count == 0) throw new IllegalStateException("Empty catalog");
    }

    private void counts(String sql, Map<String, Integer> target) {
        try (Cursor rows = db.rawQuery(sql, null)) {
            while (rows.moveToNext()) target.put(rows.getString(0), rows.getInt(1));
        }
    }

    // URL order is not a stable identifier after checking or merging stations.
    Map<String, Station> replacements(List<Station> saved) throws JSONException {
        Map<String, Station> result = new HashMap<>();
        if (db.getVersion() < 2 || saved.isEmpty()) return result;
        Set<String> lookedUp = new HashSet<>();
        int version = db.getVersion();
        for (Station item : saved) {
            if (item.code.isEmpty() || !lookedUp.add(item.catalogKey())) continue;
            String code = item.code, name = item.name;
            boolean china = "CN".equals(code);
            if (!china && version < 3) continue;
            String aliases = china
                    ? "SELECT 'CN',current_name FROM cn_renames WHERE old_name=?"
                    : "SELECT current_code,current_name FROM world_renames"
                            + " WHERE old_code=? AND old_name=?";
            String[] args = china ? new String[]{name} : new String[]{code, name};
            try (Cursor rows = db.rawQuery(aliases, args)) {
                if (rows.moveToFirst()) {
                    code = rows.getString(0);
                    name = rows.getString(1);
                }
            }
            try (Cursor rows = db.rawQuery(
                    "SELECT name,code,area,genre,sources,keywords FROM stations WHERE code=? AND name=?",
                    new String[]{code, name})) {
                if (rows.moveToFirst()) result.put(item.catalogKey(), Station.from(rows));
            }
        }
        return result;
    }

    List<Station> page(String region, String area, String genre, String query, int offset)
            throws JSONException {
        return page(region, area, genre, query, offset, PAGE);
    }

    List<Station> page(String region, String area, String genre, String query, int offset, int limit)
            throws JSONException {
        return select(region, area, genre, query, offset, limit, null, 0);
    }

    Station neighbor(String region, String area, String genre, String query, Station anchor, int direction)
            throws JSONException {
        List<Station> result = select(region, area, genre, query, 0, PAGE, anchor, direction);
        return result.isEmpty() ? null : result.get(0);
    }

    Station shuffle(String region, String area, String genre, String query, Station current)
            throws JSONException {
        List<Station> result = select(region, area, genre, query, -1, 1, current, 0);
        return result.isEmpty() ? null : result.get(0);
    }

    private List<Station> select(String region, String area, String genre, String query, int offset, int limit,
            Station anchor, int direction) throws JSONException {
        ArrayList<String> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder(" FROM stations WHERE 1");
        if (!region.isEmpty()) {
            sql.append(" AND code=?");
            args.add(region);
        }
        if (!area.isEmpty()) {
            sql.append(" AND area=?");
            args.add(area);
        }
        if (!genre.isEmpty()) {
            sql.append(" AND genre=?");
            args.add(genre);
        }
        if (!query.isEmpty()) {
            for (StationSearch.Term word : StationSearch.terms(query)) {
                String term = word.text;
                Language.RegionLabel fixed = Language.RegionLabel.search(term);
                if (fixed != null) {
                    sql.append(" AND (code=? OR (code='CN' AND area IN (?,?)))");
                    args.add(fixed.name());
                    args.add(fixed.area);
                    args.add(fixed.zh);
                    continue;
                }
                String matchingCode = null;
                for (String code : regions.keySet()) {
                    Locale place = new Locale("", code);
                    if (place.getDisplayCountry(Locale.SIMPLIFIED_CHINESE).equals(term)
                            || place.getDisplayCountry(Locale.ENGLISH).equalsIgnoreCase(term)) {
                        matchingCode = code;
                        break;
                    }
                }
                if (matchingCode != null) {
                    sql.append(" AND code=?");
                    args.add(matchingCode);
                } else {
                    String key = Language.searchTerm(term);
                    sql.append(" AND (instr(keywords,?)>0 OR genre=? OR area=?");
                    args.add(term);
                    args.add(key);
                    args.add(key);
                    if (word.joined != null) {
                        sql.append(" OR instr(replace(replace(replace(lower(name),' ',''),'-',''),'.',''),?)>0");
                        args.add(word.joined);
                    }
                    sql.append(")");
                }
            }
        }
        if (direction != 0) {
            // Navigate beyond the loaded page without loading the entire catalog.
            String order = direction > 0 ? " ORDER BY rowid LIMIT 1" : " ORDER BY rowid DESC LIMIT 1";
            if (anchor != null && !anchor.code.isEmpty()) {
                List<String> bound = new ArrayList<>(args);
                bound.addAll(args);
                bound.add(anchor.code);
                bound.add(anchor.name);
                String seek = sql + (direction > 0 ? " AND rowid > " : " AND rowid < ")
                        + "(SELECT rowid" + sql + " AND code=? AND name=? LIMIT 1)" + order;
                List<Station> next = readStations(seek, bound);
                if (!next.isEmpty()) return next;
            }
            // The selection may be outside the filter, or at the end of the queue.
            sql.append(order);
        } else if (offset < 0) {
            // Keep the current station eligible only when it is the sole result.
            if (anchor != null && !anchor.code.isEmpty()) {
                sql.append(" ORDER BY (code=? AND name=?), random() LIMIT 1");
                args.add(anchor.code);
                args.add(anchor.name);
            } else sql.append(" ORDER BY random() LIMIT 1");
        }
        else
            sql.append(" ORDER BY rowid LIMIT ").append(limit + 1).append(" OFFSET ").append(offset);
        return readStations(sql.toString(), args);
    }

    private List<Station> readStations(String sql, List<String> args) throws JSONException {
        ArrayList<Station> results = new ArrayList<>();
        try (Cursor rows = db.rawQuery("SELECT name,code,area,genre,sources,keywords" + sql,
                args.toArray(new String[0]))) {
            while (rows.moveToNext()) results.add(Station.from(rows));
        }
        return results;
    }

    @Override
    public void close() {
        if (db != null) db.close();
    }
}
