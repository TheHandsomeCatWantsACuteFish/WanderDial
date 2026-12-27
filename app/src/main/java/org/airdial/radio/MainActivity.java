package org.airdial.radio;

import static android.view.ViewGroup.LayoutParams.*;

import static org.airdial.radio.Art.*;
import static org.airdial.radio.Art.Glyph.*;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

@androidx.media3.common.util.UnstableApi
public final class MainActivity extends Activity {
    private static final int OPEN_LIST = 7, OPEN_CATALOG = 8;
    private static final int SAVE_BACKUP = 9, OPEN_BACKUP = 10;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private CatalogUpdates updates;
    private boolean checking, awaitingCatalog;
    private ConnectivityManager connectivity;
    private boolean watchingNetwork;
    private final ConnectivityManager.NetworkCallback networkChanges =
            new ConnectivityManager.NetworkCallback() {
                @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                    if (watchingNetwork && ready && !awaitingCatalog && !closed
                            && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                        checkCatalog(false);
                }
            };
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Station> rows = new ArrayList<>();
    private List<Station> firstPage = Collections.emptyList();
    private int restoreIndex = -1, restoreTop;
    private String restoreId;
    private static final class Position {
        final int index, top;
        final String id;
        Position(int index, int top, String id) {
            this.index = index;
            this.top = top;
            this.id = id;
        }
    }
    private final Position[] tabPositions = new Position[4];
    private boolean searchPending, catalogFailed;
    private String[] tabs;
    private final Icon[] tabIcons = new Icon[4];
    private final TextView[] tabTitles = new TextView[4];
    private final String[] genres = {"全部", "音乐", "新闻", "交通", "谈话", "爵士", "古典", "体育", "综合"};
    private final List<TextView> chips = new ArrayList<>();
    private final StationAdapter adapter = new StationAdapter();
    private Catalog catalog;
    private Library library;
    private RadioService service;
    private Station selected, fallback;
    private boolean ready, bound, searching, hasMore, loading, compact, closed;
    private int tab, generation;
    private int navigation, queuedSteps;
    private boolean seekingStation;
    private String pendingUrl;
    private String region = "", province = "", genre = "", query = "";
    private LinearLayout root, toolbar, searchBar, heroContent, compactBar, nav, section;
    private FrameLayout hero;
    private HorizontalScrollView filters;
    private ListView list;
    private EditText search;
    private TextView title,
            subtitle,
            status,
            heading,
            count,
            actionText,
            empty,
            regionTitle,
            compactTitle,
            timerLabel;
    private Icon toggle, heart, compactToggle, actionIcon, timerIcon;
    private Icon streams, compactStreams;
    private Dialog failureDialog;
    private boolean resumed;
    private AlertDialog sourceDialog;
    private Station sourceStation;
    private View action, dot;
    private final Runnable delayedRefresh = this::refresh;

    private final ServiceConnection connection =
            new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName component, IBinder binder) {
                    if (!(binder instanceof RadioService.LocalBinder local) || closed) return;
                    service = local.get();
                    service.expireTimer();
                    service.library = library;
                    service.refreshMetadata();
                    if (service.station != null && pendingUrl == null) selected = service.station;
                    service.observer = MainActivity.this::updatePlayer;
                    service.foregroundStep = MainActivity.this::step;
                    if (pendingUrl != null) play(selected, selected.lineFor(pendingUrl));
                    updatePlayer();
                }

                @Override
                public void onServiceDisconnected(ComponentName component) {
                    service = null;
                    updatePlayer();
                }
            };

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(Language.wrap(base));
    }

    private void languageDialog() {
        String mode = Language.mode(this);
        String[] choices = {getString(R.string.system), "简体中文", "English"};
        new AlertDialog.Builder(this)
                .setTitle(R.string.language)
                .setSingleChoiceItems(choices, Arrays.asList(Language.MODES).indexOf(mode),
                        (dialog, index) -> {
                            dialog.dismiss();
                            String next = Language.MODES[index];
                            if (!mode.equals(next)) {
                                Language.set(this, next);
                                recreate();
                            }
                        })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        tabs = new String[] {getString(R.string.discover), getString(R.string.favorites),
                getString(R.string.recent), getString(R.string.custom)};
        library = new Library(this);
        updates = new CatalogUpdates(getApplicationContext());
        connectivity = getSystemService(ConnectivityManager.class);
        catalog = new Catalog(this);
        if (!library.recent.isEmpty()) selected = library.recent.get(0);
        if (state != null) {
            tab = state.getInt("tab");
            region = state.getString("region", "");
            province = state.getString("province", "");
            genre = state.getString("genre", "");
            query = state.getString("query", "");
        }
        buildUi();
        if (!query.isEmpty() || (state != null && state.getBoolean("searching"))) {
            showSearch(true);
            search.setText(query);
        }
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher()
                    .registerOnBackInvokedCallback(
                            android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        }
        if (state != null) {
            restoreIndex = state.getInt("scrollIndex", -1);
            restoreTop = state.getInt("scrollTop");
            restoreId = state.getString("scrollId");
        }
        refresh(true);
        openCatalog();
    }

    private void openCatalog() {
        openCatalog(false);
    }

    private void openCatalog(boolean updating) {
        Catalog fresh = new Catalog(getApplicationContext());
        List<Station> saved = new ArrayList<>(library.stars);
        saved.addAll(library.recent);
        if (selected != null) saved.add(selected);
        io.execute(
                () -> {
                    try {
                        if (!updating) {
                            List<Station> starter = fresh.starter(getApplicationContext());
                            if (!starter.isEmpty()) main.post(() -> {
                                if (closed || ready || tab != 0 || !unfiltered()) return;
                                firstPage = starter;
                                if (selected == null) selected = starter.get(0);
                                refresh(true);
                            });
                        }
                        fresh.open(getApplicationContext());
                        List<Station> page = fresh.page("", "", "", "", 0);
                        Station first = page.get(0);
                        Map<String, Station> replacements = fresh.replacements(saved);
                        main.post(
                                () -> {
                                    if (closed) {
                                        fresh.close();
                                        return;
                                    }
                                    Catalog old = catalog;
                                    catalog = fresh;
                                    io.execute(old::close);
                                    if (!region.isEmpty() && !fresh.regions.containsKey(region)) region = "";
                                    if (!province.isEmpty() && !fresh.provinces.containsKey(province)) province = "";
                                    firstPage = page;
                                    ready = true;
                                    fallback = first;
                                    library.refreshCatalog(replacements);
                                    if (service != null && service.station != null) {
                                        service.refreshStation(replacements.get(service.station.catalogKey()));
                                    }
                                    if (selected != null && !selected.code.isEmpty()) {
                                        selected = replacements.getOrDefault(selected.catalogKey(), selected);
                                    }
                                    if (selected == null) selected = first;
                                    refresh(true);
                                    if (updating) {
                                        checking = false;
                                        toast(getResources().getQuantityString(R.plurals.catalog_updated, fresh.count, fresh.count));
                                    } else checkCatalog(false);
                                });
                    } catch (Exception e) {
                        fresh.close();
                        main.post(
                                () -> {
                                    if (closed) return;
                                    if (updating) {
                                        checking = false;
                                        toast(getString(R.string.catalog_kept));
                                        return;
                                    }
                                    firstPage = Collections.emptyList();
                                    catalogFailed = true;
                                    if (tab == 0) refresh();
                                });
                    }
                });
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        boolean pending = restoreIndex >= 0;
        if (!pending) rememberPosition();
        out.putInt("scrollIndex", restoreIndex);
        out.putInt("scrollTop", restoreTop);
        out.putString("scrollId", restoreId);
        if (!pending) restoreIndex = -1;
        out.putBoolean("searching", searching);
        out.putInt("tab", tab);
        out.putString("region", region);
        out.putString("province", province);
        out.putString("genre", genre);
        out.putString("query", query);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (connectivity != null && !watchingNetwork) {
            try {
                connectivity.registerDefaultNetworkCallback(networkChanges, main);
                watchingNetwork = true;
            } catch (RuntimeException unavailable) {
                // Foreground checks and manual updates still work without a callback.
            }
        }
        if (ready && !awaitingCatalog) checkCatalog(false);
        bound =
                bindService(
                        new Intent(this, RadioService.class).setAction(RadioService.LOCAL),
                        connection,
                        BIND_AUTO_CREATE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        showPendingFailure();
    }

    @Override
    protected void onPause() {
        resumed = false;
        super.onPause();
    }

    @Override
    protected void onStop() {
        if (watchingNetwork) {
            watchingNetwork = false;
            connectivity.unregisterNetworkCallback(networkChanges);
        }
        cancelNavigation();
        main.removeCallbacks(timerTick);
        if (service != null) {
            service.observer = null;
            // A screen lock can arrive before the saved-list search debounce fires.
            if (tab != 0) flushSearch();
            service.backgroundQueue(tab == 0 ? null : rows, region, province, genre, query);
        }
        if (bound) unbindService(connection);
        bound = false;
        service = null;
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        closed = true;
        if (failureDialog != null) failureDialog.dismiss();
        if (sourceDialog != null) sourceDialog.dismiss();
        network.shutdownNow();
        main.removeCallbacksAndMessages(null);
        io.execute(catalog::close);
        io.shutdown();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        goBack();
    }

    private void goBack() {
        if (searching) showSearch(false);
        else if (tab != 0) switchTab(0);
        else if (!genre.isEmpty() || !region.isEmpty()) {
            genre = region = province = "";
            refresh();
        } else finish();
    }

    // Layout helpers keep icon drawing, screen density and accessible labels consistent.
    private int dp(float n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private LinearLayout line(boolean vertical) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        l.setGravity(vertical ? Gravity.START : Gravity.CENTER_VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w > 0 ? dp(w) : w, h > 0 ? dp(h) : h, weight);
    }

    private void add(LinearLayout l, View v, int w, int h) {
        l.addView(v, lp(w, h, 0));
    }

    private void flex(LinearLayout l, View v) {
        l.addView(v, lp(0, MATCH_PARENT, 1));
    }

    private void space(LinearLayout l, int width) {
        add(l, new Space(this), width, 1);
    }

    private TextView label(String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(radius));
        gd.setColor(color);
        return gd;
    }

    private void touch(View v, String description, Runnable click) {
        v.setClickable(true);
        v.setFocusable(true);
        if (description != null) v.setContentDescription(description);
        v.setForeground(
                new RippleDrawable(
                        ColorStateList.valueOf(0x24296668), null, shape(Color.WHITE, 22)));
        v.setOnClickListener(x -> click.run());
    }

    private Icon button(Glyph glyph, int tint, int size, String description, Runnable click) {
        Icon icon = new Icon(this, glyph, tint, size);
        touch(icon, description, click);
        return icon;
    }

    private void buildUi() {
        root = new LinearLayout(this) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                // The IME can leave less than two rows in landscape or split screen.
                int usable = MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom();
                if (compactBar != null && section != null) {
                    boolean mini = (compact || searching) && (!searching || usable >= dp(260));
                    compactBar.setVisibility(mini ? VISIBLE : GONE);
                    section.setVisibility(searching && usable < dp(198) ? GONE : VISIBLE);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PAPER);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener(
                    (v, insets) -> {
                        Insets bars =
                                insets.getInsets(
                                        WindowInsets.Type.systemBars()
                                                | WindowInsets.Type.displayCutout()
                                                | WindowInsets.Type.ime());
                        int side = Math.max(0, (v.getWidth() - dp(720)) / 2);
                        v.setPadding(
                                Math.max(bars.left, side),
                                bars.top,
                                Math.max(bars.right, side),
                                bars.bottom);
                        return insets;
                    });
        }
        var config = getResources().getConfiguration();
        compact = config.screenHeightDp < 585;
        boolean landscape = compact && config.screenWidthDp >= 510;
        setContentView(root);
        buildHeader();
        buildPlayer();
        section = line(!landscape);
        add(root, section, MATCH_PARENT, WRAP_CONTENT);
        buildFilters();
        LinearLayout head = line(false);
        head.setPadding(dp(landscape ? 4 : 17), 0, dp(12), 0);
        heading = label(getString(R.string.discover_title), 19, INK, true);
        heading.setMaxWidth(dp(Math.max(94, config.screenWidthDp - 170)));
        heading.setAutoSizeTextTypeUniformWithConfiguration(12, 19, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        add(head, heading, WRAP_CONTENT, MATCH_PARENT);
        space(head, 9);
        count = label("", 12, MUTED, false);
        if (landscape) add(head, count, WRAP_CONTENT, MATCH_PARENT);
        else flex(head, count);
        LinearLayout right = line(false);
        actionIcon = new Icon(this, SHUFFLE, ACCENT, 16);
        add(right, actionIcon, 21, MATCH_PARENT);
        space(right, 3);
        actionText = label(getString(R.string.shuffle), 13, ACCENT, true);
        if (config.screenWidthDp < 340 || config.fontScale > 1.3f) actionText.setVisibility(View.GONE);
        add(right, actionText, WRAP_CONTENT, MATCH_PARENT);
        right.setPadding(dp(5), 0, dp(6), 0);
        action = right;
        touch(right, null, this::sectionAction);
        add(head, right, WRAP_CONTENT, 43);
        add(section, head, landscape ? WRAP_CONTENT : MATCH_PARENT, 43);
        if (landscape) {
            heading.setVisibility(View.GONE);
            filters.setLayoutParams(lp(0, 46, 1));
            section.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        }

        FrameLayout body = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(0x0c0b3737));
        list.setVerticalScrollBarEnabled(false);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> listen(((Row) view).station));
        list.setOnItemLongClickListener(
                (parent, view, pos, id) -> {
                    details(((Row) view).station);
                    return true;
                });
        list.setOnScrollListener(
                new AbsListView.OnScrollListener() {
                    public void onScrollStateChanged(AbsListView view, int state) {
                        if (state == SCROLL_STATE_TOUCH_SCROLL) {
                            restoreIndex = -1;
                            if (searching) keyboard(false);
                        }
                    }

                    public void onScroll(AbsListView v, int first, int visible, int total) {
                        if (tab == 0
                                && hasMore
                                && !loading
                                && total > 0
                                && first + visible + 10 >= total)
                            main.post(
                                    () -> {
                                        if (tab == 0 && hasMore && !loading && !searchPending) loadPage();
                                    });
                    }
                });
        empty = label("", 15, MUTED, false);
        empty.setSingleLine(false);
        empty.setGravity(Gravity.CENTER);
        empty.setLineSpacing(dp(5), 1f);
        empty.setPadding(dp(24), 0, dp(24), 0);
        body.addView(list);
        body.addView(empty);
        list.setEmptyView(empty);
        root.addView(body, lp(MATCH_PARENT, 0, 1));
        View rule = new View(this);
        rule.setBackgroundColor(0xffe4e7df);
        root.addView(rule, new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        nav = line(false);
        Glyph[] icons = {GLOBE, LIKE, HISTORY, RADIO};
        for (int i = 0; i < 4; i++) {
            LinearLayout slot = line(!landscape);
            slot.setGravity(Gravity.CENTER);
            tabIcons[i] = new Icon(this, icons[i], MUTED, 22);
            add(slot, tabIcons[i], 38, 29);
            tabTitles[i] = label(tabs[i], 11.5f, MUTED, true);
            add(slot, tabTitles[i], WRAP_CONTENT, landscape ? MATCH_PARENT : 19);
            int index = i;
            touch(slot, tabs[i], () -> switchTab(index));
            flex(nav, slot);
        }
        add(root, nav, MATCH_PARENT, landscape ? 45 : compact ? 56 : 66);
    }

    private TextView brandLabel(String text, int size, int color, int minDp) {
        TextView name = label(text, size, color, true);
        // Fit against the actual column width, including when the window is resized.
        name.setHorizontallyScrolling(false);
        name.setEllipsize(null);
        name.setAutoSizeTextTypeUniformWithConfiguration(
                dp(minDp), Math.max(dp(minDp) + 1, Math.round(name.getTextSize())), 1,
                android.util.TypedValue.COMPLEX_UNIT_PX);
        return name;
    }

    private void buildHeader() {
        toolbar = line(false);
        toolbar.setPadding(dp(19), 0, dp(8), 0);
        Icon brand = button(BRAND, INK, 28, getString(R.string.about), this::about);
        add(toolbar, brand, 32, MATCH_PARENT);
        space(toolbar, 8);
        boolean chinese = getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh");
        LinearLayout wordmark = line(true);
        wordmark.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        flex(toolbar, wordmark);
        touch(wordmark, getString(R.string.about), this::about);
        TextView logo = brandLabel(getString(R.string.app_name), 23, INK, 10);
        add(wordmark, logo, MATCH_PARENT, chinese ? 31 : MATCH_PARENT);
        if (chinese) {
            TextView english = brandLabel("WanderDial", 12, 0xff4f706d, 8);
            english.setLetterSpacing(.05f);
            add(wordmark, english, MATCH_PARENT, 16);
        }
        add(toolbar, button(SEARCH, INK, 23, getString(R.string.search), () -> showSearch(true)), 46, 46);
        FrameLayout timerContainer = new FrameLayout(this);
        timerIcon = new Icon(this, TIMER, INK, 23);
        timerContainer.addView(timerIcon);
        timerLabel = label("", 10, ACCENT, true);
        timerLabel.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        timerContainer.addView(timerLabel);
        touch(timerContainer, getString(R.string.sleep), this::timerDialog);
        add(toolbar, timerContainer, 46, 54);
        add(toolbar, button(PLUS, INK, 24, getString(R.string.add_station), this::addMenu), 46, 46);
        add(root, toolbar, MATCH_PARENT, compact ? 50 : 64);

        searchBar = line(false);
        searchBar.setPadding(dp(4), 0, dp(10), 0);
        add(searchBar, button(BACK, INK, 24, getString(R.string.exit_search), () -> showSearch(false)), 45, 48);
        search = new EditText(this);
        search.setTextSize(16);
        search.setTextColor(INK);
        search.setHintTextColor(MUTED);
        search.setHint(getString(R.string.search_hint));
        search.setSingleLine(true);
        search.setFilters(new InputFilter[]{new InputFilter.LengthFilter(220)});
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setPadding(dp(16), 0, dp(12), 0);
        search.setBackground(shape(0xffebeee8, 22));
        search.setOnEditorActionListener(
                (v, a, e) -> {
                    flushSearch();
                    keyboard(false);
                    return true;
                });
        search.addTextChangedListener(
                new TextWatcher() {
                    public void beforeTextChanged(
                            CharSequence s, int start, int count, int after) {}

                    public void onTextChanged(CharSequence s, int start, int before, int count) {}

                    public void afterTextChanged(Editable s) {
                        query = s.toString().trim().toLowerCase(Locale.ROOT);
                        searchPending = true;
                        cancelNavigation();
                        generation++;
                        main.removeCallbacks(delayedRefresh);
                        main.postDelayed(delayedRefresh, 220);
                    }
                });
        searchBar.addView(search, lp(0, 43, 1));
        add(searchBar, button(CLOSE, MUTED, 20, getString(R.string.clear_search), () -> search.setText("")), 44, 46);
        add(root, searchBar, MATCH_PARENT, 60);
        searchBar.setVisibility(View.GONE);
    }

    private Icon streamButton() {
        return button(SWITCH_STREAM, CREAM, 22, getString(R.string.select_source), this::chooseStream);
    }

    private void buildPlayer() {
        hero = new FrameLayout(this);
        hero.addView(new Landscape(this));
        heroContent = line(true);
        boolean narrow = getResources().getConfiguration().screenWidthDp < 360;
        heroContent.setPadding(dp(narrow ? 12 : 19), dp(14), dp(12), dp(13));
        LinearLayout top = line(false);
        dot = new View(this);
        dot.setBackground(shape(ORANGE, 5));
        add(top, dot, 7, 7);
        space(top, 7);
        status = label(getString(R.string.ready), 12, CREAM, true);
        flex(top, status);
        add(heroContent, top, MATCH_PARENT, 22);
        title = label(getString(R.string.app_name), 26, CREAM, true);
        title.setAutoSizeTextTypeUniformWithConfiguration(
                16, 26, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        add(heroContent, title, MATCH_PARENT, 42);
        title.setPadding(0, 0, dp(76), 0);
        subtitle = label("", 13, 0xffd0e1d8, false);
        subtitle.setPadding(0, 0, dp(43), 0);
        add(heroContent, subtitle, MATCH_PARENT, 24);
        touch(title, getString(R.string.details), () -> details(selected));
        heroContent.addView(new Space(this), lp(1, 0, 1));
        LinearLayout controls = line(false);
        int stepWidth = narrow ? 35 : 39;
        add(controls, button(PREV, CREAM, 22, getString(R.string.previous), () -> step(-1)), stepWidth, 48);
        space(controls, narrow ? 0 : 10);
        toggle = button(PLAY, INK, 26, getString(R.string.play), this::togglePlay);
        toggle.setBackground(shape(ORANGE, 30));
        add(controls, toggle, 56, 56);
        space(controls, narrow ? 0 : 10);
        add(controls, button(NEXT, CREAM, 22, getString(R.string.next), () -> step(1)), stepWidth, 48);
        flex(controls, new Space(this));
        heart = button(LIKE, CREAM, 23, getString(R.string.favorite), () -> like(selected));
        int actionWidth = narrow ? 38 : 44;
        add(controls, heart, actionWidth, 48);
        streams = streamButton();
        add(controls, streams, actionWidth, 48);
        add(controls, button(MORE, CREAM, 21, getString(R.string.stream_details), () -> details(selected)), actionWidth, 48);
        add(heroContent, controls, MATCH_PARENT, 58);
        hero.addView(heroContent);
        LinearLayout.LayoutParams card = lp(MATCH_PARENT, 185, 0);
        card.setMargins(dp(narrow ? 10 : 16), 0, dp(narrow ? 10 : 16), dp(6));
        root.addView(hero, card);

        compactBar = line(false);
        compactBar.setPadding(dp(12), 0, dp(5), 0);
        compactBar.setBackground(shape(INK, 16));
        compactTitle = label("", 15, CREAM, true);
        flex(compactBar, compactTitle);
        touch(compactTitle, null, () -> details(selected));
        compactStreams = streamButton();
        add(compactBar, compactStreams, 44, 48);
        compactToggle = button(PLAY, ORANGE, 21, getString(R.string.play), this::togglePlay);
        add(compactBar, compactToggle, 48, 48);
        add(compactBar, button(NEXT, CREAM, 19, getString(R.string.next), () -> step(1)), 42, 48);
        LinearLayout.LayoutParams mini = lp(MATCH_PARENT, 52, 0);
        mini.setMargins(dp(15), 0, dp(15), dp(2));
        root.addView(compactBar, mini);
        hero.setVisibility(compact ? View.GONE : View.VISIBLE);
        compactBar.setVisibility(compact ? View.VISIBLE : View.GONE);
    }

    private void buildFilters() {
        filters = new HorizontalScrollView(this);
        filters.setHorizontalScrollBarEnabled(false);
        LinearLayout row = line(false);
        row.setPadding(dp(17), 0, dp(10), 0);
        LinearLayout picker = line(false);
        picker.setBackground(shape(0xffe8ebe4, 19));
        space(picker, 12);
        regionTitle = label(getString(R.string.world), 13, INK, true);
        regionTitle.setMaxWidth(dp(160));
        add(picker, regionTitle, WRAP_CONTENT, 35);
        space(picker, 4);
        add(picker, new Icon(this, DOWN, INK, 15), 16, 34);
        space(picker, 9);
        touch(picker, null, this::regions);
        add(row, picker, WRAP_CONTENT, 35);
        for (String s : genres) {
            space(row, 8);
            TextView chip = label(Language.display(this, s), 13, INK, false);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(15), 0, dp(15), 0);
            touch(
                    chip,
                    null,
                    () -> {
                        genre = s.equals("全部") ? "" : s;
                        tabPositions[0] = null;
                        refresh();
                    });
            chips.add(chip);
            add(row, chip, WRAP_CONTENT, 35);
        }
        filters.addView(row, new FrameLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT));
        add(section, filters, MATCH_PARENT, compact ? 46 : 55);
    }

    private void keyboard(boolean show) {
        InputMethodManager im = getSystemService(InputMethodManager.class);
        if (show) {
            search.requestFocus();
            search.post(() -> im.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT));
        } else im.hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    private void flushSearch() {
        if (searchPending) refresh();
    }

    private void showSearch(boolean show) {
        if (show && !searching) saveTabPosition();
        searching = show;
        toolbar.setVisibility(show ? View.GONE : View.VISIBLE);
        searchBar.setVisibility(show ? View.VISIBLE : View.GONE);
        boolean small = compact || show;
        hero.setVisibility(small ? View.GONE : View.VISIBLE);
        compactBar.setVisibility(small ? View.VISIBLE : View.GONE);
        nav.setVisibility(show ? View.GONE : View.VISIBLE);
        if (!show) search.setText("");
        keyboard(show);
        restoreTabPosition();
    }

    private void switchTab(int index) {
        if (!searching && tab != index) saveTabPosition();
        if (tab == index) tabPositions[index] = null;
        tab = index;
        if (searching) showSearch(false);
        else restoreTabPosition();
    }

    private void saveTabPosition() {
        if (restoreIndex < 0) rememberPosition();
        tabPositions[tab] = restoreIndex < 0 ? null : new Position(restoreIndex, restoreTop, restoreId);
        restoreIndex = -1;
    }

    private void restoreTabPosition() {
        Position position = tabPositions[tab];
        if (position != null) {
            restoreIndex = position.index;
            restoreTop = position.top;
            restoreId = position.id;
        }
        refresh(position != null);
    }

    private boolean unfiltered() {
        return region.isEmpty() && province.isEmpty() && genre.isEmpty() && query.isEmpty();
    }

    private void rememberPosition() {
        int first = list.getFirstVisiblePosition();
        if (first < 0 || first >= rows.size() || list.getChildCount() == 0) return;
        restoreIndex = first;
        restoreTop = list.getChildAt(0).getTop() - list.getPaddingTop();
        restoreId = rows.get(first).id();
    }

    private void restorePosition() {
        if (restoreIndex < 0 || loading || rows.isEmpty()) return;
        if (tab == 0 && !ready && restoreIndex >= rows.size()) return;
        if (hasMore && restoreIndex + 10 >= rows.size()) {
            loadPage();
            return;
        }
        int pos = Math.min(restoreIndex, rows.size() - 1);
        if (restoreIndex > 0 && !rows.get(pos).id().equals(restoreId)) {
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).id().equals(restoreId)) {
                    pos = i;
                    break;
                }
            }
        }
        list.setSelectionFromTop(pos, restoreTop);
        restoreIndex = -1;
    }

    private void refresh() {
        refresh(false);
    }

    private void refresh(boolean preservePosition) {
        if (!preservePosition) restoreIndex = -1;
        else if (restoreIndex < 0) rememberPosition();
        cancelNavigation();
        main.removeCallbacks(delayedRefresh);
        searchPending = false;
        generation++;
        hasMore = false;
        loading = false;
        rows.clear();
        for (int i = 0; i < tabs.length; i++) {
            int tint = tab == i ? ACCENT : MUTED;
            tabIcons[i].set(tabIcons[i].glyph, tint);
            tabTitles[i].setTextColor(tint);
            ((View) tabIcons[i].getParent()).setSelected(tab == i);
        }
        filters.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        regionTitle.setText(
                !province.isEmpty() ? Language.area(this, province) : region.isEmpty() ? getString(R.string.world) : Language.country(this, region));
        for (int i = 0; i < chips.size(); i++) {
            boolean on = i == 0 ? genre.isEmpty() : genre.equals(genres[i]);
            TextView t = chips.get(i);
            t.setSelected(on);
            t.setTextColor(on ? CREAM : INK);
            t.setBackground(shape(on ? INK : 0xffebece6, 20));
        }
        heading.setText(searching ? getString(R.string.search_results) : new String[] {getString(R.string.discover_title), getString(R.string.favorites_title), getString(R.string.recent_title), getString(R.string.custom_title)}[tab]);
        count.setText("");
        actionIcon.set(new Glyph[] {SHUFFLE, SHUFFLE, CLOSE, PLUS}[tab], ACCENT);
        actionText.setText(new String[] {getString(R.string.shuffle), getString(R.string.shuffle), getString(R.string.clear), getString(R.string.add)}[tab]);
        action.setContentDescription(actionText.getText());
        action.setVisibility(searching && tab == 2 ? View.GONE : View.VISIBLE);
        empty.setText(getString(R.string.loading));
        empty.setOnClickListener(null);
        empty.setClickable(false);
        if (tab == 0) {
            if (catalogFailed) {
                empty.setText(R.string.catalog_retry);
                empty.setOnClickListener(v -> {
                    catalogFailed = false;
                    refresh();
                    openCatalog();
                });
            }
            if (ready) {
                if (genre.isEmpty() && query.isEmpty()) {
                    Integer n =
                            !province.isEmpty()
                                    ? catalog.provinces.get(province)
                                    : !region.isEmpty()
                                            ? catalog.regions.get(region)
                                            : Integer.valueOf(catalog.count);
                    if (n != null) count.setText(String.format(Locale.US, "%,d", n));
                }
                    if (!unfiltered()) loadPage();
            }
            if (unfiltered() && !firstPage.isEmpty()) {
                rows.addAll(firstPage.subList(0, Math.min(firstPage.size(), Catalog.PAGE)));
                hasMore = ready && firstPage.size() > Catalog.PAGE;
                if (!ready) count.setText(R.string.starter_loading);
            }
        } else {
            List<Station> source =
                    tab == 1 ? library.stars : tab == 2 ? library.recent : library.added;
            List<StationSearch.Term> terms = StationSearch.terms(query);
            for (Station s : source) if (s.matches(terms)) rows.add(s);
            count.setText(String.valueOf(rows.size()));
            if (rows.isEmpty() && !query.isEmpty()) showNoMatches();
            else empty.setText(tab == 1 ? R.string.empty_favorites
                    : tab == 2 ? R.string.empty_recent : R.string.empty_custom);
        }
        updatePlayer();
        list.setSelection(0);
        restorePosition();
    }

    private void showNoMatches() {
        boolean filtered = tab == 0 && (!region.isEmpty() || !genre.isEmpty() || !province.isEmpty());
        String label = getString(filtered ? R.string.reset_filters : R.string.clear_search);
        String message = getString(R.string.no_hits) + "\n\n";
        SpannableString text = new SpannableString(message + label);
        text.setSpan(new android.text.style.ForegroundColorSpan(ACCENT), message.length(),
                text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        empty.setText(text);
        empty.setOnClickListener(v -> {
            if (filtered) {
                region = province = genre = "";
                tabPositions[0] = null;
                filters.scrollTo(0, 0);
                refresh();
            } else {
                search.setText("");
                flushSearch();
            }
        });
    }

    private void loadPage() {
        loading = true;
        int token = generation, offset = rows.size();
        // Restore deep lists in bounded batches instead of rescanning each filter 80 rows at a time.
        int limit = Math.max(Catalog.PAGE, Math.min(10 * Catalog.PAGE, restoreIndex - offset + Catalog.PAGE));
        String cc = region, area = province, type = genre, term = query;
        io.execute(
                () -> {
                    try {
                        List<Station> result =
                                catalog.page(cc, area, type, term, offset, limit);
                        main.post(
                                () -> {
                                    if (closed || token != generation) return;
                                    loading = false;
                                    hasMore = result.size() > limit;
                                    rows.addAll(result.subList(0, Math.min(result.size(), limit)));
                                    if (rows.isEmpty()) showNoMatches();
                                    adapter.notifyDataSetChanged();
                                    restorePosition();
                                });
                    } catch (Exception e) {
                        main.post(
                                () -> {
                                    if (closed || token != generation) return;
                                    loading = false;
                                    hasMore = false;
                                    empty.setText(getString(R.string.catalog_error));
                                    toast(getString(R.string.load_error));
                                });
                    }
                });
    }

    private void sectionAction() {
        flushSearch();
        if (tab == 3) addMenu();
        else if (tab == 2) {
            if (library.recent.isEmpty()) return;
            new AlertDialog.Builder(this)
                    .setTitle(getString(R.string.clear_history))
                    .setMessage(getString(R.string.keep_favorites))
                    .setNegativeButton(getString(R.string.cancel), null)
                    .setPositiveButton(
                            getString(R.string.clear),
                            (d, w) -> {
                                library.clearRecent();
                                refresh();
                            })
                    .show();
        } else if (tab == 0 && ready) {
            cancelNavigation();
            seekStation(selected, 0);
        } else if (!rows.isEmpty()) {
            int pos = new Random().nextInt(rows.size());
            if (selected != null && rows.size() > 1 && selected.id().equals(rows.get(pos).id()))
                pos = (pos + 1) % rows.size();
            listen(rows.get(pos));
        }
        else toast(getString(tab == 0 ? R.string.catalog_loading : R.string.first_favorite));
    }

    private void updatePlayer() {
        if (closed) return;
        boolean has = service != null && service.station != null;
        if (has) selected = service.station;
        if (selected != null) {
            boolean on = has && service.active();
            int which = has ? service.source : library.preferred(selected);
            int total = selected.sources.length();
            Station available = has ? service.availableStation() : selected;
            String sourceLabel = available != selected ? getString(R.string.select_source)
                    : getString(total > 1 ? R.string.switch_source : R.string.only_source, which + 1, total);
            if (!sourceLabel.equals(streams.getContentDescription())) {
                streams.setContentDescription(sourceLabel);
                streams.setTooltipText(sourceLabel);
                compactStreams.setContentDescription(sourceLabel);
                compactStreams.setTooltipText(sourceLabel);
            }
            if (sourceDialog != null) {
                if (sourceStation != available) sourceDialog.dismiss();
                else if (available == selected) sourceDialog.getListView().setItemChecked(which, true);
            }
            String name = selected.name;
            int split = name.indexOf(' ');
            String prefix = "";
            if (name.startsWith("CNR-") && split > 0) {
                prefix = name.substring(0, split) + "  ·  ";
                name = name.substring(split + 1);
            }
            title.setText(name);
            title.setContentDescription(getString(R.string.details_label, selected.name));
            compactTitle.setText(
                    has && service.error != null
                            ? getString(R.string.failed_station, selected.name)
                            : selected.name);
            String state = getString(has ? service.status() : R.string.ready);
            String quality = Language.display(this, selected.quality(which));
            status.setText(total > 1 && selected == available
                    ? getString(R.string.stream_status_multi, state, which + 1, total, quality)
                    : getString(R.string.stream_status, state, quality));
            dot.setBackground(shape(has && service.playing() ? 0xff7be2ad : ORANGE, 5));
            subtitle.setText(
                    has && service.error != null
                            ? getString(service.error)
                            : prefix + Language.region(this, selected) + "  ·  " + Language.display(this, selected.genre));
            toggle.set(on ? PAUSE : PLAY, INK);
            compactToggle.set(on ? PAUSE : PLAY, ORANGE);
            toggle.setContentDescription(on ? getString(R.string.pause) : getString(R.string.play));
            compactToggle.setContentDescription(on ? getString(R.string.pause) : getString(R.string.play));
            boolean star = library.liked(selected);
            heart.set(star ? STARRED : LIKE, star ? ORANGE : CREAM);
            heart.setContentDescription(star ? getString(R.string.unfavorite) : getString(R.string.favorite));
        }
        if (failureDialog != null && (!has || service.error == null)) failureDialog.dismiss();
        showPendingFailure();
        updateTimer();
        adapter.notifyDataSetChanged();
    }

    private void listen(Station station) {
        cancelNavigation();
        if (service != null && service.active() && service.station != null
                && service.station.id().equals(station.id())) return;
        play(station, library.preferred(station));
    }

    private void play(Station station, int source) {
        cancelNavigation();
        if (station == null) return;
        selected = station;
        if (service == null) {
            pendingUrl = station.url(source);
            if (!bound) toast(getString(R.string.service_error));
            return;
        }
        pendingUrl = null;
        service.tune(station, source);
        // Keep the displayed history stable while stepping through it.
        updatePlayer();
    }

    private void togglePlay() {
        cancelNavigation();
        if (service != null && service.active()) service.pause();
        else if (selected != null)
            play(
                    selected,
                    service == null || service.station == null ? library.preferred(selected)
                            : service.error == null ? service.source : 0);
    }

    private void cancelNavigation() {
        navigation++;
        queuedSteps = 0;
        seekingStation = false;
    }

    private void seekStation(Station anchor, int direction) {
        int request = ++navigation;
        seekingStation = true;
        boolean startedPlaying = service != null && service.active();
        String cc = region, area = province, type = genre, term = query;
        Catalog db = catalog;
        io.execute(() -> {
            try {
                Station next = direction == 0 ? db.shuffle(cc, area, type, term, anchor)
                        : db.neighbor(cc, area, type, term, anchor, direction);
                main.post(() -> {
                    if (closed || request != navigation) return;
                    seekingStation = false;
                    if (service != null && (service.expireTimer() || (startedPlaying && !service.active()))) {
                        cancelNavigation();
                        return;
                    }
                    if (next == null) {
                        queuedSteps = 0;
                        toast(getString(R.string.empty));
                    } else if (queuedSteps != 0) {
                        int by = Integer.signum(queuedSteps);
                        queuedSteps -= by;
                        seekStation(next, by);
                    } else {
                        listen(next);
                        for (int i = 0; i < rows.size(); i++) {
                            if (next.id().equals(rows.get(i).id())) {
                                list.smoothScrollToPosition(i);
                                break;
                            }
                        }
                    }
                });
            } catch (Exception e) {
                main.post(() -> {
                    if (closed || request != navigation) return;
                    cancelNavigation();
                    toast(getString(R.string.no_streams));
                });
            }
        });
    }

    private void step(int direction) {
        flushSearch();
        if (seekingStation) {
            queuedSteps += direction;
            return;
        }
        List<Station> queue = rows;
        if (queue.isEmpty()) {
            if (tab == 0 && ready && loading) {
                seekStation(selected, direction);
                return;
            }
            toast(getString(R.string.empty));
            return;
        }
        int index = -1;
        for (int i = 0; i < queue.size(); i++)
            if (selected != null && selected.id().equals(queue.get(i).id())) {
                index = i;
                break;
            }
        if (tab == 0 && (hasMore || loading)
                && (index < 0 || index + direction < 0 || index + direction >= queue.size())) {
            seekStation(selected, direction);
            return;
        }
        int next =
                index < 0
                        ? (direction > 0 ? 0 : queue.size() - 1)
                        : Math.floorMod(index + direction, queue.size());
        listen(queue.get(next));
        list.smoothScrollToPosition(next);
    }

    private void like(Station station) {
        if (station == null) return;
        library.like(station);
        if (tab == 1) refresh(true);
        else updatePlayer();
    }

    private final Runnable timerTick = () -> {
        if (service != null && !service.expireTimer()) updateTimer();
    };

    private void updateTimer() {
        main.removeCallbacks(timerTick);
        long remaining = service == null ? 0 : service.deadline - SystemClock.elapsedRealtime();
        if (remaining > 0) main.postDelayed(timerTick, (remaining - 1) % 60000 + 1);
        timerIcon.set(TIMER, remaining > 0 ? ACCENT : INK);
        String text = remaining > 0 ? getString(R.string.minutes, (remaining + 59999) / 60000) : "";
        if (!text.contentEquals(timerLabel.getText())) timerLabel.setText(text);
        ((View) timerIcon.getParent()).setContentDescription(remaining > 0
                ? getString(R.string.remaining, (remaining + 59999) / 60000) : getString(R.string.sleep));
    }

    private void timerDialog() {
        if (service == null) return;
        int[] minutes = {15, 30, 45, 60, 90, 120};
        List<String> labels = new ArrayList<>(Arrays.asList(getResources().getStringArray(R.array.timer_choices)));
        labels.add(getString(R.string.custom_timer));
        long remaining = Math.max(0, service.deadline - SystemClock.elapsedRealtime());
        boolean extend = remaining > 0 && remaining <= 225 * 60000L;
        if (extend) labels.add(getString(R.string.timer_extend));
        if (remaining > 0) labels.add(getString(R.string.timer_cancel));
        String info = remaining == 0 ? getString(R.string.sleep) : getString(R.string.remaining, (remaining + 59999) / 60000);
        new AlertDialog.Builder(this)
                .setTitle(info)
                .setItems(
                        labels.toArray(new String[0]),
                        (d, i) -> {
                            if (service == null) return;
                            if (i < minutes.length) setTimer(minutes[i]);
                            else if (i == minutes.length) customTimer();
                            else if (extend && i == minutes.length + 1) {
                                if (service.extendTimer()) toast(getString(R.string.remaining,
                                        (service.deadline - SystemClock.elapsedRealtime() + 59999) / 60000));
                            } else setTimer(0);
                        })
                .show();
    }

    private void setTimer(int minutes) {
        if (service == null) return;
        service.timer(minutes);
        toast(minutes == 0 ? getString(R.string.timer_off) :
                getString(R.string.timer_set, getString(R.string.minutes, minutes)));
    }

    private void customTimer() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setHint(R.string.timer_range);
        LinearLayout box = line(true);
        box.setPadding(dp(22), dp(12), dp(22), 0);
        add(box, input, MATCH_PARENT, 55);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.custom_timer).setView(box)
                .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.ok, null).show();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
            int minutes = 0;
            try {
                minutes = Integer.parseInt(input.getText().toString().trim());
            } catch (NumberFormatException ignored) { }
            if (minutes < 1 || minutes > 240) {
                input.setError(getString(R.string.timer_range));
                return;
            }
            setTimer(minutes);
            dialog.dismiss();
        });
    }

    private void regions() {
        if (!ready) {
            toast(getString(R.string.catalog_loading));
            return;
        }
        List<String> codes = new ArrayList<>(catalog.regions.keySet());
        List<String> pinned =
                Arrays.asList(
                        "CN", "HK", "MO", "TW", "US", "GB", "JP", "KR", "FR", "DE", "CA", "AU");
        codes.sort(
                Comparator.comparingInt(
                        k -> pinned.contains(k) ? pinned.indexOf(k) : pinned.size()));
        codes.add(0, "");
        List<String> texts = new ArrayList<>();
        texts.add(getString(R.string.world) + "    " + catalog.count);
        for (int i = 1; i < codes.size(); i++) {
            String key = codes.get(i);
            texts.add(
                    Language.country(this, key)
                            + "   "
                            + key
                            + "   ·   "
                            + catalog.regions.get(key)
                            + ("CN".equals(key) ? "    ›" : ""));
        }
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.countries))
                .setItems(
                        texts.toArray(new String[0]),
                        (d, i) -> {
                            String next = codes.get(i);
                            if ("CN".equals(next)) provinces();
                            else {
                                region = next;
                                province = "";
                                tabPositions[0] = null;
                                refresh();
                            }
                        })
                .show();
    }

    private void provinces() {
        ArrayList<String> areas = new ArrayList<>(catalog.provinces.keySet());
        areas.add(0, "");
        String[] choices = new String[areas.size()];
        choices[0] = getString(R.string.all_china);
        for (int i = 1; i < areas.size(); i++)
            choices[i] = Language.area(this, areas.get(i)) + "   ·   " + catalog.provinces.get(areas.get(i));
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.select_area))
                .setItems(
                        choices,
                        (d, i) -> {
                            region = "CN";
                            province = areas.get(i);
                            tabPositions[0] = null;
                            refresh();
                        })
                .show();
    }

    private String streamLabel(Station station, int i) {
        Uri u = Uri.parse(station.url(i));
        return (i == 0 ? getString(R.string.primary) : getString(R.string.backup_full, i))
                + "  ·  " + Language.display(this, station.quality(i)) + "\n"
                + u.getHost() + ("http".equalsIgnoreCase(u.getScheme()) ? getString(R.string.insecure) : "");
    }

    private Button failureAction(int labelId, boolean primary, Runnable action) {
        Button b = new Button(this);
        b.setText(labelId);
        b.setAllCaps(false);
        b.setLetterSpacing(0);
        b.setPadding(dp(6), 0, dp(6), 0);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setTextColor(primary ? CREAM : INK);
        b.setStateListAnimator(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x446c9587),
                shape(primary ? 0xff103d3d : 0xffe7eee8, 14), null));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void showPendingFailure() {
        if (!resumed || closed || isFinishing() || failureDialog != null || sourceDialog != null
                || service == null || !service.failurePending || service.station == null) return;
        Station failed = service.station;
        int count = failed.sources.length();
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setTitle(R.string.unavailable);
        LinearLayout card = line(true);
        card.setPadding(dp(20), dp(20), dp(20), dp(20));
        card.setBackground(shape(PAPER, 24));
        LinearLayout header = line(false);
        Icon radio = new Icon(this, RADIO, ACCENT, 24);
        radio.setBackground(shape(0xffffe6d4, 22));
        add(header, radio, 44, 44);
        space(header, 12);
        LinearLayout labels = line(true);
        TextView heading = label(getString(R.string.unavailable), 18, INK, true);
        heading.setSingleLine(false);
        add(labels, heading, MATCH_PARENT, WRAP_CONTENT);
        TextView stationName = label(failed.name, 13, MUTED, false);
        stationName.setPadding(0, dp(3), 0, 0);
        add(labels, stationName, MATCH_PARENT, WRAP_CONTENT);
        header.addView(labels, lp(0, WRAP_CONTENT, 1));
        add(header, button(CLOSE, MUTED, 19, getString(R.string.close), dialog::dismiss), 38, 44);
        add(card, header, MATCH_PARENT, WRAP_CONTENT);

        String reason = Objects.equals(service.error, R.string.network_timeout) ? getString(R.string.network_timeout)
                : count == 1 ? getString(R.string.only_failed)
                : getString(R.string.sources_failed, getResources().getQuantityString(R.plurals.route_count, count, count));
        TextView message = label(reason, 14, 0xff496461, false);
        message.setSingleLine(false);
        message.setPadding(0, dp(16), 0, dp(18));
        message.setLineSpacing(dp(4), 1);
        add(card, message, MATCH_PARENT, WRAP_CONTENT);
        var config = getResources().getConfiguration();
        boolean stack = count > 1 && (config.screenWidthDp < 365 || config.fontScale > 1.1f);
        LinearLayout actions = line(stack);
        if (count > 1) {
            Button choose = failureAction(R.string.select_source, false, () -> {
                dialog.dismiss();
                chooseStream();
            });
            if (stack) {
                add(actions, choose, MATCH_PARENT, WRAP_CONTENT);
                add(actions, new Space(this), 1, 8);
            } else {
                flex(actions, choose);
                space(actions, 10);
            }
        }
        Button retry = failureAction(R.string.retry_playback, true, () -> {
            dialog.dismiss();
            play(failed, 0);
        });
        if (stack || count == 1) add(actions, retry, MATCH_PARENT, WRAP_CONTENT);
        else flex(actions, retry);
        add(card, actions, MATCH_PARENT, stack || count == 1 ? WRAP_CONTENT : 48);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(shape(PAPER, 24));
        scroll.setClipToOutline(true);
        scroll.addView(card);
        dialog.setContentView(scroll);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnDismissListener(d -> {
            if (failureDialog == dialog) failureDialog = null;
        });
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(.40f);
        window.setLayout(Math.min(dp(366), getResources().getDisplayMetrics().widthPixels - dp(36)), WRAP_CONTENT);
        service.failurePending = false;
        failureDialog = dialog;
        dialog.show();
    }

    private void chooseStream() {
        Station station = service != null && service.station != null ? service.availableStation() : selected;
        if (station == null || sourceDialog != null) return;
        int n = station.sources.length();
        String[] labels = new String[n];
        for (int i = 0; i < n; i++) labels[i] = (i + 1) + "  ·  " + streamLabel(station, i);
        LinearLayout header = line(true);
        header.setPadding(dp(24), dp(20), dp(20), dp(12));
        add(header, label(getString(R.string.select_source), 19, INK, true), MATCH_PARENT, WRAP_CONTENT);
        TextView hint = label(getString(n > 1 ? R.string.switch_hint : R.string.single_hint), 14, MUTED, false);
        hint.setPadding(0, dp(6), 0, 0);
        hint.setSingleLine(false);
        add(header, hint, MATCH_PARENT, WRAP_CONTENT);
        sourceStation = station;
        sourceDialog = new AlertDialog.Builder(this)
                .setCustomTitle(header)
                .setSingleChoiceItems(labels, station != selected ? -1
                                : service != null && service.station == station ? service.source : library.preferred(station),
                        (dialog, index) -> {
                            dialog.dismiss();
                            play(station, index);
                        })
                .setNegativeButton(R.string.cancel, null)
                .setOnDismissListener(dialog -> {
                    sourceDialog = null;
                    sourceStation = null;
                    showPendingFailure();
                })
                .show();
    }

    private void details(Station station) {
        if (station == null) return;
        boolean current =
                service != null
                        && service.station != null
                        && service.station.id().equals(station.id());
        int n = station.sources.length();
        List<String> options = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            boolean active = current && station.url(i).equals(service.station.url(service.source));
            options.add((active ? "●  " : "") + streamLabel(station, i));
        }
        options.add(library.liked(station) ? getString(R.string.unfavorite) : getString(R.string.save_favorite));
        if (station.code.isEmpty()) {
            options.add(getString(R.string.edit_custom));
            options.add(getString(R.string.remove_custom));
        }
        new AlertDialog.Builder(this)
                .setTitle(station.name)
                .setItems(
                        options.toArray(new String[0]),
                        (d, i) -> {
                            if (i < n) play(station, i);
                            else if (i == n) like(station);
                            else if (i == n + 1) manual(station);
                            else
                                new AlertDialog.Builder(this)
                                        .setTitle(getString(R.string.remove_confirm))
                                        .setMessage(getString(R.string.remove_info))
                                        .setNegativeButton(getString(R.string.cancel), null)
                                        .setPositiveButton(
                                                getString(R.string.remove),
                                                (dialog, b) -> {
                                                    if (selected != null
                                                            && station.id().equals(selected.id())) {
                                                        pendingUrl = null;
                                                        if (service != null && service.station != null
                                                                && station.id().equals(service.station.id())) service.forget();
                                                        selected = fallback;
                                                    }
                                                    library.remove(station);
                                                    refresh(true);
                                                })
                                        .show();
                        })
                .setNegativeButton(getString(R.string.back), null)
                .show();
    }

    private void addMenu() {
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.manage))
                .setItems(
                        new String[] {getString(R.string.manual), getString(R.string.import_list), getString(R.string.updates), getString(R.string.attribution), getString(R.string.language), getString(R.string.backup_title)},
                        (d, i) -> {
                            if (i == 0) manual(null);
                            if (i == 1) pickFile(OPEN_LIST);
                            if (i == 2) updateDialog();
                            if (i == 3) about();
                            if (i == 4) languageDialog();
                            if (i == 5) backupDialog();
                        })
                .show();
    }

    private void addCustom(List<Station> items) {
        library.add(items);
        if (selected != null && selected.code.isEmpty()) {
            for (Station item : library.added) {
                if (item.id().equals(selected.id())) {
                    if (item != selected) updateCustomSelection(selected, item);
                    break;
                }
            }
        }
        tabPositions[3] = null;
        switchTab(3);
    }

    private void updateCustomSelection(Station old, Station next) {
        if (selected == null || !selected.id().equals(old.id())) return;
        boolean moved = !old.id().equals(next.id());
        if (moved) pendingUrl = null;
        selected = next;
        if (service != null) service.editCustom(old, next);
        if (moved) toast(getString(R.string.custom_replay));
    }

    private void manual(Station existing) {
        LinearLayout form = line(true);
        form.setPadding(dp(22), dp(12), dp(22), 0);
        EditText name = new EditText(this), url = new EditText(this);
        name.setHint(getString(R.string.optional_name));
        name.setSingleLine(true);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setHint(getString(R.string.stream_hint));
        url.setSingleLine(true);
        if (existing != null) {
            name.setText(existing.name);
            url.setText(existing.url(0));
        }
        add(form, name, MATCH_PARENT, 55);
        add(form, url, MATCH_PARENT, 55);
        AlertDialog dialog =
                new AlertDialog.Builder(this)
                        .setTitle(existing == null ? R.string.add_station : R.string.edit_custom)
                        .setView(form)
                        .setNegativeButton(getString(R.string.cancel), null)
                        .setPositiveButton(getString(R.string.save), null)
                        .show();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                .setOnClickListener(
                        v -> {
                            Station item =
                                    Station.custom(
                                            name.getText().toString(), url.getText().toString());
                            if (item == null) {
                                url.setError(getString(R.string.invalid_url));
                                return;
                            }
                            if (existing == null) {
                                addCustom(Collections.singletonList(item));
                            } else {
                                if (existing.id().equals(item.id())) {
                                    item = new Station(item.name, "", existing.area, existing.genre, existing.sources);
                                }
                                if (!library.edit(existing, item)) {
                                    url.setError(getString(R.string.custom_conflict));
                                    return;
                                }
                                updateCustomSelection(existing, item);
                                refresh(true);
                            }
                            dialog.dismiss();
                        });
    }

    private void backupDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.backup_title)
                .setMessage(getString(R.string.backup_info, library.stars.size(), library.added.size()))
                .setNegativeButton(R.string.cancel, null)
                .setNeutralButton(R.string.restore_backup, (d, i) -> {
                    if (ready) pickFile(OPEN_BACKUP);
                    else toast(getString(R.string.catalog_loading));
                })
                .setPositiveButton(R.string.export_backup, (d, i) -> {
                    if (library.stars.isEmpty() && library.added.isEmpty()) {
                        toast(getString(R.string.empty_backup));
                        return;
                    }
                    Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json")
                            .putExtra(Intent.EXTRA_TITLE, "WanderDial-backup.json");
                    try {
                        startActivityForResult(save, SAVE_BACKUP);
                    } catch (ActivityNotFoundException e) {
                        toast(getString(R.string.no_files));
                    }
                })
                .show();
    }

    private void saveBackup(Uri uri) {
        List<Station> custom = new ArrayList<>(library.added), stars = new ArrayList<>(library.stars);
        io.execute(() -> {
            try {
                byte[] data = Backup.encode(custom, stars);
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException();
                    out.write(data);
                }
                main.post(() -> toast(getString(R.string.backup_saved)));
            } catch (Exception e) {
                main.post(() -> toast(getString(R.string.backup_save_error)));
            }
        });
    }

    private void readBackup(Uri uri) {
        if (!ready) {
            toast(getString(R.string.catalog_loading));
            return;
        }
        Catalog current = catalog;
        io.execute(() -> {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IOException();
                Backup backup = Backup.read(in);
                Map<String, Station> resolved = current.replacements(backup.favorites);
                main.post(() -> {
                    if (closed || isFinishing()) return;
                    if (current != catalog) toast(getString(R.string.backup_retry));
                    else previewBackup(backup, current, resolved);
                });
            } catch (Exception | StackOverflowError e) {
                // Android's JSONTokener recurses on deeply nested input.
                main.post(() -> toast(getString(R.string.bad_backup)));
            }
        });
    }

    private void previewBackup(Backup backup, Catalog current, Map<String, Station> resolved) {
        Backup.Plan plan = backup.plan(library, resolved);
        AlertDialog.Builder preview = new AlertDialog.Builder(this)
                .setTitle(R.string.restore_backup)
                .setMessage(getString(R.string.backup_preview, plan.stars.size(), plan.stations.size(),
                        plan.duplicate, plan.missing))
                .setNegativeButton(plan.empty() ? android.R.string.ok : R.string.cancel, null);
        if (!plan.empty()) preview.setPositiveButton(R.string.merge_backup, (d, i) -> {
            if (catalog != current) {
                toast(getString(R.string.backup_retry));
                return;
            }
            Backup.Plan latest = backup.plan(library, resolved);
            if (latest.stars.size() != plan.stars.size() || latest.stations.size() != plan.stations.size()) {
                previewBackup(backup, current, resolved);
                return;
            }
            library.merge(latest);
            refresh(true);
            toast(getString(R.string.backup_merged));
        });
        preview.show();
    }

    private void pickFile(int request) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
            startActivityForResult(intent, request);
            awaitingCatalog = request == OPEN_CATALOG;
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.no_files));
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == OPEN_CATALOG) awaitingCatalog = false;
        if ((request != OPEN_LIST && request != OPEN_CATALOG && request != SAVE_BACKUP && request != OPEN_BACKUP)
                || result != RESULT_OK || data == null || data.getData() == null)
            return;
        Uri uri = data.getData();
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            toast(getString(R.string.local_file));
            return;
        }
        if (request == SAVE_BACKUP) {
            saveBackup(uri);
            return;
        }
        if (request == OPEN_BACKUP) {
            readBackup(uri);
            return;
        }
        if (request == OPEN_CATALOG) {
            checkCatalog(true, uri);
            return;
        }
        io.execute(
                () -> {
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IOException();
                        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                        byte[] block = new byte[8192];
                        int n;
                        while ((n = in.read(block)) != -1) {
                            if (bytes.size() + n > 1024 * 1024) throw new Library.PlaylistError(R.string.too_large);
                            bytes.write(block, 0, n);
                        }
                        List<Station> items =
                                Library.parse(
                                        new StringReader(
                                                new String(
                                                        bytes.toByteArray(),
                                                        StandardCharsets.UTF_8)));
                        main.post(
                                () -> {
                                    if (closed || isFinishing()) return;
                                    if (items.isEmpty()) {
                                        toast(getString(R.string.no_urls));
                                        return;
                                    }
                                    new AlertDialog.Builder(this)
                                            .setTitle(getString(R.string.import_title, items.size()))
                                            .setMessage(getString(R.string.import_message))
                                            .setPositiveButton(
                                                    getString(R.string.do_import),
                                                    (d, b) -> {
                                                        addCustom(items);
                                                    })
                                            .setNegativeButton(getString(R.string.cancel), null)
                                            .show();
                                });
                    } catch (Exception e) {
                        main.post(
                                () ->
                                        toast(
                                                e instanceof Library.PlaylistError failure
                                                        ? getString(failure.messageId)
                                                        : getString(R.string.file_failed)));
                    }
                });
    }

    private void checkCatalog(boolean manual) {
        checkCatalog(manual, null);
    }

    private void checkCatalog(boolean manual, Uri file) {
        if (checking || !ready) {
            if (manual) toast(checking ? getString(R.string.checking) : getString(R.string.catalog_loading));
            return;
        }
        if (!manual) {
            if (awaitingCatalog || !updates.due(System.currentTimeMillis())) return;
            if (connectivity != null) {
                NetworkCapabilities caps = connectivity.getNetworkCapabilities(connectivity.getActiveNetwork());
                if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return;
            }
        }
        checking = true;
        if (manual) toast(getString(file == null ? R.string.checking_stations : R.string.importing_catalog));
        network.execute(() -> {
            try {
                final boolean changed;
                if (file == null) changed = updates.check(manual);
                else try (InputStream input = getContentResolver().openInputStream(file)) {
                    if (input == null) throw new IOException();
                    changed = updates.importFile(input);
                }
                main.post(() -> {
                    if (closed) return;
                    if (changed) openCatalog(true);
                    else {
                        checking = false;
                        if (manual) toast(getString(R.string.latest));
                    }
                });
            } catch (Exception e) {
                main.post(() -> {
                    checking = false;
                    if (manual) toast(getString(file == null ? R.string.check_failed : R.string.invalid_catalog));
                });
            }
        });
    }

    private void updateDialog() {
        long checked = updates.prefs.getLong("checked", 0);
        String when = checked == 0 ? getString(R.string.never) :
                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT,
                        java.text.DateFormat.SHORT, getResources().getConfiguration().getLocales().get(0)).format(new Date(checked));
        String source = updates.cached() == null ? getString(R.string.bundled) : getString(R.string.downloaded);
        String lastRoute = updates.prefs.getString("lastRoute", "");
        if (!lastRoute.isEmpty()) when += " · " + switch (lastRoute) {
            case "cdn" -> "jsDelivr";
            case "offline" -> getString(R.string.local_catalog);
            default -> "GitHub";
        };
        LinearLayout panel = line(true);
        panel.setPadding(dp(24), dp(14), dp(24), dp(4));
        TextView summary = label(getResources().getQuantityString(R.plurals.update_summary, catalog.count, source, catalog.count, when), 14, INK, false);
        summary.setSingleLine(false);
        summary.setMaxLines(16);
        summary.setLineSpacing(dp(3), 1f);
        panel.addView(summary);
        TextView routeLabel = label(getString(R.string.update_route), 14, INK, true);
        routeLabel.setPadding(0, dp(12), 0, dp(4));
        panel.addView(routeLabel);
        Spinner route = new Spinner(this);
        String[] modes = {"auto", "github", "cdn"};
        ArrayAdapter<CharSequence> choices = ArrayAdapter.createFromResource(this,
                R.array.update_routes, android.R.layout.simple_spinner_item);
        choices.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        route.setAdapter(choices);
        route.setSelection(Arrays.asList(modes).indexOf(updates.route()));
        route.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> view, View row, int position, long id) {
                updates.prefs.edit().putString("route", modes[position]).apply();
            }
            public void onNothingSelected(AdapterView<?> view) {}
        });
        route.setContentDescription(getString(R.string.update_route));
        panel.addView(route, MATCH_PARENT, dp(48));
        CheckBox toggle = new CheckBox(this);
        toggle.setText(getString(R.string.auto_update));
        toggle.setChecked(updates.auto());
        toggle.setOnCheckedChangeListener((v, value) ->
                updates.prefs.edit().putBoolean("auto", value).apply());
        panel.addView(toggle);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(panel);
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.updates))
                .setView(scroll)
                .setNeutralButton(R.string.import_catalog, (d, i) -> {
                    if (checking) toast(getString(R.string.checking));
                    else pickFile(OPEN_CATALOG);
                })
                .setNegativeButton(getString(R.string.close), null)
                .setPositiveButton(getString(R.string.check_now), (d, i) -> checkCatalog(true))
                .show();
    }

    private void about() {
        new AlertDialog.Builder(this)
                .setTitle(getString(R.string.about_title))
                .setMessage(
                        getString(R.string.about_text, BuildConfig.VERSION_NAME))
                .setNegativeButton(R.string.language_short, (d, i) -> languageDialog())
                .setNeutralButton(getString(R.string.updates), (d, i) -> updateDialog())
                .setPositiveButton(getString(R.string.ok), null)
                .show();
    }

    private void toast(String text) {
        if (!closed) Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private final class Row extends LinearLayout {
        final Cover cover = new Cover(MainActivity.this);
        final TextView name = label("", 16, INK, true), meta = label("", 12.5f, MUTED, false);
        final Icon likeIcon = new Icon(MainActivity.this, LIKE, MUTED, 21);
        final Icon wave = new Icon(MainActivity.this, WAVE, ACCENT, 18);
        Station station;

        Row() {
            super(MainActivity.this);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(20), 0, dp(9), 0);
            setLayoutParams(new AbsListView.LayoutParams(MATCH_PARENT, dp(72)));
            add(this, cover, 49, 49);
            space(this, 14);
            LinearLayout text = line(true);
            text.setGravity(Gravity.CENTER_VERTICAL);
            add(text, name, MATCH_PARENT, 26);
            add(text, meta, MATCH_PARENT, 21);
            flex(this, text);
            add(this, wave, 30, 40);
            touch(likeIcon, getString(R.string.favorite), () -> like(station));
            likeIcon.setFocusable(false);
            add(this, likeIcon, 48, 48);
        }

        void bind(Station s) {
            station = s;
            boolean on = selected != null && selected.id().equals(s.id());
            name.setText(s.name);
            name.setTextColor(on ? ACCENT : INK);
            String detail = s.sources.length() > 1
                    ? getResources().getQuantityString(R.plurals.route_count, s.sources.length(), s.sources.length()) : s.format(0);
            meta.setText(getString(R.string.station_meta, Language.region(MainActivity.this, s), Language.display(MainActivity.this, s.genre), Language.display(MainActivity.this, detail)));
            cover.seed = s.name.hashCode() & Integer.MAX_VALUE;
            if (s.name.equals("CNR-3 音乐之声")) cover.seed = 0;
            if (s.name.equals("北京交通广播")) cover.seed = 25;
            if (s.name.equals("FIP")) cover.seed = 14;
            if (s.name.equals("CNR-1 中国之声")) cover.seed = 21;
            if (s.name.equals("Jazz24")) cover.seed = 4;
            cover.invalidate();
            wave.setVisibility(on && service != null && service.playing() ? VISIBLE : GONE);
            boolean liked = library.liked(s);
            likeIcon.set(liked ? STARRED : LIKE, liked ? ACCENT : 0xff8a9a96);
            likeIcon.setContentDescription(getString(liked ? R.string.unlike_name : R.string.like_name, s.name));
        }
    }

    private final class StationAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Station getItem(int pos) {
            return rows.get(pos);
        }

        @Override
        public long getItemId(int pos) {
            return pos;
        }

        @Override
        public View getView(int pos, View view, ViewGroup parent) {
            Row row = view instanceof Row ? (Row) view : new Row();
            row.bind(getItem(pos));
            return row;
        }
    }
}
