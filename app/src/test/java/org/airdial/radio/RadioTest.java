package org.airdial.radio;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.content.*;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

import java.io.*;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RadioTest {
    private Context app;

    @Before
    public void setup() {
        app = RuntimeEnvironment.getApplication();
        Language.set(app, "system");
        app.getSharedPreferences("radio", 0).edit().clear().commit();
        new CatalogUpdates(app).prefs.edit().clear().putBoolean("auto", false).commit();
    }

    @Test
    public void automaticRefreshIsOptionalAndSameDigestSkipsPack() throws Exception {
        CatalogUpdates update = new CatalogUpdates(app);
        long now = System.currentTimeMillis();
        assertFalse(update.due(now));
        update.prefs.edit().putBoolean("auto",true).commit();
        assertTrue(update.due(now));
        String json = new org.json.JSONObject().put("revision", CatalogUpdates.BUNDLED_REVISION).put("schema", 3)
                .put("sha256", BuildConfig.CATALOG_SHA).put("bytes", 5732451)
                .put("stations",55448).put("streams",62047).toString();
        AtomicInteger requests = new AtomicInteger();
        CatalogUpdates.Fetch source = name -> {
            requests.incrementAndGet();
            assertEquals("manifest.json",name);
            return new ByteArrayInputStream(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        };
        assertFalse(update.check(source,source,false));
        assertFalse(update.check(source,source,false));
        assertEquals(1,requests.get());
        assertTrue(update.due(System.currentTimeMillis()+CatalogUpdates.DAY));
        assertFalse(update.check(source,source,true));
        assertEquals(2,requests.get());
    }

    @Test
    public void downloadIsAtomicAndPersistsAcrossReopen() throws Exception {
        CatalogUpdates update = new CatalogUpdates(app);
        byte[] packed;
        try (InputStream stream = app.getAssets().open("stations.pack")) {
            packed = stream.readAllBytes();
        }
        // Change the gzip timestamp only, simulating a new artifact with a valid database.
        packed[4] ^= 1;
        StringBuilder hex = new StringBuilder();
        for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(packed))
            hex.append(String.format(Locale.US,"%02x",b&255));
        org.json.JSONObject manifest = new org.json.JSONObject().put("revision",CatalogUpdates.BUNDLED_REVISION+100).put("schema",3)
                .put("sha256",hex.toString()).put("bytes",packed.length)
                .put("stations",55448).put("streams",62047);
        CatalogUpdates.Fetch source = name -> new ByteArrayInputStream(name.equals("manifest.json")
                ? manifest.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8) : packed);
        assertTrue(update.check(source,source,true));
        assertEquals(hex.toString(),new CatalogUpdates(app).digest());
        assertTrue(update.cached().isFile());
        try (Catalog reopened = new Catalog(app)) {
            reopened.open(app);
            assertEquals(55448,reopened.count);
        }
        manifest.put("revision",CatalogUpdates.BUNDLED_REVISION+99).put("sha256",BuildConfig.CATALOG_SHA);
        assertThrows(IOException.class, () -> update.check(source,source,true));
        manifest.put("revision",CatalogUpdates.BUNDLED_REVISION+101).put("sha256", "a".repeat(64));
        assertThrows(IOException.class, () -> update.check(source,source,true));
        assertThrows(IOException.class, () -> update.check(name -> {throw new IOException("offline");},name -> {throw new IOException("offline");},true));
        assertEquals(hex.toString(),update.digest());
        assertTrue(update.cached().isFile());
        manifest.put("bytes", 32*1024*1024);
        assertThrows(IOException.class, () -> update.check(source,source,true));
        assertEquals(hex.toString(),update.digest());
        update.cached().delete();
        try (Catalog recovery = new Catalog(app)) {
            recovery.open(app);
            assertEquals(BuildConfig.CATALOG_SHA,update.digest());
            assertEquals(55448,recovery.count);
        }
        if ("1".equals(System.getenv("AIRDIAL_LIVE_CATALOG"))) {
            // Opt-in public release check. Start from a different local digest to force the download.
            update.prefs.edit().putString("active","b".repeat(64)).commit();
            assertTrue(update.check(true));
            try (InputStream remote = CatalogUpdates.download("stations-" + update.digest() + ".pack")) {
                byte[] bytes = remote.readAllBytes();
                StringBuilder hash = new StringBuilder();
                for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(bytes))
                    hash.append(String.format(Locale.US,"%02x",b&255));
                assertEquals(update.digest(),hash.toString());
            }
        }
    }

    private byte[] offlineCatalog(long revision) throws Exception {
        byte[] pack;
        try (InputStream in = app.getAssets().open("stations.pack")) {
            pack = in.readAllBytes();
        }
        pack[4] ^= 1;
        StringBuilder hash = new StringBuilder();
        for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(pack))
            hash.append(String.format(Locale.US,"%02x",b & 255));
        String header = new org.json.JSONObject().put("schema",3).put("revision",revision)
                .put("stations",55448).put("streams",62047).put("sha256",hash.toString())
                .put("bytes",pack.length) + "\n";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(header.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        out.write(pack);
        return out.toByteArray();
    }

    @Test
    public void offlineUpdateRejectsDamageAndRollback() throws Exception {
        CatalogUpdates update = new CatalogUpdates(app);
        byte[] file = offlineCatalog(CatalogUpdates.BUNDLED_REVISION+10);
        assertTrue(update.importFile(new ByteArrayInputStream(file)));
        assertEquals("offline",update.prefs.getString("lastRoute",""));
        assertFalse(update.importFile(new ByteArrayInputStream(file)));
        String active = update.digest();
        file[file.length-1] ^= 1;
        assertThrows(IOException.class, () -> update.importFile(new ByteArrayInputStream(file)));
        byte[] older = offlineCatalog(CatalogUpdates.BUNDLED_REVISION+9);
        assertThrows(IOException.class, () -> update.importFile(new ByteArrayInputStream(older)));
        assertThrows(IOException.class, () -> update.importFile(new ByteArrayInputStream(new byte[20000])));
        assertEquals(active,update.digest());
        try (Catalog catalog = new Catalog(app)) {
            catalog.open(app);
            assertEquals(55448,catalog.count);
        }
    }

    @Test
    public void automaticAndFixedUpdateRoutes() throws Exception {
        CatalogUpdates update = new CatalogUpdates(app);
        byte[] file = offlineCatalog(CatalogUpdates.BUNDLED_REVISION+10);
        int end = 0;
        while (file[end] != '\n') end++;
        final int cut = end+1;
        CatalogUpdates.Fetch manifest = name -> {
            assertEquals("manifest.json", name);
            return new ByteArrayInputStream(file,0,cut);
        };
        CatalogUpdates.Fetch blocked = name -> {throw new IOException("unreachable");};
        CatalogUpdates.Fetch unused = name -> {throw new AssertionError("unexpected channel");};
        assertTrue(update.check(blocked, name -> name.equals("manifest.json") ? manifest.open(name)
                : new ByteArrayInputStream(file,cut,file.length-cut),true));
        assertEquals("cdn",update.prefs.getString("lastRoute",""));
        update.prefs.edit().putString("route","github").apply();
        assertFalse(update.check(manifest,unused,true));
        assertThrows(IOException.class, () -> update.check(blocked,unused,true));
        update.prefs.edit().putString("route","cdn").apply();
        assertFalse(update.check(unused,manifest,true));
        assertThrows(IOException.class, () -> update.check(unused,blocked,true));
        update.reset();
        update.prefs.edit().putString("route","auto").apply();
        assertTrue(update.check(name -> name.equals("manifest.json") ? manifest.open(name)
                : new ByteArrayInputStream(new byte[6]), name -> {
            assertTrue(name.startsWith("stations-"));
            return new ByteArrayInputStream(file,cut,file.length-cut);
        },true));
        assertEquals("cdn",update.prefs.getString("lastRoute",""));
    }

    @Test
    public void failedCheckDoesNotUseTheDailyUpdateWindow() throws Exception {
        CatalogUpdates updates = new CatalogUpdates(app);
        updates.prefs.edit().putBoolean("auto", true).commit();
        AtomicInteger calls = new AtomicInteger();
        CatalogUpdates.Fetch unavailable = file -> {
            calls.incrementAndGet();
            throw new IOException("offline");
        };
        try {
            updates.check(unavailable,unavailable,false);
            fail("Offline update should fail");
        } catch (IOException expected) { }
        assertEquals(2,calls.get());
        long attempt = updates.prefs.getLong("lastAttempt",0);
        assertFalse(updates.due(attempt + 14 * 60_000));
        assertTrue(updates.due(attempt + 15 * 60_000));
        assertFalse(updates.check(unavailable,unavailable,false));
        assertEquals(2,calls.get());
    }

    @Test
    public void starterMatchesFirstPageAndDamagedExtractionIsRecovered() throws Exception {
        File copy = new File(app.getNoBackupFilesDir(),"stations.db");
        try (Catalog db = new Catalog(app)) {
            List<Station> preview = db.starter(app);
            assertEquals(Catalog.PAGE,preview.size());
            db.open(app);
            List<Station> page = db.page("","","","",0);
            for (int i = 0; i < Catalog.PAGE; i++)
                assertEquals(page.get(i).json().toString(),preview.get(i).json().toString());
            assertTrue(db.starter(app).isEmpty());
        }
        long stamp = copy.lastModified();
        try (FileOutputStream damaged = new FileOutputStream(copy)) {
            damaged.write(new byte[512]);
        }
        assertTrue(copy.setLastModified(stamp));
        try (Catalog db = new Catalog(app)) {
            db.open(app);
            assertTrue(db.count > 50_000);
            assertEquals("CNR-3 音乐之声",db.page("","","","",0).get(0).name);
        }
    }

    @Test
    public void dialSearchKeepsNamesAndFrequencyMetadataInSavedLists() throws Exception {
        try (Catalog db = new Catalog(app)) {
            db.open(app);
            for (String query : Arrays.asList("CNR3", "ＣＮＲ－３", "cnr 3", "CNR–3")) {
                Station music = db.page("CN", "", "", query, 0).get(0);
                assertEquals("CNR-3 音乐之声", music.name);
                assertTrue(music.matches(query));
            }
            assertEquals("BBC World Service", db.page("GB", "", "", "bbcworldservice", 0).get(0).name);
            Station traffic = db.page("CN", "", "", "北京交通广播", 0).get(0);
            Library saved = new Library(app);
            saved.like(traffic);
            saved.played(traffic);
            Library reopened = new Library(app);
            reopened.refreshCatalog(db.replacements(reopened.stars));
            for (String query : Arrays.asList("FM1039", "ＦＭ１０３．９", "103.9 FM", "103.9MHz")) {
                assertEquals(traffic.id(), db.page("CN", "", "", query, 0).get(0).id());
                assertTrue(reopened.stars.get(0).matches(query));
                assertTrue(reopened.recent.get(0).matches(query));
            }
            assertEquals(5, traffic.json().length());
            assertTrue(Station.custom("Radio-FM 103.9", "https://example.org/fm").matches("FM 103.9"));
            assertFalse(Station.custom("Jazz24", "https://example.org/jazz").matches("FM1039"));
        }
    }

    @Test
    public void shuffleAvoidsCurrentUnlessItIsTheOnlyMatch() throws Exception {
        try (Catalog db = new Catalog(app)) {
            db.open(app);
            Station first = db.page("CN", "", "", "北京交通广播", 0).get(0);
            assertEquals(first.id(), db.shuffle("CN", "", "", "北京交通广播", first).id());
            assertNull(db.shuffle("CN", "", "", "no-such-station-116689", first));
            Station anchor = db.page("CN", "", "", "cnr", 0).get(0);
            for (int i=0; i<8; i++) {
                Station next = db.shuffle("CN", "", "", "cnr", anchor);
                assertNotEquals(anchor.id(), next.id());
                assertTrue(next.matches("cnr"));
                anchor = next;
            }
        }
    }

    @Test
    public void snapshotSearchAndPaging() throws Exception {
        try (Catalog catalog = new Catalog(app)) {
            catalog.open(app);
            assertTrue(catalog.count > 10000);
            assertTrue(catalog.regions.size() > 100);
            assertTrue(catalog.regions.get("CN") > 500);
            assertFalse(catalog.page("CN", "", "音乐", "", 0).isEmpty());
            assertFalse(catalog.page("", "", "", "英国 BBC", 0).isEmpty());
            assertTrue(catalog.page("", "", "", "x' or 1=1 --", 0).isEmpty());
            assertEquals(1, catalog.page("CN", "", "", "", -1).size());
            List<Station> first = catalog.page("", "", "", "", 0);
            List<Station> next = catalog.page("", "", "", "", Catalog.PAGE);
            assertEquals(Catalog.PAGE + 1, first.size());
            assertEquals(first.get(Catalog.PAGE).id(), next.get(0).id());
            assertEquals(next.get(0).id(), catalog.neighbor("", "", "", "",
                    first.get(Catalog.PAGE - 1), 1).id());
            Station last = catalog.neighbor("", "", "", "", first.get(0), -1);
            assertEquals(catalog.page("", "", "", "", catalog.count - 1).get(0).id(), last.id());
            assertEquals(first.get(0).id(), catalog.neighbor("", "", "", "", last, 1).id());
            List<Station> music = catalog.page("CN", "", "音乐", "", 0);
            assertEquals(music.get(0).id(), catalog.neighbor("CN", "", "音乐", "", music.get(1), -1).id());
            List<Station> bbc = catalog.page("", "", "", "英国 BBC", 0);
            assertEquals(bbc.get(0).id(), catalog.neighbor("", "", "", "英国 BBC", music.get(1), 1).id());
            assertNull(catalog.neighbor("", "", "", "not-a-real-station-987654321", last, 1));
        }
    }

    @Test
    public void mergedStationsKeepSearchAliasesAndRefreshFavorites() throws Exception {
        try (Catalog catalog = new Catalog(app)) {
            catalog.open(app);
            List<Station> hits = catalog.page("CN", "", "", "北京交通广播", 0);
            assertEquals(1, hits.size());
            Station now = hits.get(0);
            assertTrue(now.sources.length() >= 2);
            assertEquals(now.id(), catalog.page("CN", "", "", "Beijing Traffic", 0).get(0).id());
            Station former = new Station("Beijing Traffic", "CN", "", "交通",
                    Station.custom("", "https://example.org/old").sources);
            Station personal = Station.custom("Beijing Traffic", "https://example.org/private");
            Library lib = new Library(app);
            lib.like(former);
            lib.like(now);
            lib.like(personal);
            lib.played(former);
            lib.refreshCatalog(catalog.replacements(lib.stars));
            Library saved = new Library(app);
            assertEquals(2, saved.stars.size());
            assertTrue(saved.liked(now));
            assertTrue(saved.liked(personal));
            assertEquals(now.id(), saved.recent.get(0).id());
            assertEquals(now.sources.length(), saved.recent.get(0).sources.length());
            assertEquals(1, catalog.page("CN", "", "", "海口交通广播", 0).size());
            assertEquals(1, catalog.page("CN", "", "", "海南交通广播", 0).size());
            assertNotEquals(catalog.page("CN", "", "", "海口交通广播", 0).get(0).id(),
                    catalog.page("CN", "", "", "海南交通广播", 0).get(0).id());
        }
    }

    @Test
    public void internationalAliasesKeepCountryAndCustomStationsSeparate() throws Exception {
        try (Catalog catalog = new Catalog(app)) {
            catalog.open(app);
            String alias = "Jazz24 [AAC/64 kbit]";
            List<Station> hits = catalog.page("US", "", "", alias, 0);
            assertEquals(1, hits.size());
            Station now = hits.get(0);
            assertEquals("Jazz24", now.name);
            assertTrue(now.sources.length() >= 2);
            Set<String> links = new HashSet<>();
            for (int i = 0; i < now.sources.length(); i++) assertTrue(links.add(now.url(i)));
            Station former = new Station(alias, "US", "", "爵士",
                    Station.custom("", "https://example.org/old-jazz").sources);
            Station other = new Station(alias, "CA", "", "爵士",
                    Station.custom("", "https://example.org/other-jazz").sources);
            Station personal = Station.custom(alias, "https://example.org/custom-jazz");
            Library lib = new Library(app);
            for (Station station : Arrays.asList(former, other, personal, now)) {
                lib.like(station);
                lib.played(station);
            }
            lib.refreshCatalog(catalog.replacements(lib.stars));
            Library saved = new Library(app);
            assertEquals(3, saved.stars.size());
            assertEquals(3, saved.recent.size());
            assertTrue(saved.liked(now));
            assertTrue(saved.liked(other));
            assertTrue(saved.liked(personal));
            assertFalse(saved.liked(former));
            assertEquals(now.sources.length(), saved.recent.get(0).sources.length());
        }
    }

    @Test
    public void importedUrlsAndHls() throws Exception {
        String data =
                "\ufeff#EXTM3U\n"
                    + "#EXTINF:-1,晨间\n"
                    + "https://example.org/live.m3u8?t=123\n"
                    + "file:///etc/hosts\n"
                    + "http://example.org/a\n"
                    + "http://example.org/a\n"
                    + "ftp://radio.example\n";
        List<Station> a = Library.parse(new StringReader(data));
        assertEquals(2, a.size());
        assertEquals("HLS", a.get(0).format(0));
        assertEquals("晨间", a.get(0).name);
        List<Station> quoted = Library.parse(new StringReader(
                "#extinf:-1 group-title=\"Jazz, Blues\",Radio, FM\rhttps://example.org/two\r"));
        assertEquals("Radio, FM", quoted.get(0).name);
        assertThrows(Library.PlaylistError.class,
                () -> Library.parse(new StringReader("#ext-x-version:3\nhttps://example.org/a.ts")));
        assertNull(Station.custom("", "https://user:pw@example.org/r"));
        assertNull(Station.custom("", "content://radio/file"));
        assertThrows(
                IOException.class,
                () -> Library.parse(new StringReader("#EXTM3U\n#EXT-X-VERSION:3\n")));
    }

    @Test
    public void portableBackupMergesUsingTheLocalCatalogAndKeepsHistoryPrivate() throws Exception {
        Library lib = new Library(app);
        Station existing = Station.custom("Local label", "https://example.org/fm");
        lib.add(Collections.singletonList(existing));
        lib.played(Station.custom("Private", "https://example.org/private"));
        try (InputStream fixture = getClass().getResourceAsStream("/backup-v1.json");
             Catalog db = new Catalog(app)) {
            db.open(app);
            Backup backup = Backup.read(fixture);
            assertEquals("HLS", backup.custom.get(0).format(1));
            Map<String,Station> refs = db.replacements(backup.favorites);
            Backup.Plan plan = backup.plan(lib, refs);
            assertEquals(3, plan.stars.size());
            assertEquals(1, plan.stations.size());
            assertEquals(1, plan.duplicate);
            assertEquals(1, plan.missing);
            assertEquals("北京交通广播", plan.stars.get(0).name);
            assertTrue(plan.stars.get(0).sources.length() > 0);
            assertEquals("Local label", plan.stars.get(1).name);
            assertTrue(new Library(app).stars.isEmpty());
            lib.merge(plan);
            Library reopened = new Library(app);
            assertTrue(backup.plan(reopened, refs).empty());
            assertEquals("Private", reopened.recent.get(0).name);
            byte[] output = Backup.encode(reopened.added, reopened.stars);
            String text = new String(output, java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(text.contains("private"));
            assertFalse(text.contains("sources"));
            Backup again = Backup.read(new ByteArrayInputStream(output));
            assertEquals(2, again.custom.size());
            assertEquals(3, again.favorites.size());
            assertTrue(again.plan(reopened, refs).empty());
        }
    }

    @Test
    public void portableBackupRejectsUnknownInvalidAndOversizedData() {
        String base = "{\"format\":\"WanderDial\",\"version\":1,\"custom\":[{\"name\":\"FM\","
                + "\"urls\":[\"https://example.org/a\"]}],\"favorites\":[{\"custom\":0}]}";
        for (String json : Arrays.asList(base.replace("WanderDial", "Other"),
                base.replace(":1,", ":2,"),base.replace(":0}", ":9}"),
                base.replace("https:", "file:"),base.replace("example.org","user:pwd@example.org"),
                base + " trailing", "{}")) {
            assertThrows(org.json.JSONException.class, () -> Backup.read(new ByteArrayInputStream(
                    json.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        }
        assertThrows(IOException.class, () -> Backup.read(new ByteArrayInputStream(new byte[Backup.MAX_BYTES + 1])));
    }

    @Test
    public void librarySurvivesRestartAndDeduplicates() {
        Library store = new Library(app);
        Station a = Station.custom("我的台", "https://example.org/a");
        store.like(a);
        store.played(a);
        store.played(a);
        store.add(Arrays.asList(a, a));
        Library copy = new Library(app);
        assertTrue(copy.liked(a));
        assertEquals(1, copy.recent.size());
        assertEquals(1, copy.added.size());
        copy.remove(a);
        Library deleted = new Library(app);
        assertFalse(deleted.liked(a));
        assertTrue(deleted.added.isEmpty());
        assertTrue(deleted.recent.isEmpty());
    }

    @Test
    public void editCustomMigratesReferencesWithoutMergingOtherStations() throws Exception {
        Station first = Station.custom("First", "https://example.org/one");
        first.sources.put(Station.custom("Backup", "https://example.org/alt").sources.get(0));
        Station other = Station.custom("Other", "https://example.org/two");
        Station listed = new Station("Catalog", "GB", "", "音乐", first.sources);
        Station renamed = Station.custom("Imported", first.id());
        Station moved = Station.custom("Updated", "https://example.org/three");
        Library lib = new Library(app);
        lib.add(Arrays.asList(first, other));
        lib.like(listed);
        lib.like(first);
        lib.played(first, 1);
        lib.played(other);
        lib.add(Collections.singletonList(renamed));
        assertEquals("Imported", new Library(app).stars.get(0).name);
        assertEquals("Imported", new Library(app).recent.get(1).name);
        assertEquals(1, new Library(app).preferred(lib.added.get(0)));
        assertFalse(lib.edit(first, moved));
        assertFalse(lib.edit(listed, moved));
        assertFalse(lib.edit(renamed, other));
        assertTrue(lib.edit(renamed, moved));
        Library after = new Library(app);
        assertEquals(moved.id(), after.added.get(0).id());
        assertEquals(other.id(), after.added.get(1).id());
        assertEquals(moved.id(), after.recent.get(1).id());
        assertEquals(other.id(), after.recent.get(0).id());
        assertFalse(after.liked(first));
        assertTrue(after.liked(moved));
        assertTrue(after.liked(listed));
    }

    @Test
    public void customEditDialogKeepsAudioOnRenameAndStopsOnAddressChange() {
        Station first = Station.custom("First", "http://127.0.0.1:1/one");
        new Library(app).add(Collections.singletonList(first));
        RadioService service = Robolectric.setupService(RadioService.class);
        shadowOf(RuntimeEnvironment.getApplication()).setComponentNameAndServiceForBindService(
                new ComponentName(app, RadioService.class), service.onBind(new Intent(RadioService.LOCAL)));
        android.os.Bundle state = new android.os.Bundle();
        state.putInt("tab", 3);
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup(state)) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            View root = controller.get().findViewById(android.R.id.content);
            frame(root, 960, 1920);
            ListView list = stationList(root);
            service.tune(first, 0);
            service.timer(15);
            long until = service.deadline;
            assertTrue(list.getOnItemLongClickListener().onItemLongClick(list, list.getChildAt(0), 0, 0));
            var menu = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            shadowOf(menu).clickOnItem(2);
            var form = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            EditText name = findTimerInput(form.getWindow().getDecorView());
            assertEquals("First", name.getText().toString());
            name.setText("Renamed");
            form.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
            assertEquals("Renamed", new Library(app).added.get(0).name);
            assertEquals("Renamed", service.station.name);
            assertTrue(service.active());
            assertEquals(until, service.deadline);
            Station moved = Station.custom("Moved", "http://127.0.0.1:1/two");
            service.editCustom(first, moved);
            assertFalse(service.active());
            assertEquals(moved.id(), service.station.id());
            assertEquals(0, service.deadline);
            assertTrue(new Library(app).recent.isEmpty());
            service.forget();
            assertNull(service.station);
            assertEquals(0, service.deadline);
        } finally {
            service.onDestroy();
        }
    }

    @Test
    public void removingCustomStationDoesNotEraseCatalogStationWithSameUrl() {
        Station personal = Station.custom("User label", "https://example.org/shared");
        Station listed = new Station("Public label", "GB", "", "音乐", personal.sources);
        Library lib = new Library(app);
        lib.add(Collections.singletonList(personal));
        lib.like(listed);
        lib.played(listed);
        lib.remove(personal);
        Library reopened = new Library(app);
        assertTrue(reopened.liked(listed));
        assertFalse(reopened.liked(personal));
        assertEquals(1, reopened.recent.size());
        assertTrue(reopened.added.isEmpty());
    }

    @Test
    public void oneMalformedFavoriteDoesNotHideLaterStations() throws Exception {
        Station station = Station.custom("Still saved", "https://example.org/still-saved");
        org.json.JSONArray rows = new org.json.JSONArray().put(new org.json.JSONArray())
                .put("invalid").put(station.json());
        app.getSharedPreferences("radio", 0).edit().putString("favorites", rows.toString()).apply();
        Library lib = new Library(app);
        assertEquals(1, lib.stars.size());
        assertTrue(lib.liked(station));
    }

    @Test
    public void changedPrimaryStreamKeepsStationIdentity() {
        Station old = new Station("Music", "FR", "", "音乐",
                Station.custom("", "https://example.org/old").sources);
        Station current = new Station("Music", "FR", "", "音乐",
                Station.custom("", "https://example.org/new").sources);
        Library lib = new Library(app);
        lib.like(old);
        lib.played(old);
        lib.refreshCatalog(Collections.singletonMap(old.catalogKey(), current));
        assertTrue(lib.liked(old));
        assertTrue(lib.liked(current));
        assertEquals(current.url(0), lib.stars.get(0).url(0));
        lib.played(current);
        assertEquals(1, lib.recent.size());
        lib.like(old);
        assertTrue(lib.stars.isEmpty());
    }

    @Test
    public void preferredStreamSurvivesRenameReorderAndClear() throws Exception {
        var a = Station.custom("A", "https://example.org/a").sources.get(0);
        var b = Station.custom("B", "https://example.org/b").sources.get(0);
        var c = Station.custom("C", "https://example.org/c").sources.get(0);
        Station old = new Station("FM", "GB", "", "", new org.json.JSONArray().put(a).put(b));
        Station updated = new Station("New FM", "GB", "", "", new org.json.JSONArray().put(c).put(a).put(b));
        Library lib = new Library(app);
        lib.played(old, 1);
        assertEquals(1, new Library(app).preferred(old));
        lib.refreshCatalog(Collections.singletonMap(old.catalogKey(), updated));
        Library reopened = new Library(app);
        assertEquals(2, reopened.preferred(updated));
        Station removed = new Station("New FM", "GB", "", "", new org.json.JSONArray().put(c).put(a));
        assertEquals(0, reopened.preferred(removed));
        reopened.clearRecent();
        assertEquals(0, reopened.preferred(updated));
        assertEquals(0, new Library(app).preferred(updated));
    }

    @Test
    public void pendingStreamFollowsUrlAcrossCatalogReorder() throws Exception {
        Station station = Station.custom("Test", "https://example.org/one");
        station.sources.put(Station.custom("Backup", "https://example.org/two").sources.get(0));
        String pending = station.url(1);
        assertEquals(1, station.lineFor(pending));
        station.sources.remove(0);
        assertEquals(0, station.lineFor(pending));
        assertEquals(0, station.lineFor("https://example.org/removed"));
    }

    @Test
    @SuppressWarnings("deprecation")
    public void interruptedPlaybackWaitsForNetworkAndHonorsStopAndSleep() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 16, java.net.InetAddress.getByName("127.0.0.1"))) {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Station station = Station.custom("Local", base + "/one.mp3");
            station.sources.put(Station.custom("Backup", base + "/two.mp3").sources.get(0));
            RadioService service = Robolectric.setupService(RadioService.class);
            var manager = service.getSystemService(android.net.ConnectivityManager.class);
            var connected = manager.getActiveNetworkInfo();
            var clock = shadowOf(Looper.getMainLooper());
            try {
                for (String action : Arrays.asList("restore", "stop", "timer", "timeout")) {
                    service.tune(station, 0);
                    // The loopback socket never returns data. Simulate the successful audio
                    // sample that distinguishes an interrupted stream from a cold start.
                    org.robolectric.util.ReflectionHelpers.setField(service, "recorded", true);
                    shadowOf(manager).setActiveNetworkInfo(null);
                    clock.idleFor(Duration.ofMillis(RadioService.STALL_MS));
                    assertEquals(action, R.string.waiting_network, service.status());
                    assertEquals(0, service.source);
                    if (action.equals("stop")) service.onGetSession(null).getPlayer().pause();
                    if (action.equals("timer")) {
                        service.timer(7);
                        org.robolectric.util.ReflectionHelpers.setField(service, "deadline",
                                android.os.SystemClock.elapsedRealtime() - 1);
                    }
                    if (action.equals("timeout")) clock.idleFor(Duration.ofMillis(RadioService.OFFLINE_MS));
                    shadowOf(manager).setActiveNetworkInfo(connected);
                    clock.idleFor(Duration.ofMillis(1001));
                    assertEquals(action, action.equals("restore"), service.active());
                    assertEquals(0, service.source);
                    assertEquals(action, action.equals("timeout"), service.failurePending);
                    if (action.equals("timeout")) assertEquals(Integer.valueOf(R.string.network_timeout), service.error);
                    assertEquals(0, service.deadline);
                    if (service.active()) {
                        assertEquals(R.string.connecting, service.status());
                        clock.idleFor(Duration.ofMillis(RadioService.STALL_MS));
                        assertEquals(1, service.source);
                    }
                    service.pause();
                }
            } finally {
                shadowOf(manager).setActiveNetworkInfo(connected);
                service.onDestroy();
            }
        }
    }

    @Test
    public void customSleepTimerValidatesAndExtendsTheOriginalDeadline() {
        RadioService service = Robolectric.setupService(RadioService.class);
        shadowOf(RuntimeEnvironment.getApplication()).setComponentNameAndServiceForBindService(
                new ComponentName(app, RadioService.class), service.onBind(new Intent(RadioService.LOCAL)));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            var clock = shadowOf(Looper.getMainLooper());
            clock.idleFor(Duration.ofMillis(100));
            MainActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            button(root, activity.getString(R.string.sleep)).performClick();
            var menu = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            shadowOf(menu).clickOnItem(6);
            var dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            EditText input = findTimerInput(dialog.getWindow().getDecorView());
            assertNotNull(input);
            for (String invalid : Arrays.asList("", "0", "241", "987654321987")) {
                input.setText(invalid);
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
                assertTrue(dialog.isShowing());
                assertEquals(0, service.deadline);
            }
            input.setText("7");
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
            long end = service.deadline;
            assertEquals(android.os.SystemClock.elapsedRealtime() + 420000, end);
            clock.idleFor(Duration.ofSeconds(3));
            button(root, activity.getString(R.string.remaining,7)).performClick();
            shadowOf(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()).clickOnItem(7);
            assertEquals(end + 900000, service.deadline);
            service.timer(240);
            assertFalse(service.extendTimer());
            service.timer(0);
            assertFalse(service.extendTimer());
            assertEquals(0, service.deadline);
        } finally {
            service.onDestroy();
        }
    }

    private static EditText findTimerInput(View root) {
        if (root instanceof EditText input) return input;
        if (root instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                EditText field = findTimerInput(group.getChildAt(i));
                if (field != null) return field;
            }
        }
        return null;
    }

    @Test
    public void stalledStreamSwitchesAfterFiveSecondsAndHonorsManualSelection() throws Exception {
        // Accept TCP connections without responding, so no HTTP error can trigger an early retry.
        try (ServerSocket server = new ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))) {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Station s = Station.custom("测试电台", base + "/one.mp3");
            s.sources.put(Station.custom("备用", base + "/two.mp3").sources.get(0));
            RadioService service = Robolectric.setupService(RadioService.class);
            var clock = shadowOf(Looper.getMainLooper());
            try {
                service.tune(s, 0);
                clock.idleFor(Duration.ofMillis(4999));
                assertEquals(0, service.source);
                clock.idleFor(Duration.ofMillis(1));
                assertEquals(1, service.source);
                assertTrue(service.active());
                clock.idleFor(Duration.ofSeconds(5));
                assertEquals(R.string.failed, service.status());
                assertFalse(service.active());

                service.tune(s, 0);
                clock.idleFor(Duration.ofSeconds(4));
                service.tune(s, 1);
                clock.idleFor(Duration.ofMillis(4999));
                assertEquals(1, service.source);
                clock.idleFor(Duration.ofMillis(1));
                assertEquals(0, service.source);
                service.pause();
                clock.idleFor(Duration.ofSeconds(6));
                assertEquals(0, service.source);
                assertFalse(service.active());
                assertNull(service.error);
            } finally {
                service.onDestroy();
            }
        }
    }

    @Test
    public void updatedCatalogPreservesCurrentUrlAndReplacesRemovedStreams() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))) {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            var first = Station.custom("Old", base + "/a.mp3").sources.get(0);
            var second = Station.custom("Keep", base + "/b.mp3").sources.get(0);
            var third = Station.custom("New", base + "/c.mp3").sources.get(0);
            Station old = new Station("Old", "FR", "", "", new org.json.JSONArray().put(first).put(second));
            Station reordered = new Station("FM", "FR", "", "", new org.json.JSONArray().put(second).put(third));
            Station replaced = new Station("FM", "FR", "", "", new org.json.JSONArray().put(third));
            RadioService service = Robolectric.setupService(RadioService.class);
            var clock = shadowOf(Looper.getMainLooper());
            try {
                service.tune(old, 1);
                clock.idleFor(Duration.ofMillis(3000));
                service.refreshStation(reordered);
                assertSame(reordered, service.station);
                assertEquals(0, service.source);
                service.refreshStation(replaced);
                assertSame(reordered, service.station);
                assertSame(replaced, service.availableStation());
                clock.idleFor(Duration.ofMillis(2000));
                assertSame(replaced, service.station);
                assertTrue(service.active());
                assertEquals(replaced.url(0), service.onGetSession(null).getPlayer()
                        .getCurrentMediaItem().localConfiguration.uri.toString());
                service.tune(old, 1);
                service.refreshStation(replaced);
                service.pause();
                assertSame(replaced, service.station);
                assertEquals(0, service.source);
                assertFalse(service.active());
            } finally {
                service.onDestroy();
            }
        }
    }

    @Test
    public void mediaKeysUseTheBackgroundListAndKeepSleepTime() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 15, java.net.InetAddress.getByName("127.0.0.1"))) {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Station a = Station.custom("A", base + "/a"), b = Station.custom("B", base + "/b");
            b.sources.put(Station.custom("B2", base + "/backup").sources.get(0));
            RadioService service = Robolectric.setupService(RadioService.class);
            try {
                service.library = new Library(app);
                service.library.played(b, 1);
                service.tune(a,0);
                service.timer(7);
                long deadline = service.deadline;
                var controls = service.onGetSession(null).getPlayer();
                assertTrue(controls.isCommandAvailable(androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT));
                assertTrue(controls.isCommandAvailable(androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS));
                List<Station> queue = new ArrayList<>(Arrays.asList(a,b));
                service.backgroundQueue(queue,"","","","");
                queue.clear();
                controls.seekToNext();
                assertEquals(b.id(), service.station.id());
                assertEquals(1,service.source);
                assertEquals("B",controls.getCurrentMediaItem().mediaMetadata.title.toString());
                controls.seekToNextMediaItem();
                assertEquals(a.id(),service.station.id());
                controls.seekToPrevious();
                assertEquals(b.id(),service.station.id());
                controls.seekToPreviousMediaItem();
                assertEquals(a.id(),service.station.id());
                assertEquals(deadline, service.deadline);
                controls.pause();
                controls.seekToNext();
                assertFalse(service.active());
                assertEquals(a.id(), service.station.id());
                assertEquals(deadline, service.deadline);
                controls.play();
                assertTrue(service.active());
                controls.stop();
                assertEquals(0, service.deadline);
                assertFalse(service.active());
                service.tune(a,0);
                service.deadline = android.os.SystemClock.elapsedRealtime();
                controls.seekToNext();
                assertEquals(a.id(),service.station.id());
                assertFalse(service.active());
            } finally { service.onDestroy(); }
        }
    }

    @Test
    public void mediaControllerCanSkipAcrossTheSingleItemTimeline() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))) {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Station a = Station.custom("A",base+"/a"), b = Station.custom("B",base+"/b");
            RadioService service = Robolectric.setupService(RadioService.class);
            try {
                service.tune(a,0);
                service.backgroundQueue(Arrays.asList(a,b),"","","","");
                var clock = shadowOf(Looper.getMainLooper());
                var pending = new androidx.media3.session.MediaController.Builder(
                        app,service.onGetSession(null).getToken()).buildAsync();
                clock.idle();
                var controller = pending.get(3,java.util.concurrent.TimeUnit.SECONDS);
                try {
                    assertTrue(controller.isCommandAvailable(androidx.media3.common.Player.COMMAND_SEEK_TO_NEXT));
                    controller.seekToNext();
                    clock.idle();
                    assertEquals(b.id(),service.station.id());
                    assertTrue(controller.isCommandAvailable(androidx.media3.common.Player.COMMAND_SEEK_TO_PREVIOUS));
                    controller.seekToPrevious();
                    clock.idle();
                    assertEquals(a.id(),service.station.id());
                } finally { controller.release(); }
            } finally { service.onDestroy(); }
        }
    }

    @Test
    public void systemSkipUsesActivityWhileBoundAndItsVisibleQueueAfterStop() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))) {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Station a = Station.custom("First",base+"/a"), b = Station.custom("Second",base+"/b");
            new Library(app).add(Arrays.asList(a,b));
            RadioService service = Robolectric.setupService(RadioService.class);
            shadowOf(RuntimeEnvironment.getApplication()).setComponentNameAndServiceForBindService(
                    new ComponentName(app, RadioService.class),service.onBind(new Intent(RadioService.LOCAL)));
            android.os.Bundle state = new android.os.Bundle();
            state.putInt("tab",3);
            try (var activity = Robolectric.buildActivity(MainActivity.class).setup(state)) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
                service.tune(a,0);
                var controls = service.onGetSession(null).getPlayer();
                assertNotNull(service.foregroundStep);
                controls.seekToNext();
                assertEquals(b.id(), service.station.id());
                activity.pause().stop();
                assertNull(service.foregroundStep);
                controls.seekToNext();
                assertEquals(a.id(), service.station.id());
                service.backgroundQueue(null, "CN", "", "音乐", "CNR3");
                controls.seekToPrevious();
                controls.pause();
                var io = (java.util.concurrent.ExecutorService)
                        org.robolectric.util.ReflectionHelpers.getField(service,"navigation");
                io.submit(()->{}).get(10,java.util.concurrent.TimeUnit.SECONDS);
                shadowOf(Looper.getMainLooper()).idle();
                assertFalse(service.active());
                assertEquals(a.id(), service.station.id());
            } finally { service.onDestroy(); }
        }
    }

    @Test
    public void mediaButtonCanRestartAfterAllRoutesTimeOut() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))) {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Station s = Station.custom("Demo", base + "/one.mp3");
            s.sources.put(Station.custom("Backup", base + "/two.mp3").sources.get(0));
            RadioService service = Robolectric.setupService(RadioService.class);
            var clock = shadowOf(Looper.getMainLooper());
            try {
                service.tune(s, 0);
                clock.idleFor(Duration.ofSeconds(10));
                assertEquals(R.string.failed, service.status());
                var player = service.onGetSession(null).getPlayer();
                player.prepare();
                player.play();
                clock.idle();
                assertNull(service.error);
                assertFalse(service.failurePending);
                assertEquals(0, service.source);
                assertEquals(s.url(0), player.getCurrentMediaItem().localConfiguration.uri.toString());
                clock.idleFor(Duration.ofSeconds(5));
                assertEquals(1, service.source);
                assertTrue(service.active());
            } finally {
                service.onDestroy();
            }
        }
    }

    @Test
    public void failedStreamFallsBackAndCanBeStopped() throws Exception {
        ServerSocket server = new ServerSocket();
        server.bind(new InetSocketAddress("127.0.0.1", 0));
        AtomicInteger fallback = new AtomicInteger();
        Thread responder =
                new Thread(
                        () -> {
                            while (!server.isClosed()) {
                                try (Socket conn = server.accept()) {
                                    conn.setSoTimeout(2000);
                                    BufferedReader in =
                                            new BufferedReader(
                                                    new InputStreamReader(conn.getInputStream()));
                                    String line = in.readLine();
                                    if (line != null && line.contains("/two.mp3"))
                                        fallback.incrementAndGet();
                                    while (line != null && !line.isEmpty()) line = in.readLine();
                                    conn.getOutputStream()
                                            .write(
                                                    "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                                            .getBytes());
                                } catch (IOException ignored) {
                                }
                            }
                        });
        responder.setDaemon(true);
        responder.start();
        RadioService service = Robolectric.setupService(RadioService.class);
        try {
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Station s = Station.custom("测试", base + "/one.mp3");
            s.sources.put(Station.custom("备用", base + "/two.mp3").sources.get(0));
            service.tune(s, 0);
            for (int i = 0; i < 160 && service.error == null; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120));
                Thread.sleep(15);
            }
            assertTrue("fallback should request the second URL", fallback.get() > 0);
            assertNotNull(service.error);
            assertFalse(service.active());

            // Pause via a media control while a retry is queued, not via the app's own button.
            service.tune(s, 0);
            for (int i = 0; i < 160 && service.source == 0; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120));
                Thread.sleep(15);
            }
            assertEquals(R.string.switching, service.status());
            int requestsBeforePause = fallback.get();
            service.onGetSession(null).getPlayer().pause();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            assertFalse(service.active());
            assertEquals(requestsBeforePause, fallback.get());
            var controls = service.onGetSession(null).getPlayer();
            controls.prepare();
            controls.play();
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(s.url(1), controls.getCurrentMediaItem().localConfiguration.uri.toString());
            assertTrue(service.active());

            service.tune(s, 0);
            service.pause();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            assertFalse(service.active());
            assertEquals(0, service.source);
            service.timer(1);
            assertTrue(service.deadline > 0);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(61));
            assertEquals(0, service.deadline);
        } finally {
            service.onDestroy();
            server.close();
        }
    }

    private static View button(View view, String label) {
        if (label.contentEquals(Objects.toString(view.getContentDescription(), ""))) return view;
        if (view instanceof ViewGroup g) {
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = button(g.getChildAt(i), label);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static ListView stationList(View view) {
        if (view instanceof ListView list) return list;
        if (view instanceof ViewGroup group) {
            for (int i=0;i<group.getChildCount();i++) {
                ListView list = stationList(group.getChildAt(i));
                if (list != null) return list;
            }
        }
        return null;
    }

    @Test
    public void tabReturnAndLeavingSearchKeepTheVisibleFavorite() {
        Library saved = new Library(app);
        for (int i=0; i<45; i++)
            saved.like(Station.custom("Local " + i, "https://example.org/" + i));
        android.os.Bundle state = new android.os.Bundle();
        state.putInt("tab", 1);
        try (var controller = Robolectric.buildActivity(MainActivity.class).setup(state)) {
            MainActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            ListView list = stationList(root);
            frame(root, 1179, 2556);
            list.setSelectionFromTop(19, -11);
            frame(root, 1179, 2556);
            button(root,activity.getString(R.string.recent)).performClick();
            frame(root, 1179, 2556);
            button(root,activity.getString(R.string.favorites)).performClick();
            frame(root, 1179, 2556);
            assertEquals(19,list.getFirstVisiblePosition());
            assertEquals(-11,list.getChildAt(0).getTop());
            button(root,activity.getString(R.string.search)).performClick();
            frame(root, 1179, 2556);
            EditText field = findTimerInput(root);
            field.setText("local37");
            // Tap Next before the delayed search has fired.
            button(root,activity.getString(R.string.next)).performClick();
            Station selected = org.robolectric.util.ReflectionHelpers.getField(activity,"selected");
            assertEquals("Local 37",selected.name);
            field.setText("no-station-1217");
            field.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
            frame(root, 1179, 2556);
            assertEquals(0,list.getCount());
            assertTrue(list.getEmptyView().performClick());
            assertEquals("",field.getText().toString());
            assertEquals(45,list.getCount());
            button(root,activity.getString(R.string.exit_search)).performClick();
            frame(root, 1179, 2556);
            assertEquals(19,list.getFirstVisiblePosition());
            assertEquals(-11,list.getChildAt(0).getTop());
        }
    }

    @Test
    public void removingAFavoriteKeepsTheVisibleStation() {
        Library saved = new Library(app);
        for (int i = 0; i < 30; i++)
            saved.like(Station.custom("Local " + i, "https://example.org/" + i));
        android.os.Bundle state = new android.os.Bundle();
        state.putInt("tab", 1);
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup(state)) {
            MainActivity activity = controller.get();
            View root = activity.findViewById(android.R.id.content);
            ListView list = stationList(root);
            frame(root, 1179, 2556);
            list.setSelectionFromTop(12, -15);
            frame(root, 1179, 2556);
            Station anchor = (Station) list.getItemAtPosition(12);
            Station removed = (Station) list.getItemAtPosition(13);
            button(list, activity.getString(R.string.unlike_name, removed.name)).performClick();
            frame(root, 1179, 2556);
            assertEquals(29, list.getCount());
            assertEquals(anchor.id(), ((Station)list.getItemAtPosition(list.getFirstVisiblePosition())).id());
            assertEquals(-15, list.getChildAt(0).getTop());
        }
    }

    @Test
    public void recreationKeepsTheVisibleStationBeyondPageOne() throws Exception {
        try (Catalog db = new Catalog(app)) { db.open(app); }
        android.os.Bundle saved = new android.os.Bundle();
        String expected;
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            View root = controller.get().findViewById(android.R.id.content);
            ListView list = stationList(root);
            for (int i=0;i<150 && list.getCount() < 2*Catalog.PAGE;i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25));
                frame(root,1179,2556);
                if (list.getCount() == Catalog.PAGE && list.getChildCount() > 0) {
                    list.setSelectionFromTop(Catalog.PAGE - 8, 0);
                    frame(root,1179,2556);
                    // Robolectric stores the scroll listener without dispatching framework events.
                    shadowOf(list).getOnScrollListener().onScroll(list, list.getFirstVisiblePosition(),
                            list.getChildCount(), list.getCount());
                }
                Thread.sleep(12);
            }
            assertTrue(list.getCount() >= Catalog.PAGE * 2);
            list.setSelectionFromTop(98,-14);
            frame(root,1179,2556);
            assertEquals(98,list.getFirstVisiblePosition());
            expected = ((Station)list.getItemAtPosition(98)).id();
            controller.saveInstanceState(saved);
        }
        Language.set(app,"en");
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup(saved)) {
            View root = controller.get().findViewById(android.R.id.content);
            ListView list = stationList(root);
            for (int i=0;i<150 && list.getFirstVisiblePosition()!=98;i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(25));
                frame(root,1179,2556);
                Thread.sleep(12);
            }
            assertEquals(98,list.getFirstVisiblePosition());
            assertEquals(expected,((Station)list.getItemAtPosition(list.getFirstVisiblePosition())).id());
        }
    }

    private static void frame(View view, int w, int h) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, w, h);
    }

    private void capture(View root, String name, int w, int h) throws IOException {
        frame(root, w, h);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        root.draw(new Canvas(bitmap));
        File dir = new File("build/previews");
        dir.mkdirs();
        try (OutputStream os = new FileOutputStream(new File(dir, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, os));
        }
        bitmap.recycle();
    }

    @Test
    @Config(qualifiers = "en-rUS-w393dp-h852dp-xxhdpi")
    public void englishSystemAndManualLanguage() throws Exception {
        assertEquals("system", Language.mode(app));
        assertEquals("WanderDial", Language.wrap(app).getString(R.string.app_name));
        assertEquals("Beijing", Language.display(Language.wrap(app), "北京"));
        try (Catalog db = new Catalog(app)) {
            db.open(app);
            assertFalse(db.page("", "", "", "Beijing traffic", 0).isEmpty());
        }
        try (ActivityController<MainActivity> activity =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View root = ((ViewGroup) activity.get().findViewById(android.R.id.content)).getChildAt(0);
            for (int i = 0; i < 160; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30));
                frame(root, 1179, 2556);
                if (button(root, "Add CNR-3 音乐之声 to favorites") != null) break;
                Thread.sleep(20);
            }
            assertNotNull(button(root, "Add CNR-3 音乐之声 to favorites"));
            capture(root, "home-en", 1179, 2556);
            button(root, "Add to favorites").performClick();
            button(root, "Add station").performClick();
            android.app.AlertDialog menu = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            org.robolectric.Shadows.shadowOf(menu).clickOnItem(4);
            android.app.AlertDialog languages = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(0, languages.getListView().getCheckedItemPosition());
            org.robolectric.Shadows.shadowOf(languages).clickOnItem(1);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals("zh", Language.mode(app));
            assertEquals("世界之声", activity.get().getString(R.string.app_name));
            assertNotNull(button(activity.get().findViewById(android.R.id.content), "搜索电台"));
        }
        assertEquals(1, new Library(app).stars.size());
        try (ActivityController<MainActivity> reopened =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View root = reopened.get().findViewById(android.R.id.content);
            assertNotNull(button(root, "搜索电台"));
            assertEquals("世界之声", reopened.get().getString(R.string.app_name));
        }
        Language.set(app, "system");
        assertEquals("WanderDial", Language.wrap(app).getString(R.string.app_name));
    }

    @Test
    @Config(qualifiers = "fr-rFR-w393dp-h852dp-xxhdpi")
    public void nonChineseDefaultsToEnglish() {
        assertEquals("WanderDial", Language.wrap(app).getString(R.string.app_name));
        assertEquals("Search stations", Language.wrap(app).getString(R.string.search));
    }

    @Test
    public void regionLabelsAndSearchUseTheSameNames() throws Exception {
        Context chinese = Language.wrap(app);
        Language.set(app, "en");
        Context english = Language.wrap(app);
        String[][] names = {
            {"HK", "香港", "中国香港", "Hong Kong, China"},
            {"MO", "澳门", "中国澳门", "Macao, China"},
            {"TW", "台湾", "中国台湾", "Taiwan, China"}
        };
        try (Catalog catalog = new Catalog(app)) {
            catalog.open(app);
            for (String[] row : names) {
                assertEquals(row[2], Language.country(chinese, row[0]));
                assertEquals(row[3], Language.country(english, row[0]));
                assertEquals(row[2], Language.area(chinese, row[1]));
                assertEquals(row[3], Language.area(english, row[1]));
                Station station = catalog.page(row[0], "", "", "", 0).get(0);
                assertEquals(row[2], Language.region(chinese, station));
                assertEquals(row[3], Language.region(english, station));
                for (String term : new String[]{row[1], row[2], row[3]}) {
                    assertTrue(station.matches(term));
                    assertFalse(catalog.page(row[0], "", "", term, 0).isEmpty());
                }
                if (catalog.provinces.containsKey(row[1])) {
                    Station local = catalog.page("CN", row[1], "", row[3], 0).get(0);
                    assertEquals(row[2], Language.region(chinese, local));
                    assertEquals(row[3], Language.region(english, local));
                    assertTrue(local.matches(row[2]));
                }
            }
            assertEquals("Beijing", Language.area(english, "北京"));
            assertEquals("China", Language.country(english, "CN"));
        }
    }

    @Test
    public void chineseSystemAndManualEnglish() {
        assertEquals("世界之声", Language.wrap(app).getString(R.string.app_name));
        Language.set(app, "en");
        assertEquals("WanderDial", Language.wrap(app).getString(R.string.app_name));
        assertEquals("News", Language.display(Language.wrap(app), "新闻"));
        Language.set(app, "system");
        assertEquals("新闻", Language.display(Language.wrap(app), "新闻"));
    }

    @Test
    public void homeAndFavoritesRender() throws Exception {
        RadioService service = Robolectric.setupService(RadioService.class);
        shadowOf(RuntimeEnvironment.getApplication())
                .setComponentNameAndServiceForBindService(
                        new ComponentName(app, RadioService.class),
                        service.onBind(new Intent(RadioService.LOCAL)));
        try (ActivityController<MainActivity> activity =
                Robolectric.buildActivity(MainActivity.class).setup()) {
            View root =
                    ((ViewGroup) activity.get().findViewById(android.R.id.content)).getChildAt(0);
            for (int i = 0; i < 150; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30));
                frame(root, 1179, 2556);
                if (button(root, "收藏电台") != null && button(root, "收藏CNR-3 音乐之声") != null) break;
                Thread.sleep(20);
            }
            capture(root, "home", 1179, 2556);
            assertNotNull(button(root, "播放源 1/1"));
            assertNotNull(button(root, "收藏CNR-3 音乐之声"));
            button(root, "收藏电台").performClick();
            assertEquals(1, new Library(app).stars.size());
            button(root, "收藏").performClick();
            capture(root, "favorites", 1179, 2556);
            button(root, "搜索电台").performClick();
            capture(root, "search", 1179, 1610);
            button(root, "退出搜索").performClick();
            button(root, "发现").performClick();
            Station demo = Station.custom("Demo FM", "http://127.0.0.1:1/one.mp3");
            demo.sources.put(Station.custom("Backup", "http://127.0.0.1:1/two.mp3").sources.get(0));
            service.tune(demo, 0);
            capture(root, "streams", 1179, 2556);
            button(root, "切换源 1/2").performClick();
            android.app.AlertDialog picker = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(2, picker.getListView().getCount());
            assertEquals(0, picker.getListView().getCheckedItemPosition());
            org.robolectric.Shadows.shadowOf(picker).clickOnItem(1);
            assertEquals(1, service.source);
            assertNotNull(button(root, "切换源 2/2"));
            service.pause();
            assertTrue("A cancelled connection must not be saved as a listen",
                    new Library(app).recent.isEmpty());
            button(root, "搜索电台").performClick();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            capture(root, "streams-compact", 960, 1610);
            View mini = org.robolectric.util.ReflectionHelpers.getField(activity.get(), "compactStreams");
            assertTrue(mini.isShown());
            assertEquals("切换源 2/2", mini.getTooltipText());
            mini.performClick();
            android.app.AlertDialog compactPicker = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertEquals(1, compactPicker.getListView().getCheckedItemPosition());
            compactPicker.dismiss();
            button(root, "退出搜索").performClick();
            button(root, "添加电台").performClick();
            assertTrue(
                    org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().isShowing());
        } finally {
            service.onDestroy();
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w640dp-h320dp-land-xhdpi")
    public void landscapeAndKeyboardLeaveRoomForStations() throws Exception {
        try (ActivityController<MainActivity> activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity a = activity.get();
            View root = ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
            ListView list = org.robolectric.util.ReflectionHelpers.getField(a, "list");
            for (int i = 0; i < 160 && list.getCount() == 0; i++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30));
                Thread.sleep(15);
            }
            assertTrue(list.getCount() > 0);
            capture(root, "landscape", 1280, 552);
            assertTrue(list.getHeight() >= 144);
            button(root, "Search stations").performClick();
            frame(root, 1280, 292);
            assertTrue(list.getHeight() >= 144);
            frame(root, 1280, 552);
            View bar = org.robolectric.util.ReflectionHelpers.getField(a, "compactBar");
            assertTrue(bar.isShown());
        }
    }

    private static Rect checkBrandLine(LinearLayout toolbar, String name, String info) {
        ArrayList<View> labels = new ArrayList<>();
        toolbar.findViewsWithText(labels, name, View.FIND_VIEWS_WITH_TEXT);
        assertEquals(info, 1, labels.size());
        TextView line = (TextView) labels.get(0);
        assertTrue(info, line.isShown());
        assertEquals(info, 1, line.getLineCount());
        assertEquals(info, 0, line.getLayout().getEllipsisCount(0));
        assertEquals(info, name.length(), line.getLayout().getLineEnd(0));
        assertTrue(info, line.getPaint().measureText(name) <= line.getWidth());
        assertTrue(info, line.getLayout().getHeight() <= line.getHeight());
        Rect bounds = new Rect();
        line.getDrawingRect(bounds);
        toolbar.offsetDescendantRectToMyCoords(line, bounds);
        assertTrue(info, bounds.top >= 0 && bounds.bottom <= toolbar.getHeight());
        return bounds;
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-560dpi")
    public void toolbarNameFitsAtPhoneWidthAndAfterResizing() throws Exception {
        float original = RuntimeEnvironment.getFontScale();
        try {
            for (float scale : new float[] {1f, 1.5f, 2f}) {
                RuntimeEnvironment.setFontScale(scale);
                for (String mode : new String[] {"zh", "en"}) {
                    Language.set(app, mode);
                    try (ActivityController<MainActivity> activity =
                            Robolectric.buildActivity(MainActivity.class).setup()) {
                        MainActivity a = activity.get();
                        LinearLayout toolbar = org.robolectric.util.ReflectionHelpers.getField(a, "toolbar");
                        float density = a.getResources().getDisplayMetrics().density;
                        toolbar.setBackgroundColor(Art.PAPER);
                        for (int width : new int[] {360, 320, 300, 411, 360}) {
                            int w = Math.round(width * density), h = Math.round(64 * density);
                            frame(toolbar, w, h);
                            if (width == 360 && scale == 1f)
                                capture(toolbar, "toolbar-" + mode, w, h);
                            String info = mode + " width=" + width + " fontScale=" + scale;
                            Rect english = checkBrandLine(toolbar, "WanderDial", info);
                            int search = button(toolbar, a.getString(R.string.search)).getLeft();
                            assertTrue(info, english.right <= search);
                            if (mode.equals("zh")) {
                                Rect chinese = checkBrandLine(toolbar, "世界之声", info);
                                assertTrue(info, chinese.right <= search);
                                assertEquals(info, chinese.left, english.left);
                                assertTrue(info, chinese.bottom <= english.top);
                            }
                            assertTrue(info, button(toolbar, a.getString(R.string.add_station)).getRight() <= w);
                        }
                    }
                }
            }
        } finally {
            RuntimeEnvironment.setFontScale(original);
            Language.set(app, "system");
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp-xhdpi")
    public void narrowPlayerKeepsAllActionsOnScreen() throws Exception {
        try (ActivityController<MainActivity> activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity a = activity.get();
            View root = ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            frame(root, 640, 1200);
            View more = button(root, "Details and streams");
            View row = (View) more.getParent();
            assertTrue(more.isShown());
            assertTrue(more.getRight() <= row.getWidth());
            assertTrue(button(root, "Previous station").getLeft() >= 0);
        }
    }

    @Test
    public void failureDialogAppearsOnceAfterAllStreamsAndCanRetry() throws Exception {
        RadioService service = Robolectric.setupService(RadioService.class);
        shadowOf(RuntimeEnvironment.getApplication()).setComponentNameAndServiceForBindService(
                new ComponentName(app, RadioService.class), service.onBind(new Intent(RadioService.LOCAL)));
        try (ServerSocket server = new ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"));
             ActivityController<MainActivity> activity = Robolectric.buildActivity(MainActivity.class).setup()) {
            var clock = shadowOf(Looper.getMainLooper());
            clock.idleFor(Duration.ofMillis(100));
            String base = "http://127.0.0.1:" + server.getLocalPort();
            Station s = Station.custom("Jazz24", base + "/one.mp3");
            s.sources.put(Station.custom("备用", base + "/two.mp3").sources.get(0));
            service.tune(s, 0);
            clock.idleFor(Duration.ofMillis(9999));
            assertNull(org.robolectric.util.ReflectionHelpers.getField(activity.get(), "failureDialog"));
            clock.idleFor(Duration.ofMillis(1));
            android.app.Dialog failure = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertTrue(failure.isShowing());
            View card = ((ViewGroup) failure.findViewById(android.R.id.content)).getChildAt(0);
            capture(card, "streams-failed", 1071, 640);
            assertFalse(service.failurePending);
            button(card, "关闭").performClick();
            clock.idle();
            service.observer.run();
            assertFalse(failure.isShowing());
            assertNull(org.robolectric.util.ReflectionHelpers.getField(activity.get(), "failureDialog"));
            service.tune(s, 0);
            // Flush the first switch and its frame callbacks before the next deadline.
            clock.idleFor(Duration.ofMillis(5050));
            assertEquals(1, service.source);
            clock.idleFor(Duration.ofMillis(5050));
            assertNotNull(service.error);
            android.app.Dialog next = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            assertTrue(next.isShowing());
            assertNotSame(failure, next);
            ArrayList<View> retry = new ArrayList<>();
            next.getWindow().getDecorView().findViewsWithText(retry, "重新连接", View.FIND_VIEWS_WITH_TEXT);
            assertEquals(1, retry.size());
            retry.get(0).performClick();
            assertTrue(service.active());
            assertEquals(0, service.source);
            assertNull(service.error);
            service.pause();
        } finally {
            service.onDestroy();
        }
    }
}
