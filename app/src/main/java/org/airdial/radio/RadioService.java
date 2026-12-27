package org.airdial.radio;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.os.*;

import androidx.media3.common.*;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy;
import androidx.media3.session.MediaSession;
import androidx.media3.session.MediaSessionService;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

@androidx.media3.common.util.UnstableApi
public final class RadioService extends MediaSessionService {
    static final String LOCAL = "org.airdial.radio.LOCAL";

    final class LocalBinder extends Binder {
        RadioService get() {
            return RadioService.this;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LocalBinder binder = new LocalBinder();
    private ExoPlayer player;
    private MediaSession session;
    private final ExecutorService navigation = Executors.newSingleThreadExecutor();
    private int queueVersion;
    private int pendingSteps;
    private boolean lookingUp;
    private List<Station> savedQueue;
    private String region = "", province = "", genre = "", query = "";
    IntConsumer foregroundStep;
    static final long STALL_MS = 5_000;
    static final long OFFLINE_MS = 20_000;
    private long networkUntil;
    private final Runnable networkCheck = this::checkNetwork;
    private boolean waiting;
    private final Runnable watchdog = () -> {
        waiting = false;
        if (awaitingAudio()) recover(0);
    };
    private final Runnable retry = () -> {
        // A headset or media control can pause during the gap between streams.
        if (expireTimer()) return;
        if (player.getPlayWhenReady()) open();
        else cancelRecovery();
    };
    private final Runnable stablePlayback = () -> {
        if (player.isPlaying()) attempts = 0;
    };
    private final Runnable sleep =
            () -> {
                deadline = 0;
                pause();
            };
    private int attempts;
    private boolean recorded;
    Library library;
    private boolean reconnecting;
    Station station;
    private Station nextCatalogEntry;
    int source;
    long deadline;
    Integer error;
    boolean failurePending;
    Runnable observer;

    @Override
    public void onCreate() {
        super.onCreate();
        DefaultHttpDataSource.Factory http =
                new DefaultHttpDataSource.Factory()
                        .setUserAgent("WanderDial/" + BuildConfig.VERSION_NAME + " (Android)")
                        .setAllowCrossProtocolRedirects(true)
                        .setConnectTimeoutMs(8000)
                        .setReadTimeoutMs(14000);
        DefaultMediaSourceFactory media =
                new DefaultMediaSourceFactory(http)
                        .setLoadErrorHandlingPolicy(new DefaultLoadErrorHandlingPolicy(1));
        player =
                new ExoPlayer.Builder(this)
                        .setMediaSourceFactory(media)
                        .setAudioAttributes(AudioAttributes.DEFAULT, true)
                        .setHandleAudioBecomingNoisy(true)
                        .setWakeMode(C.WAKE_MODE_NETWORK)
                        .build();
        player.setTrackSelectionParameters(
                player.getTrackSelectionParameters()
                        .buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                        .build());
        player.addListener(
                new Player.Listener() {
                    @Override
                    public void onIsPlayingChanged(boolean playing) {
                        handler.removeCallbacks(stablePlayback);
                        if (playing) handler.postDelayed(stablePlayback, 30000);
                    }

                    @Override
                    public void onEvents(Player p, Player.Events events) {
                        if (expireTimer()) return;
                        if (!p.getPlayWhenReady() && events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED))
                            cancelSteps();
                        if (networkUntil != 0 && p.isPlaying()) cancelRecovery();
                        if (!recorded && station != null && p.isPlaying() && hasSelectedUrl(p)) {
                            recorded = true;
                            if (library == null) library = new Library(RadioService.this);
                            library.played(station, source);
                        }
                        if (reconnecting && !p.getPlayWhenReady()) cancelRecovery();
                        if (!p.getPlayWhenReady()) usePendingEntry();
                        if (!reconnecting && station != null) {
                            // MediaSession controls go directly to ExoPlayer, bypassing tune().
                            // A failed session must start a fresh cycle. A pause during a
                            // pending switch can also leave the old URL loaded.
                            if (p.getPlayWhenReady() && events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)
                                    && (error != null || !hasSelectedUrl(p))) {
                                tune(station, error == null ? source : 0);
                                return;
                            }
                            if (p.getPlayWhenReady() && (p.getPlaybackState() == Player.STATE_ENDED
                                    || p.getPlayerError() != null)) recover(station.sources.length() > 1 ? 200 : 900);
                            else updateWatchdog();
                        }
                        notifyUi();
                    }
                });
        Intent reopen =
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        session =
                new MediaSession.Builder(this, new RadioControls(player))
                        .setSessionActivity(
                                PendingIntent.getActivity(
                                        this,
                                        1,
                                        reopen,
                                        PendingIntent.FLAG_IMMUTABLE
                                                | PendingIntent.FLAG_UPDATE_CURRENT))
                        .build();
        addSession(session);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return LOCAL.equals(intent.getAction()) ? binder : super.onBind(intent);
    }

    @Override
    public MediaSession onGetSession(MediaSession.ControllerInfo caller) {
        return session;
    }

    // ExoPlayer contains one live URL. The system transport navigates stations,
    // independently of Media3's single-item timeline and the stream failover logic.
    private final class RadioControls extends ForwardingPlayer {
        RadioControls(Player wrapped) { super(wrapped); }

        @Override public Commands getAvailableCommands() {
            return super.getAvailableCommands().buildUpon()
                    .add(COMMAND_SEEK_TO_NEXT).add(COMMAND_SEEK_TO_PREVIOUS)
                    .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM).add(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build();
        }
        @Override public boolean isCommandAvailable(int command) {
            return getAvailableCommands().contains(command);
        }
        @Override public void seekToNext() { mediaStep(1); }
        @Override public void seekToNextMediaItem() { mediaStep(1); }
        @Override public void seekToPrevious() { mediaStep(-1); }
        @Override public void seekToPreviousMediaItem() { mediaStep(-1); }
        @Override public void stop() {
            RadioService.this.pause();
            timer(0);
        }
    }

    void backgroundQueue(List<Station> rows, String region, String province, String genre, String query) {
        cancelSteps();
        foregroundStep = null;
        // Keep saved lists in their visible order. A null list means the full
        // filtered catalog, including rows that have never been drawn.
        savedQueue = rows == null ? null : new ArrayList<>(rows);
        this.region = region;
        this.province = province;
        this.genre = genre;
        this.query = query;
    }

    private void cancelSteps() {
        queueVersion++;
        pendingSteps = 0;
        lookingUp = false;
    }

    private void mediaStep(int by) {
        if (station == null || expireTimer() || !active()) return;
        if (foregroundStep != null) {
            foregroundStep.accept(by);
            return;
        }
        if (savedQueue != null) {
            if (savedQueue.isEmpty()) return;
            int index = by > 0 ? -1 : 0;
            for (int i = 0; i < savedQueue.size(); i++) {
                if (savedQueue.get(i).id().equals(station.id())) { index = i; break; }
            }
            playNeighbor(savedQueue.get(Math.floorMod(index + by, savedQueue.size())));
            return;
        }
        if (lookingUp) pendingSteps += by;
        else findNeighbor(availableStation(), by);
    }

    private void findNeighbor(Station anchor, int by) {
        int token = queueVersion;
        String cc = region, area = province, type = genre, term = query;
        lookingUp = true;
        navigation.execute(() -> {
            try (Catalog db = new Catalog(this)) {
                db.open(this);
                Station next = db.neighbor(cc, area, type, term, anchor, by);
                handler.post(() -> {
                    if (token != queueVersion) return;
                    lookingUp = false;
                    if (next == null || expireTimer() || !active()) { cancelSteps(); return; }
                    if (pendingSteps == 0) playNeighbor(next);
                    else {
                        int direction = Integer.signum(pendingSteps);
                        pendingSteps -= direction;
                        findNeighbor(next, direction);
                    }
                });
            } catch (Exception unavailable) {
                // An unavailable catalog must leave the current stream playing.
                handler.post(() -> { if (token == queueVersion) cancelSteps(); });
            }
        });
    }

    private void playNeighbor(Station next) {
        if (!next.id().equals(station.id()))
            tune(next, library == null ? 0 : library.preferred(next));
    }

    void tune(Station next, int index) {
        cancelSteps();
        // An explicit new selection must not inherit an already expired deadline.
        if (deadline != 0 && deadline <= SystemClock.elapsedRealtime()) timer(0);
        station = next;
        nextCatalogEntry = null;
        source = index;
        attempts = 0;
        error = null;
        failurePending = false;
        open();
    }

    void refreshStation(Station updated) {
        if (station == null || updated == null || station.code.isEmpty()) return;
        String url = station.url(source);
        int line = updated.lineFor(url);
        if (active() && (!reconnecting || networkUntil != 0) && !updated.url(line).equals(url)) {
            // Never interrupt working audio just because the new catalog dropped its URL.
            nextCatalogEntry = updated;
            return;
        }
        nextCatalogEntry = null;
        if (!updated.sources.toString().equals(station.sources.toString())) attempts = 0;
        station = updated;
        source = line;
    }

    Station availableStation() {
        return nextCatalogEntry == null ? station : nextCatalogEntry;
    }

    private boolean usePendingEntry() {
        if (nextCatalogEntry == null) return false;
        station = nextCatalogEntry;
        nextCatalogEntry = null;
        attempts = source = 0;
        return true;
    }

    private boolean hasSelectedUrl(Player p) {
        MediaItem item = p.getCurrentMediaItem();
        return item != null && item.localConfiguration != null
                && station.url(source).equals(item.localConfiguration.uri.toString());
    }

    private void open() {
        cancelRecovery();
        recorded = false;
        String url = station.url(source);
        MediaItem.Builder item =
                new MediaItem.Builder()
                        .setUri(url)
                        .setMediaMetadata(
                                new MediaMetadata.Builder()
                                        .setTitle(station.name)
                                        .setArtist(artist())
                                        .setIsPlayable(true)
                                        .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                                        .build());
        if (station.format(source).equals("HLS")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        player.setMediaItem(item.build());
        player.prepare();
        player.play();
        updateWatchdog();
        notifyUi();
    }

    // Media3 reports buffering both before the first sample and on an underrun.
    // Audio focus loss and user pauses must not count as a stalled stream.
    private boolean awaitingAudio() {
        return !reconnecting && station != null && player.getPlayWhenReady()
                && player.getPlaybackSuppressionReason() == Player.PLAYBACK_SUPPRESSION_REASON_NONE
                && player.getPlaybackState() == Player.STATE_BUFFERING;
    }

    private void updateWatchdog() {
        boolean buffering = awaitingAudio();
        if (buffering == waiting) return; // Extra player events must not extend the deadline.
        waiting = buffering;
        if (waiting) handler.postDelayed(watchdog, STALL_MS);
        else handler.removeCallbacks(watchdog);
    }

    private void recover(long delayMs) {
        if (reconnecting || !player.getPlayWhenReady() || expireTimer()) return;
        cancelRecovery();
        if (recorded && offline()) {
            // A short loss of connectivity affects all URLs. Keep the current stream
            // eligible for recovery and let MediaSession pause cancel the wait.
            reconnecting = true;
            networkUntil = SystemClock.elapsedRealtime() + OFFLINE_MS;
            handler.postDelayed(networkCheck, 1000);
            notifyUi();
            return;
        }
        if (!usePendingEntry()) {
            if (++attempts >= Math.max(2, station.sources.length())) {
                failPlayback();
                return;
            }
            source = (source + 1) % station.sources.length();
        }
        reconnecting = true;
        player.stop();
        handler.postDelayed(retry, delayMs);
        notifyUi();
    }

    private boolean offline() {
        ConnectivityManager manager = getSystemService(ConnectivityManager.class);
        return manager != null && manager.getActiveNetwork() == null;
    }

    private void checkNetwork() {
        if (networkUntil == 0 || expireTimer()) return;
        if (!player.getPlayWhenReady() || player.isPlaying()) {
            cancelRecovery();
            notifyUi();
            return;
        }
        long remaining = networkUntil - SystemClock.elapsedRealtime();
        if (remaining <= 0) {
            failPlayback();
        } else if (offline() || player.getPlaybackSuppressionReason() != Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
            handler.postDelayed(networkCheck, Math.min(1000, remaining));
        } else {
            usePendingEntry();
            open();
        }
    }

    private void failPlayback() {
        error = networkUntil != 0 ? R.string.network_timeout : R.string.no_connection;
        failurePending = true;
        pause();
    }

    private void cancelRecovery() {
        reconnecting = false;
        waiting = false;
        networkUntil = 0;
        handler.removeCallbacks(networkCheck);
        handler.removeCallbacks(watchdog);
        handler.removeCallbacks(retry);
        handler.removeCallbacks(stablePlayback);
    }

    void pause() {
        cancelSteps();
        cancelRecovery();
        player.pause();
        player.stop();
        usePendingEntry();
        notifyUi();
    }

    void forget() {
        failurePending = false;
        error = null;
        pause();
        station = null;
        player.clearMediaItems();
        timer(0);
    }

    void editCustom(Station old, Station next) {
        if (station == null || !station.code.isEmpty() || !station.id().equals(old.id())) return;
        String url = station.url(source);
        int line = next.lineFor(url);
        if (!next.url(line).equals(url)) {
            // Stop the old stream. Opening a new address requires an explicit Play.
            pause();
            timer(0);
            player.clearMediaItems();
            error = null;
            failurePending = false;
            attempts = 0;
        }
        station = next;
        source = line;
        refreshMetadata();
        notifyUi();
    }

    void timer(int minutes) {
        setDeadline(minutes > 0 ? SystemClock.elapsedRealtime() + minutes * 60000L : 0);
    }

    boolean extendTimer() {
        if (deadline == 0 || expireTimer() || deadline - SystemClock.elapsedRealtime() > 225 * 60000L)
            return false;
        setDeadline(deadline + 15 * 60000L);
        return true;
    }

    private void setDeadline(long target) {
        handler.removeCallbacks(sleep);
        deadline = target;
        if (target != 0) handler.postDelayed(sleep, Math.max(0, target - SystemClock.elapsedRealtime()));
        notifyUi();
    }

    // Handler delays use uptime, whereas the sleep timer also counts device sleep.
    boolean expireTimer() {
        if (deadline == 0 || SystemClock.elapsedRealtime() < deadline) return false;
        handler.removeCallbacks(sleep);
        sleep.run();
        return true;
    }

    boolean active() {
        return player.getPlayWhenReady() || reconnecting;
    }

    boolean playing() {
        return player.isPlaying();
    }

    private String artist() {
        Context context = Language.wrap(this);
        return Language.region(context, station) + " · " + Language.display(context, station.genre);
    }

    void refreshMetadata() {
        MediaItem current = player.getCurrentMediaItem();
        if (station == null || current == null) return;
        String next = artist();
        if (next.contentEquals(current.mediaMetadata.artist == null ? "" : current.mediaMetadata.artist)
                && station.name.contentEquals(current.mediaMetadata.title == null ? "" : current.mediaMetadata.title)) return;
        MediaMetadata metadata = current.mediaMetadata.buildUpon().setArtist(next).setTitle(station.name).build();
        player.replaceMediaItem(player.getCurrentMediaItemIndex(), current.buildUpon().setMediaMetadata(metadata).build());
    }

    int status() {
        if (error != null) return R.string.failed;
        if (networkUntil != 0) return R.string.waiting_network;
        if (playing()) return R.string.live;
        if (reconnecting || (active() && attempts > 0))
            return station.sources.length() > 1 ? R.string.switching : R.string.reconnecting;
        return active() ? R.string.connecting : R.string.paused;
    }

    private void notifyUi() {
        if (observer != null) observer.run();
    }

    @Override
    public void onDestroy() {
        observer = null;
        foregroundStep = null;
        cancelSteps();
        navigation.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        session.release();
        player.release();
        super.onDestroy();
    }
}
