package com.secondshow.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Zero-registration TV app. Public Cinemeta metadata + official BingeAPI embed.
 * My List and Continue Watching are stored locally on this TV.
 */
public final class MainActivity extends Activity {
    private static final String PREFS = "second_show_tv";
    private static final long LONG_BACK_MS = 750L;
    private static final String HTML_BASE = "https://app.secondshow.invalid/";
    private static final int BG = Color.rgb(7, 9, 14);
    private static final int PANEL = Color.rgb(18, 22, 31);
    private static final int PANEL_HI = Color.rgb(37, 47, 64);
    private static final int GOLD = Color.rgb(232, 190, 104);
    private static final int WHITE = Color.rgb(245, 246, 249);
    private static final int MUTED = Color.rgb(160, 170, 185);

    private final ExecutorService io = Executors.newFixedThreadPool(4);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> images = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private SharedPreferences prefs;
    private FrameLayout root;
    private LinearLayout content;
    private ScrollView contentScroll;
    private LinearLayout seasonContainer;
    private LinearLayout episodeContainer;
    private WebView playerView;
    private View fullscreenView;
    private WebChromeClient.CustomViewCallback fullscreenCallback;
    private RemotePointerView remotePointer;
    private boolean remotePointerMode;
    private boolean pointerActivatedForCurrentPress;
    private long okDownAt;
    private Runnable enablePointerRunnable;
    private float remotePointerX;
    private float remotePointerY;
    private LinearLayout playerControls;
    private TextView playerStatus;
    private TextView playPauseButton;
    private TextView playerTime;
    private boolean playerOverlayVisible = true;
    private boolean playerInteractionMode;
    private Runnable playerOverlayHideRunnable;

    private String screen = "home";
    private String returnScreen = "home";
    private MediaItem selectedItem;
    private int selectedSeason = 1;
    private String subtitleDefault = "";
    private String serverOrder = "";
    private boolean searchKeyboardActive;

    private String playerId = "";
    private String playerType = "movie";
    private String playerTitle = "";
    private int playerSeason = 1;
    private int playerEpisode = 1;
    private boolean playerReady;
    private boolean playing;
    private boolean muted;
    private boolean resumeSent;
    private double currentTime;
    private double duration;
    private double pendingResumeAt;
    private double volume = 0.8;
    private long lastProgressSave;
    private final ArrayList<PendingPlayerCommand> pendingPlayerCommands = new ArrayList<>();
    private long backDownAt;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        subtitleDefault = prefs.getString("subtitle_language", "");
        serverOrder = prefs.getString("server_order", "");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        immersive();
        renderHome();
    }

    // -------------------- Browse screens --------------------

    private void renderHome() {
        browseShell("home", "Home", "Movies and series, ready to play");
        addContinueWatching();
        addWatchlistRow();
        addCatalogRow("Popular Movies", "movie", "top", "", "");
        addCatalogRow("Featured Movies", "movie", "imdbRating", "", "");
        addCatalogRow("Popular Series", "series", "top", "", "");
        addCatalogRow("Featured Series", "series", "imdbRating", "", "");
    }

    private void renderMovies() {
        browseShell("movies", "Movies", "Find a film and press Watch");
        addCatalogRow("Popular Movies", "movie", "top", "", "");
        addCatalogRow("Top Rated Movies", "movie", "imdbRating", "", "");
        addCatalogRow("New Movies", "movie", "year", "genre", String.valueOf(java.time.Year.now().getValue()));
    }

    private void renderSeries() {
        browseShell("series", "Series", "Find a show and choose an episode");
        addCatalogRow("Popular Series", "series", "top", "", "");
        addCatalogRow("Top Rated Series", "series", "imdbRating", "", "");
        addCatalogRow("New Series", "series", "year", "genre", String.valueOf(java.time.Year.now().getValue()));
    }

    private void browseShell(String destination, String heading, String subtitle) {
        screen = destination;
        searchKeyboardActive = false;
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.HORIZONTAL);
        root.addView(shell, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setPadding(dp(16), dp(24), dp(12), dp(20));
        nav.setBackgroundColor(Color.rgb(10, 13, 20));
        shell.addView(nav, new LinearLayout.LayoutParams(dp(174), -1));
        TextView logo = text("SECOND\nSHOW", 24, GOLD, true);
        logo.setGravity(Gravity.CENTER_VERTICAL);
        logo.setPadding(dp(10), 0, 0, dp(24));
        nav.addView(logo, new LinearLayout.LayoutParams(-1, dp(88)));
        addNav(nav, "⌂   Home", "home", destination.equals("home"));
        addNav(nav, "▣   Movies", "movies", destination.equals("movies"));
        addNav(nav, "▤   Series", "series", destination.equals("series"));
        addNav(nav, "⌕   Search", "search", destination.equals("search"));
        addNav(nav, "♡   My List", "list", destination.equals("list"));
        addNav(nav, "⚙   Settings", "settings", destination.equals("settings"));
        addNav(nav, "ⓘ   About", "about", destination.equals("about"));

        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(dp(26), dp(18), dp(22), dp(12));
        shell.addView(right, new LinearLayout.LayoutParams(0, -1, 1f));
        right.addView(text(heading, 30, WHITE, true), new LinearLayout.LayoutParams(-1, dp(44)));
        right.addView(text(subtitle, 14, MUTED, false), new LinearLayout.LayoutParams(-1, dp(26)));
        contentScroll = new ScrollView(this);
        contentScroll.setFillViewport(true);
        contentScroll.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(8), 0, dp(24));
        contentScroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        right.addView(contentScroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        setContentView(root);
    }

    private void addNav(LinearLayout nav, String label, String target, boolean selected) {
        TextView button = action(label, 16);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setPadding(dp(12), 0, dp(6), 0);
        button.setBackground(round(selected ? PANEL_HI : Color.TRANSPARENT, 10));
        button.setTextColor(selected ? GOLD : WHITE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(50));
        p.bottomMargin = dp(5);
        nav.addView(button, p);
        button.setOnClickListener(v -> navigate(target));
    }

    private void navigate(String target) {
        switch (target) {
            case "home": renderHome(); break;
            case "movies": renderMovies(); break;
            case "series": renderSeries(); break;
            case "search": renderSearch(); break;
            case "list": renderMyList(); break;
            case "settings": renderSettings(); break;
            case "about": renderAbout(); break;
            default: renderHome();
        }
    }

    private void addCatalogRow(String title, String type, String catalogId,
                               String extraName, String extraValue) {
        String cacheKey = "catalog_" + type + "_" + catalogId + "_" + extraName + "_" + extraValue;
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, dp(10), 0, dp(14));
        section.addView(text(title, 20, WHITE, true), new LinearLayout.LayoutParams(-1, dp(34)));
        TextView status = text("Loading titles…", 14, MUTED, false);
        section.addView(status, new LinearLayout.LayoutParams(-1, dp(34)));
        content.addView(section);

        JSONArray cache = readCatalogCache(cacheKey);
        if (cache != null && cache.length() > 0) {
            section.removeView(status);
            fillCards(section, cache, type);
        }
        final TextView statusView = cache == null || cache.length() == 0 ? status : null;
        io.execute(() -> {
            try {
                JSONObject response = CinemetaApi.catalog(type, catalogId, extraName, extraValue);
                JSONArray metas = response.optJSONArray("metas");
                if (metas == null) metas = new JSONArray();
                prefs.edit().putString(cacheKey, metas.toString()).apply();
                JSONArray result = metas;
                runOnUiThread(() -> {
                    if (section.getParent() == null) return;
                    if (statusView != null && statusView.getParent() == section) section.removeView(statusView);
                    for (int i = section.getChildCount() - 1; i >= 1; i--) section.removeViewAt(i);
                    fillCards(section, result, type);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (section.getParent() == null) return;
                    if (statusView != null && statusView.getParent() == section) {
                        statusView.setText("Catalogue unavailable. " +
                                (cache == null || cache.length() == 0 ? "Showing built-in picks." : "Showing saved titles."));
                    }
                    if (cache == null || cache.length() == 0) {
                        JSONArray fallback = fallbackCatalog(type);
                        if (fallback.length() > 0) fillCards(section, fallback, type);
                    }
                });
            }
        });
    }

    private JSONArray readCatalogCache(String key) {
        try {
            String value = prefs.getString(key, "");
            return value.isEmpty() ? null : new JSONArray(value);
        } catch (JSONException ignored) { return null; }
    }

    private JSONArray fallbackCatalog(String type) {
        JSONArray values = new JSONArray();
        String[][] movies = {
                {"tt1375666", "Inception"}, {"tt0816692", "Interstellar"},
                {"tt0468569", "The Dark Knight"}, {"tt0133093", "The Matrix"},
                {"tt0111161", "The Shawshank Redemption"}, {"tt0109830", "Forrest Gump"},
                {"tt6751668", "Parasite"}, {"tt4154796", "Avengers: Endgame"}
        };
        String[][] series = {
                {"tt0903747", "Breaking Bad"}, {"tt0944947", "Game of Thrones"},
                {"tt4574334", "Stranger Things"}, {"tt1475582", "Sherlock"},
                {"tt3581920", "The Last of Us"}, {"tt2861424", "Rick and Morty"}
        };
        String[][] source = "series".equals(type) ? series : movies;
        for (String[] item : source) {
            JSONObject json = new JSONObject();
            try {
                json.put("id", item[0]);
                json.put("type", type);
                json.put("name", item[1]);
                values.put(json);
            } catch (JSONException ignored) { }
        }
        return values;
    }

    private void fillCards(LinearLayout parent, JSONArray values, String fallbackType) {
        if (values == null || values.length() == 0) {
            parent.addView(text("No titles found in this section.", 14, MUTED, false));
            return;
        }
        HorizontalScrollView horizontal = new HorizontalScrollView(this);
        horizontal.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        horizontal.addView(row);
        for (int i = 0; i < values.length(); i++) {
            JSONObject json = values.optJSONObject(i);
            if (json == null) continue;
            MediaItem item = MediaItem.fromJson(json, fallbackType);
            if (item.id.matches("tt[0-9]+")) row.addView(createMediaCard(item));
        }
        if (row.getChildCount() == 0) parent.addView(text("No playable titles here.", 14, MUTED, false));
        else parent.addView(horizontal, new LinearLayout.LayoutParams(-1, dp(238)));
    }

    private View createMediaCard(MediaItem item) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);
        card.setPadding(dp(5), dp(5), dp(5), dp(7));
        card.setBackground(round(PANEL, 10));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(150), dp(226));
        p.rightMargin = dp(12);
        card.setLayoutParams(p);

        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackground(round(PANEL_HI, 8));
        card.addView(poster, new LinearLayout.LayoutParams(-1, dp(174)));
        loadPoster(item.poster, poster);

        TextView name = text(item.title, 13, WHITE, true);
        name.setMaxLines(2);
        name.setPadding(dp(2), dp(6), dp(2), 0);
        card.addView(name, new LinearLayout.LayoutParams(-1, 0, 1f));
        card.setOnFocusChangeListener((v, focused) -> {
            v.setBackground(round(focused ? PANEL_HI : PANEL, 10));
            name.setTextColor(focused ? GOLD : WHITE);
            v.setScaleX(focused ? 1.04f : 1f);
            v.setScaleY(focused ? 1.04f : 1f);
        });
        card.setOnClickListener(v -> openDetails(item));
        return card;
    }

    private void loadPoster(String url, ImageView image) {
        if (url == null || url.isEmpty()) return;
        image.setTag(url);
        Bitmap cached = images.get(url);
        if (cached != null) { image.setImageBitmap(cached); return; }
        io.execute(() -> {
            try {
                byte[] bytes = CinemetaApi.downloadImage(url);
                Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (bitmap != null) {
                    images.put(url, bitmap);
                    runOnUiThread(() -> { if (url.equals(image.getTag())) image.setImageBitmap(bitmap); });
                }
            } catch (Exception ignored) { }
        });
    }

    private void renderSearch() {
        browseShell("search", "Search", "Search movies and series");
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setHint("Enter a movie or series title");
        input.setTextSize(17);
        input.setPadding(dp(14), 0, dp(14), 0);
        input.setBackground(round(PANEL, 10));
        line.addView(input, new LinearLayout.LayoutParams(0, dp(54), 1f));
        TextView go = action("Search", 16);
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(dp(130), dp(54));
        gp.leftMargin = dp(10);
        line.addView(go, gp);
        content.addView(line);
        LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        content.addView(results);

        Runnable search = () -> {
            String query = input.getText().toString().trim();
            if (query.isEmpty()) return;
            results.removeAllViews();
            results.addView(text("Searching…", 14, MUTED, false));
            io.execute(() -> {
                JSONArray movies = new JSONArray();
                JSONArray series = new JSONArray();
                String error = null;
                try {
                    JSONObject response = CinemetaApi.catalog("movie", "top", "search", query);
                    movies = response.optJSONArray("metas");
                    if (movies == null) movies = new JSONArray();
                } catch (Exception e) { error = shortError(e); }
                try {
                    JSONObject response = CinemetaApi.catalog("series", "top", "search", query);
                    series = response.optJSONArray("metas");
                    if (series == null) series = new JSONArray();
                } catch (Exception e) { if (error == null) error = shortError(e); }
                JSONArray movieFinal = movies;
                JSONArray seriesFinal = series;
                String errorFinal = error;
                runOnUiThread(() -> {
                    results.removeAllViews();
                    addSearchResults(results, "Movies", movieFinal, "movie");
                    addSearchResults(results, "Series", seriesFinal, "series");
                    if (movieFinal.length() == 0 && seriesFinal.length() == 0) {
                        results.addView(text(errorFinal == null ? "No matches found." : "Search unavailable: " + errorFinal,
                                15, MUTED, false));
                    }
                });
            });
        };
        go.setOnClickListener(v -> search.run());
        input.setOnEditorActionListener((v, actionId, event) -> { search.run(); return true; });
        searchKeyboardActive = true;
        input.requestFocus();
    }

    private void addSearchResults(LinearLayout parent, String label, JSONArray values, String type) {
        if (values == null || values.length() == 0) return;
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, dp(10), 0, dp(12));
        section.addView(text(label, 20, WHITE, true), new LinearLayout.LayoutParams(-1, dp(32)));
        fillCards(section, values, type);
        parent.addView(section);
    }

    // -------------------- Details and episodes --------------------

    private void openDetails(MediaItem item) {
        returnScreen = screen.equals("details") ? returnScreen : screen;
        selectedItem = item;
        selectedSeason = 1;
        renderDetails(item);
        if (item.description.isEmpty() || (item.isSeries() && item.episodes.isEmpty())) loadMetadata(item);
    }

    private void loadMetadata(MediaItem item) {
        String cacheKey = "meta_" + item.type + "_" + item.id;
        String cachedJson = prefs.getString(cacheKey, "");
        if (!cachedJson.isEmpty()) {
            try {
                MediaItem cached = MediaItem.fromJson(new JSONObject(cachedJson), item.type);
                if ("details".equals(screen) && selectedItem != null && selectedItem.id.equals(item.id)) {
                    selectedItem = cached;
                    renderDetails(cached);
                }
            } catch (JSONException ignored) { }
        }
        io.execute(() -> {
            try {
                JSONObject response = CinemetaApi.metadata(item.type, item.id);
                JSONObject meta = response.optJSONObject("meta");
                if (meta == null) throw new IllegalStateException("No details returned.");
                MediaItem full = MediaItem.fromJson(meta, item.type);
                prefs.edit().putString(cacheKey, meta.toString()).apply();
                runOnUiThread(() -> {
                    if ("details".equals(screen) && selectedItem != null && selectedItem.id.equals(item.id)) {
                        selectedItem = full;
                        renderDetails(full);
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if ("details".equals(screen) && selectedItem != null && selectedItem.id.equals(item.id)) {
                        if (cachedJson.isEmpty()) toast("Some title details aren't available right now.");
                    }
                });
            }
        });
    }

    private void renderDetails(MediaItem item) {
        browseShell("details", item.title, item.isSeries() ? "TV series" : "Movie");
        LinearLayout box = panel();
        content.addView(box);
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(hero);

        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackground(round(PANEL_HI, 10));
        hero.addView(poster, new LinearLayout.LayoutParams(dp(185), dp(278)));
        loadPoster(item.poster, poster);

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(22), dp(4), dp(10), dp(4));
        hero.addView(copy, new LinearLayout.LayoutParams(0, -1, 1f));
        copy.addView(text(item.title, 27, WHITE, true));
        String rating = item.rating > 0 ? String.format(Locale.US, "  ★ %.1f", item.rating) : "";
        copy.addView(text(item.releaseInfo + rating, 15, GOLD, true));
        TextView overview = text(item.description.isEmpty() ? "Loading title information…" : item.description,
                15, MUTED, false);
        overview.setGravity(Gravity.TOP);
        overview.setPadding(0, dp(12), 0, dp(12));
        copy.addView(overview);

        TextView save = action(isInWatchlist(item) ? "✓  In My List" : "+  Add to My List", 15);
        copy.addView(save, new LinearLayout.LayoutParams(dp(220), dp(48)));
        save.setOnClickListener(v -> {
            toggleWatchlist(item);
            save.setText(isInWatchlist(item) ? "✓  In My List" : "+  Add to My List");
        });

        if (!item.isSeries()) {
            TextView watch = action("▶  Watch Now", 16);
            LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(dp(220), dp(50));
            wp.topMargin = dp(9);
            copy.addView(watch, wp);
            watch.setOnClickListener(v -> launchPlayer(item, 1, 1, 0));
            WatchProgress progress = findProgress(item.id, 1, 1);
            if (progress != null && progress.position > 15) {
                TextView resume = action("↻  Resume from " + formatTime(progress.position), 14);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(dp(245), dp(46));
                rp.topMargin = dp(7);
                copy.addView(resume, rp);
                resume.setOnClickListener(v -> launchPlayer(item, 1, 1, progress.position));
            }
        } else {
            content.addView(text("Seasons and episodes", 19, WHITE, true));
            seasonContainer = new LinearLayout(this);
            seasonContainer.setOrientation(LinearLayout.VERTICAL);
            content.addView(seasonContainer);
            episodeContainer = new LinearLayout(this);
            episodeContainer.setOrientation(LinearLayout.VERTICAL);
            content.addView(episodeContainer);
            if (!item.episodes.isEmpty()) displaySeasons(item);
        }
    }

    private void displaySeasons(MediaItem item) {
        if (seasonContainer == null || episodeContainer == null) return;
        seasonContainer.removeAllViews();
        episodeContainer.removeAllViews();
        Set<Integer> seasonSet = new HashSet<>();
        for (MediaItem.Episode ep : item.episodes) if (ep.season > 0) seasonSet.add(ep.season);
        ArrayList<Integer> seasons = new ArrayList<>(seasonSet);
        Collections.sort(seasons);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        seasonContainer.addView(row);
        for (Integer season : seasons) {
            TextView button = action("Season " + season, 14);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(125), dp(44));
            p.rightMargin = dp(8);
            row.addView(button, p);
            button.setOnClickListener(v -> {
                selectedSeason = season;
                displayEpisodes(item, season);
            });
        }
        if (!seasons.isEmpty()) displayEpisodes(item, seasons.contains(selectedSeason) ? selectedSeason : seasons.get(0));
        else episodeContainer.addView(text("Episode information isn't available yet.", 14, MUTED, false));
    }

    private void displayEpisodes(MediaItem item, int season) {
        if (episodeContainer == null) return;
        episodeContainer.removeAllViews();
        episodeContainer.addView(text("Season " + season, 18, WHITE, true));
        ArrayList<MediaItem.Episode> values = new ArrayList<>();
        for (MediaItem.Episode ep : item.episodes) if (ep.season == season) values.add(ep);
        Collections.sort(values, Comparator.comparingInt(ep -> ep.number));
        for (MediaItem.Episode ep : values) {
            String label = String.format(Locale.US, "%02d   %s", ep.number,
                    ep.title.isEmpty() ? "Episode " + ep.number : ep.title);
            TextView button = action(label, 14);
            button.setGravity(Gravity.CENTER_VERTICAL);
            button.setPadding(dp(14), 0, dp(10), 0);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(48));
            p.bottomMargin = dp(5);
            episodeContainer.addView(button, p);
            WatchProgress progress = findProgress(item.id, season, ep.number);
            if (progress != null && progress.position > 15) {
                button.setText(label + "  ·  Resume");
                button.setOnClickListener(v -> launchPlayer(item, season, ep.number, progress.position));
            } else button.setOnClickListener(v -> launchPlayer(item, season, ep.number, 0));
        }
    }

    // -------------------- Local lists and resume --------------------

    private void renderMyList() {
        browseShell("list", "My List", "Saved on this TV — no account required");
        ArrayList<MediaItem> items = loadWatchlist();
        if (items.isEmpty()) {
            LinearLayout empty = panel();
            empty.addView(text("Your list is empty", 22, WHITE, true));
            empty.addView(text("Browse a movie or series and choose Add to My List. Saved titles stay on this TV.", 15, MUTED, false));
            TextView browse = action("Browse Movies", 16);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(210), dp(48));
            p.topMargin = dp(12);
            empty.addView(browse, p);
            browse.setOnClickListener(v -> renderMovies());
            content.addView(empty);
        } else fillCards(content, toMediaArray(items), "movie");
    }

    private void addWatchlistRow() {
        ArrayList<MediaItem> list = loadWatchlist();
        if (list.isEmpty()) return;
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, dp(8), 0, dp(14));
        section.addView(text("My List", 20, WHITE, true), new LinearLayout.LayoutParams(-1, dp(34)));
        fillCards(section, toMediaArray(list), "movie");
        content.addView(section);
    }

    private void addContinueWatching() {
        ArrayList<WatchProgress> values = loadProgress();
        if (values.isEmpty()) return;
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, dp(8), 0, dp(14));
        section.addView(text("Continue Watching", 20, WHITE, true), new LinearLayout.LayoutParams(-1, dp(34)));
        HorizontalScrollView horizontal = new HorizontalScrollView(this);
        horizontal.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        horizontal.addView(row);
        for (WatchProgress item : values) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setPadding(dp(8), dp(8), dp(10), dp(8));
            card.setBackground(round(PANEL, 12));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(292), dp(150));
            p.rightMargin = dp(12);
            row.addView(card, p);

            ImageView poster = new ImageView(this);
            poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            poster.setBackground(round(PANEL_HI, 8));
            card.addView(poster, new LinearLayout.LayoutParams(dp(88), dp(132)));
            loadPoster(item.item.poster, poster);

            LinearLayout copy = new LinearLayout(this);
            copy.setOrientation(LinearLayout.VERTICAL);
            copy.setGravity(Gravity.CENTER_VERTICAL);
            copy.setPadding(dp(10), 0, 0, 0);
            card.addView(copy, new LinearLayout.LayoutParams(0, -1, 1f));
            TextView title = text(item.item.title, 15, WHITE, true);
            title.setMaxLines(2);
            copy.addView(title, new LinearLayout.LayoutParams(-1, -2));
            copy.addView(text(item.item.isSeries() ? "Season " + item.season + " · Episode " + item.episode
                    : "Movie", 12, MUTED, false), new LinearLayout.LayoutParams(-1, dp(25)));
            copy.addView(text("Resume · " + formatTime(item.position), 12, GOLD, true),
                    new LinearLayout.LayoutParams(-1, dp(24)));
            ProgressBar progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            progressBar.setMax(100);
            int percent = item.duration > 0 ? (int)Math.max(0, Math.min(100, item.position * 100.0 / item.duration)) : 0;
            progressBar.setProgress(percent);
            progressBar.setProgressTintList(ColorStateList.valueOf(GOLD));
            progressBar.setProgressBackgroundTintList(ColorStateList.valueOf(PANEL_HI));
            copy.addView(progressBar, new LinearLayout.LayoutParams(-1, dp(7)));

            card.setOnFocusChangeListener((v, focused) -> {
                v.setBackground(round(focused ? PANEL_HI : PANEL, 12));
                title.setTextColor(focused ? GOLD : WHITE);
                v.setScaleX(focused ? 1.025f : 1f);
                v.setScaleY(focused ? 1.025f : 1f);
                if (focused) {
                    View container = (View) v.getParent();
                    if (container != null && container.getParent() instanceof HorizontalScrollView) {
                        ((HorizontalScrollView)container.getParent()).smoothScrollTo(Math.max(0, v.getLeft() - dp(24)), 0);
                    }
                }
            });
            card.setOnClickListener(v -> launchPlayer(item.item, item.season, item.episode, item.position));
        }
        section.addView(horizontal, new LinearLayout.LayoutParams(-1, dp(130)));
        content.addView(section);
    }

    private void toggleWatchlist(MediaItem item) {
        ArrayList<MediaItem> list = loadWatchlist();
        boolean exists = false;
        for (MediaItem value : list) if (value.id.equals(item.id)) exists = true;
        if (exists) {
            Iterator<MediaItem> iterator = list.iterator();
            while (iterator.hasNext()) if (iterator.next().id.equals(item.id)) iterator.remove();
            toast("Removed from My List.");
        } else {
            list.add(0, item);
            toast("Added to My List.");
        }
        prefs.edit().putString("watchlist", toMediaArray(list).toString()).apply();
    }

    private boolean isInWatchlist(MediaItem item) {
        for (MediaItem value : loadWatchlist()) if (value.id.equals(item.id)) return true;
        return false;
    }

    private ArrayList<MediaItem> loadWatchlist() {
        ArrayList<MediaItem> values = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(prefs.getString("watchlist", "[]"));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item != null) values.add(MediaItem.fromStoredJson(item));
            }
        } catch (JSONException ignored) { }
        return values;
    }

    private JSONArray toMediaArray(ArrayList<MediaItem> values) {
        JSONArray array = new JSONArray();
        for (MediaItem item : values) array.put(item.toJson());
        return array;
    }

    // -------------------- Settings and credits --------------------

    private void renderSettings() {
        browseShell("settings", "Settings", "Optional preferences — nothing needs configuring");
        LinearLayout subtitles = panel();
        subtitles.addView(text("Default subtitles", 21, WHITE, true));
        subtitles.addView(text("Leave Off to use the player's own default.", 14, MUTED, false));
        TextView subtitle = action("Subtitles: " + subtitleName(), 15);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(300), dp(48));
        sp.topMargin = dp(10);
        subtitles.addView(subtitle, sp);
        subtitle.setOnClickListener(v -> chooseSubtitle());
        content.addView(subtitles);

        LinearLayout servers = panel();
        servers.addView(text("Server preference", 21, WHITE, true));
        servers.addView(text("Automatic is recommended. The player automatically switches if a server fails.", 14, MUTED, false));
        TextView order = action("Server order: " + serverName(), 15);
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(dp(320), dp(48));
        op.topMargin = dp(10);
        servers.addView(order, op);
        order.setOnClickListener(v -> chooseServerOrder());
        content.addView(servers);

        LinearLayout local = panel();
        local.addView(text("Saved on this TV", 21, WHITE, true));
        local.addView(text("My List and Continue Watching are stored locally. No account, email or registration is required. They do not sync to other devices.", 14, MUTED, false));
        TextView clear = action("Clear local data", 15);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(220), dp(48));
        cp.topMargin = dp(10);
        local.addView(clear, cp);
        clear.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Clear saved data?")
                .setMessage("This removes My List and Continue Watching from this TV.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Clear", (d, w) -> {
                    prefs.edit().remove("watchlist").remove("progress").apply();
                    toast("Saved data cleared.");
                    renderSettings();
                }).show());
        content.addView(local);
    }

    private void chooseSubtitle() {
        String[] labels = {"Off", "English", "Hindi", "Japanese"};
        String[] codes = {"", "eng", "hin", "jpn"};
        int selected = indexOf(codes, subtitleDefault);
        new AlertDialog.Builder(this).setTitle("Default subtitles")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    subtitleDefault = codes[which];
                    prefs.edit().putString("subtitle_language", subtitleDefault).apply();
                    dialog.dismiss();
                    if ("player".equals(screen)) restartPlayerPreservingPosition();
                    else renderSettings();
                }).setNegativeButton("Cancel", null).show();
    }

    private void chooseServerOrder() {
        String[] labels = {"Automatic (recommended)", "Prefer 4K-capable servers", "Indian multi-audio first"};
        String[] values = {"", "87,84,95", "81,96"};
        int selected = indexOf(values, serverOrder);
        new AlertDialog.Builder(this).setTitle("Server preference")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    serverOrder = values[which];
                    prefs.edit().putString("server_order", serverOrder).apply();
                    dialog.dismiss();
                    if ("player".equals(screen)) restartPlayerPreservingPosition();
                    else renderSettings();
                }).setNegativeButton("Cancel", null).show();
    }

    private int indexOf(String[] values, String value) {
        for (int i = 0; i < values.length; i++) if (values[i].equals(value)) return i;
        return 0;
    }

    private String subtitleName() {
        if ("eng".equals(subtitleDefault)) return "English";
        if ("hin".equals(subtitleDefault)) return "Hindi";
        if ("jpn".equals(subtitleDefault)) return "Japanese";
        return "Off";
    }

    private String serverName() {
        if ("87,84,95".equals(serverOrder)) return "4K-capable first";
        if ("81,96".equals(serverOrder)) return "Indian multi-audio first";
        return "Automatic";
    }

    private void renderAbout() {
        browseShell("about", "About", "Services used by Second Show");
        LinearLayout box = panel();
        box.addView(text("SECOND SHOW", 28, GOLD, true));
        box.addView(text("A simple Android TV app: open, browse, select and watch.", 16, WHITE, false));
        box.addView(text("Catalogue metadata: Cinemeta, the official Stremio metadata add-on. The app passes IMDb IDs to the player.", 14, MUTED, false));
        box.addView(text("Playback: BingeAPI's official iframe player integration. Sources are supplied by BingeAPI's providers and their availability can change.", 14, MUTED, false));
        box.addView(text("Second Show is independent and is not affiliated with Stremio, IMDb, BingeAPI or BingeBang.", 13, MUTED, false));
        content.addView(box);
    }

    // -------------------- Player and TV remote controls --------------------

    private void launchPlayer(MediaItem item, int season, int episode, double resumeAt) {
        selectedItem = item;
        screen = "player";
        playerId = item.id;
        playerType = item.type;
        playerTitle = item.title;
        playerSeason = season;
        playerEpisode = episode;
        currentTime = 0;
        duration = 0;
        pendingResumeAt = Math.max(0, resumeAt);
        resumeSent = pendingResumeAt <= 0;
        playerReady = false;
        pendingPlayerCommands.clear();
        playing = false;
        muted = false;
        playerOverlayVisible = true;
        playerInteractionMode = false;
        if (playerOverlayHideRunnable != null) handler.removeCallbacks(playerOverlayHideRunnable);
        lastProgressSave = 0;

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        playerView = new WebView(this);
        playerView.setBackgroundColor(Color.BLACK);
        playerView.setFocusable(false);
        playerView.setFocusableInTouchMode(false);
        playerView.setVerticalScrollBarEnabled(false);
        playerView.setHorizontalScrollBarEnabled(false);
        playerView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings settings = playerView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(playerView, true);
        playerView.addJavascriptInterface(new PlayerBridge(), "SecondShowBridge");
        playerView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                if (playerStatus != null) playerStatus.setText(playerTitle + "  ·  Connecting…");
                if (playPauseButton != null) playPauseButton.requestFocus();
            }
        });
        playerView.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage message) {
                android.util.Log.d("SecondShowPlayer", message.message()
                        + " [" + message.sourceId() + ":" + message.lineNumber() + "]");
                return true;
            }

            @Override public void onShowCustomView(View view, CustomViewCallback callback) {
                if (fullscreenView != null) { callback.onCustomViewHidden(); return; }
                fullscreenView = view;
                fullscreenCallback = callback;
                playerView.setVisibility(View.GONE);
                root.addView(fullscreenView, new FrameLayout.LayoutParams(-1, -1));
                if (playerControls != null) playerControls.bringToFront();
                if (playerStatus != null) playerStatus.bringToFront();
                if (remotePointer != null && remotePointer.getVisibility() == View.VISIBLE)
                    remotePointer.bringToFront();
                immersive();
            }
            @Override public void onHideCustomView() { hideFullscreen(false); }
        });
        root.addView(playerView, new FrameLayout.LayoutParams(-1, -1));

        playerControls = new LinearLayout(this);
        playerControls.setOrientation(LinearLayout.VERTICAL);
        playerControls.setPadding(dp(10), dp(7), dp(10), dp(7));
        playerControls.setBackground(round(Color.rgb(10, 13, 20), 14));
        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(-1, dp(122), Gravity.BOTTOM);
        barParams.setMargins(dp(12), 0, dp(12), dp(10));
        root.addView(playerControls, barParams);

        LinearLayout firstRow = new LinearLayout(this);
        firstRow.setOrientation(LinearLayout.HORIZONTAL);
        firstRow.setGravity(Gravity.CENTER_VERTICAL);
        playerControls.addView(firstRow, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout secondRow = new LinearLayout(this);
        secondRow.setOrientation(LinearLayout.HORIZONTAL);
        secondRow.setGravity(Gravity.CENTER_VERTICAL);
        playerControls.addView(secondRow, new LinearLayout.LayoutParams(-1, 0, 1f));

        addPlayerButton(firstRow, "Back", () -> closePlayer(), 70);
        addPlayerButton(firstRow, "−10s", () -> seekBy(-10), 74);
        playPauseButton = addPlayerButton(firstRow, "Play", () -> sendCommand(playing ? "pause" : "play", null), 82);
        addPlayerButton(firstRow, "+10s", () -> seekBy(10), 74);
        addPlayerButton(firstRow, "Full", () -> sendCommand("fullscreen", null), 72);
        addPlayerButton(secondRow, "Vol−", () -> changeVolume(-0.1), 58);
        addPlayerButton(secondRow, "Vol+", () -> changeVolume(0.1), 58);
        addPlayerButton(secondRow, "Mute", () -> {
            muted = !muted;
            sendCommand(muted ? "mute" : "unmute", null);
        }, 58);
        addPlayerButton(secondRow, "Options", () -> showPlaybackOptions(), 76);
        addPlayerButton(secondRow, "Quality / Menu", () -> enterEmbeddedPlayerControls(), 110);
        playerTime = text("00:00 / 00:00", 12, MUTED, false);
        secondRow.addView(playerTime, new LinearLayout.LayoutParams(0, -1, 1f));

        playerStatus = text(item.title + "  ·  Loading player…", 14, WHITE, true);
        FrameLayout.LayoutParams statusParams = new FrameLayout.LayoutParams(-1, dp(36), Gravity.TOP);
        statusParams.setMargins(dp(18), dp(8), dp(18), 0);
        root.addView(playerStatus, statusParams);

        remotePointer = new RemotePointerView();
        remotePointer.setVisibility(View.GONE);
        remotePointer.setClickable(false);
        remotePointer.setFocusable(false);
        remotePointer.setEnabled(false);
        remotePointer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        remotePointer.setContentDescription("TV remote pointer");
        FrameLayout.LayoutParams pointerParams = new FrameLayout.LayoutParams(
                dp(30), dp(30), Gravity.TOP | Gravity.LEFT);
        root.addView(remotePointer, pointerParams);

        setContentView(root);
        immersive();

        String url = buildPlayerUrl(item, season, episode);
        io.execute(() -> {
            try (java.io.InputStream in = getAssets().open("player.html");
                 java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                String html = new String(out.toByteArray(), StandardCharsets.UTF_8)
                        .replace("__PLAYER_URL__", htmlEscape(url));
                runOnUiThread(() -> { if (playerView != null) playerView.loadDataWithBaseURL(HTML_BASE, html, "text/html", "UTF-8", null); });
            } catch (Exception error) {
                runOnUiThread(() -> toast("Couldn't prepare the player: " + shortError(error)));
            }
        });
    }

    private String buildPlayerUrl(MediaItem item, int season, int episode) {
        String path = item.isSeries()
                ? "/embed/tv/" + item.id + "/" + season + "/" + episode
                : "/embed/movie/" + item.id;
        StringBuilder url = new StringBuilder("https://bingeapi.st").append(path)
                .append("?autoplay=1&resume=0&theme=dark&right_click=0");
        if (!serverOrder.isEmpty()) url.append("&servers=").append(enc(serverOrder));
        if (!subtitleDefault.isEmpty()) {
            url.append("&sub_lang=").append(enc(subtitleDefault)).append("&sub_os=1");
        }
        return url.toString();
    }

    private TextView addPlayerButton(LinearLayout row, String label, Runnable click, int width) {
        TextView button = action(label, 13);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(width), dp(50));
        p.rightMargin = dp(6);
        row.addView(button, p);
        button.setOnClickListener(v -> click.run());
        return button;
    }

    private void seekBy(int seconds) {
        if (!playerReady || duration <= 0) { toast("Player is still starting."); return; }
        sendCommand("seek", Math.max(0, Math.min(duration, currentTime + seconds)));
    }

    private void changeVolume(double delta) {
        if (!playerReady) { toast("Player is still starting."); return; }
        volume = Math.max(0, Math.min(1, volume + delta));
        muted = volume <= 0;
        sendCommand("volume", volume);
        sendCommand(muted ? "mute" : "unmute", null);
        toast("Volume " + Math.round(volume * 100) + "%");
    }

    private void sendCommand(String command, Double value) {
        if (playerView == null) return;
        if (!playerReady) {
            // BingeAPI drops postMessage commands sent before its first event.
            // Keep the latest intent per command until the player is ready.
            for (int i = pendingPlayerCommands.size() - 1; i >= 0; i--) {
                if (pendingPlayerCommands.get(i).command.equals(command)) {
                    pendingPlayerCommands.remove(i);
                }
            }
            pendingPlayerCommands.add(new PendingPlayerCommand(command, value));
            while (pendingPlayerCommands.size() > 12) pendingPlayerCommands.remove(0);
            return;
        }
        dispatchPlayerCommand(command, value);
    }

    private void dispatchPlayerCommand(String command, Double value) {
        if (playerView == null) return;
        String js = "window.secondShowPlayerCommand&&window.secondShowPlayerCommand("
                + JSONObject.quote(command) + "," + (value == null ? "null" : value) + ");";
        playerView.evaluateJavascript(js, null);
    }

    private void flushPendingPlayerCommands() {
        if (playerView == null || !playerReady || pendingPlayerCommands.isEmpty()) return;
        ArrayList<PendingPlayerCommand> pending = new ArrayList<>(pendingPlayerCommands);
        pendingPlayerCommands.clear();
        for (PendingPlayerCommand command : pending) {
            dispatchPlayerCommand(command.command, command.value);
        }
    }

    private void showPlaybackOptions() {
        String[] values = {
                "Subtitle language: " + subtitleName(),
                "Server preference: " + serverName(),
                "Open player menu (quality, subtitles and servers)",
                "Retry this title"
        };
        new AlertDialog.Builder(this).setTitle("Playback options")
                .setItems(values, (dialog, which) -> {
                    if (which == 0) chooseSubtitle();
                    else if (which == 1) chooseServerOrder();
                    else if (which == 2) enterEmbeddedPlayerControls();
                    else retryCurrentTitle();
                }).setNegativeButton("Close", null).show();
    }

    private void retryCurrentTitle() {
        if (selectedItem == null) return;
        double resumeAt = currentTime > 15 ? currentTime : 0;
        launchPlayer(selectedItem, playerSeason, playerEpisode, resumeAt);
    }

    private void restartPlayerPreservingPosition() {
        if (selectedItem == null) return;
        launchPlayer(selectedItem, playerSeason, playerEpisode, currentTime);
    }

    private static final class PendingPlayerCommand {
        final String command;
        final Double value;
        PendingPlayerCommand(String command, Double value) {
            this.command = command;
            this.value = value;
        }
    }

    private final class PlayerBridge {
        @JavascriptInterface public void onPlayerEvent(String event, String info) {
            runOnUiThread(() -> handlePlayerEvent(event, info));
        }
    }

    private void handlePlayerEvent(String event, String info) {
        android.util.Log.d("SecondShowPlayer", "event=" + event + " info=" + info);
        if ("error".equals(event)) {
            showPlayerOverlay(false);
            if (playerStatus != null) playerStatus.setText("Player: " + clean(info));
            return;
        }
        boolean becameReady = !playerReady;
        playerReady = true;
        if (becameReady) flushPendingPlayerCommands();
        if ("play".equals(event)) {
            playing = true;
            if (playPauseButton != null) playPauseButton.setText("Pause");
            if (playerStatus != null) playerStatus.setText(playerTitle + "  ·  Playing");
            schedulePlayerOverlayHide();
        } else if ("pause".equals(event)) {
            playing = false;
            if (playPauseButton != null) playPauseButton.setText("Play");
            saveCurrentProgress();
            if (!playerInteractionMode) showPlayerOverlay(false);
            if (playerStatus != null && !playerInteractionMode) playerStatus.setText(playerTitle + "  ·  Paused");
        } else if ("ended".equals(event)) {
            playing = false;
            showPlayerOverlay(false);
            removeProgress(playerId, playerSeason, playerEpisode);
            if (playPauseButton != null) playPauseButton.setText("Play");
            if (playerStatus != null) playerStatus.setText("Playback finished");
        } else if ("time".equals(event)) {
            currentTime = parseNumber(info, currentTime);
            updatePlayerTime();
            maybeRestorePosition();
            if (System.currentTimeMillis() - lastProgressSave >= 10000) saveCurrentProgress();
        } else if ("duration".equals(event)) {
            duration = parseNumber(info, duration);
            updatePlayerTime();
            maybeRestorePosition();
        } else if ("seek".equals(event)) {
            currentTime = parseNumber(info, currentTime);
            updatePlayerTime();
            saveCurrentProgress();
        } else if ("volume".equals(event)) {
            volume = Math.max(0, Math.min(1, parseNumber(info, volume)));
            muted = volume <= 0;
        } else if ("mute".equals(event)) {
            muted = true;
        } else if ("unmute".equals(event)) {
            muted = false;
        } else if ("fullscreen".equals(event)) {
            if (playerStatus != null && !playerInteractionMode)
                playerStatus.setText(playerTitle + "  ·  Fullscreen");
        } else if ("exitfullscreen".equals(event)) {
            if (playerStatus != null && !playerInteractionMode)
                playerStatus.setText(playerTitle + (playing ? "  ·  Playing" : "  ·  Paused"));
        } else if ("buffering".equals(event)) {
            if ("true".equalsIgnoreCase(clean(info))) {
                if (!playerInteractionMode) showPlayerOverlay(false);
                if (playerStatus != null && !playerInteractionMode)
                    playerStatus.setText(playerTitle + "  ·  Buffering…");
            }
        } else if ("serverchange".equals(event) && playerStatus != null) {
            playerStatus.setText(playerTitle + "  ·  " + clean(info));
        }
    }

    private void maybeRestorePosition() {
        if (resumeSent || pendingResumeAt <= 10 || duration <= 0 || !playerReady) return;
        if (currentTime >= pendingResumeAt - 12) {
            resumeSent = true;
            pendingResumeAt = 0;
            return;
        }
        double target = Math.min(pendingResumeAt, Math.max(0, duration - 5));
        if (target > 10) {
            resumeSent = true;
            handler.postDelayed(() -> sendCommand("seek", target), 800);
        }
    }

    private void schedulePlayerOverlayHide() {
        if (playerOverlayHideRunnable != null) handler.removeCallbacks(playerOverlayHideRunnable);
        if (!playing || playerInteractionMode) return;
        playerOverlayHideRunnable = () -> {
            if (playing && !playerInteractionMode) {
                // Hand D-pad focus to BingeAPI when the app's temporary overlay fades.
                // This keeps the embedded player's own controls (including quality) usable.
                focusEmbeddedPlayer(false);
            }
        };
        handler.postDelayed(playerOverlayHideRunnable, 3500);
    }

    private void showPlayerOverlay(boolean resetFocus) {
        if (playerOverlayHideRunnable != null) handler.removeCallbacks(playerOverlayHideRunnable);
        disableRemotePointerMode(false);
        playerInteractionMode = false;
        playerOverlayVisible = true;
        if (playerView != null) {
            playerView.setFocusable(false);
            playerView.setFocusableInTouchMode(false);
        }
        if (playerControls != null) playerControls.setVisibility(View.VISIBLE);
        if (playerStatus != null) playerStatus.setVisibility(View.VISIBLE);
        if (resetFocus && playPauseButton != null) playPauseButton.requestFocus();
        if (playing) schedulePlayerOverlayHide();
    }

    private void enterEmbeddedPlayerControls() {
        focusEmbeddedPlayer(true);
    }

    private void focusEmbeddedPlayer(boolean showHint) {
        if (playerView == null) return;
        if (playerOverlayHideRunnable != null) handler.removeCallbacks(playerOverlayHideRunnable);
        playerInteractionMode = true;
        playerOverlayVisible = false;
        if (playerControls != null) playerControls.setVisibility(View.GONE);
        if (playerStatus != null) playerStatus.setVisibility(View.GONE);
        playerView.setFocusable(true);
        playerView.setFocusableInTouchMode(true);
        playerView.requestFocus();
        playerView.evaluateJavascript("window.secondShowFocusPlayer&&window.secondShowFocusPlayer();", null);
        if (showHint) {
            toast("BingeAPI controls active. Hold OK for pointer mode; arrows move and OK clicks. BACK returns to Second Show.");
        }
    }

    private boolean handleEmbeddedRemoteKey(KeyEvent event) {
        int keyCode = event.getKeyCode();
        boolean center = keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
                || keyCode == KeyEvent.KEYCODE_BUTTON_A;
        boolean direction = keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT;

        if (center && event.getAction() == KeyEvent.ACTION_UP && pointerActivatedForCurrentPress) {
            pointerActivatedForCurrentPress = false;
            okDownAt = 0;
            return true;
        }

        if (remotePointerMode) {
            if (direction) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) moveRemotePointer(event);
                return true;
            }
            if (center) {
                if (event.getAction() == KeyEvent.ACTION_UP) clickAtRemotePointer();
                return true;
            }
            return false;
        }

        if (center) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() > 0 || event.isLongPress()
                        || (event.getFlags() & KeyEvent.FLAG_LONG_PRESS) != 0) {
                    // Android's input shell and several remotes signal the
                    // long press with a repeated DOWN carrying FLAG_LONG_PRESS.
                    // Do not rely only on a wall-clock timer: synthetic TV
                    // remote tests can deliver the long-press repeat and UP
                    // in the same input batch.
                    if (!remotePointerMode) {
                        pointerActivatedForCurrentPress = true;
                        enableRemotePointerMode();
                    }
                    return true;
                }
                if (event.getRepeatCount() == 0) {
                    okDownAt = SystemClock.uptimeMillis();
                    pointerActivatedForCurrentPress = false;
                    if (enablePointerRunnable != null) handler.removeCallbacks(enablePointerRunnable);
                    enablePointerRunnable = () -> {
                        if (okDownAt != 0 && playerInteractionMode && !remotePointerMode) {
                            pointerActivatedForCurrentPress = true;
                            enableRemotePointerMode();
                        }
                    };
                    handler.postDelayed(enablePointerRunnable, 650);
                }
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                if (enablePointerRunnable != null) handler.removeCallbacks(enablePointerRunnable);
                enablePointerRunnable = null;
                okDownAt = 0;
                if (!pointerActivatedForCurrentPress) sendCommand("toggle", null);
                return true;
            }
            return true;
        }
        return false;
    }

    private void enableRemotePointerMode() {
        if (root == null || remotePointer == null) return;
        remotePointerMode = true;
        float width = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        float height = root.getHeight() > 0 ? root.getHeight() : getResources().getDisplayMetrics().heightPixels;
        if (remotePointerX <= 0 || remotePointerY <= 0) {
            remotePointerX = width * 0.5f;
            remotePointerY = height * 0.5f;
        }
        positionRemotePointer();
        remotePointer.setVisibility(View.VISIBLE);
        remotePointer.bringToFront();
        dispatchPointerMotion(MotionEvent.ACTION_HOVER_ENTER);
        android.util.Log.i("SecondShowPointer", "pointer_mode=on");
        toast("Pointer mode: arrows move the cursor; OK clicks. BACK exits pointer mode.");
    }

    private void disableRemotePointerMode(boolean showHint) {
        if (remotePointerMode) dispatchPointerMotion(MotionEvent.ACTION_HOVER_EXIT);
        remotePointerMode = false;
        pointerActivatedForCurrentPress = false;
        okDownAt = 0;
        if (enablePointerRunnable != null) handler.removeCallbacks(enablePointerRunnable);
        enablePointerRunnable = null;
        if (remotePointer != null) remotePointer.setVisibility(View.GONE);
        if (showHint) toast("Pointer mode off.");
    }

    private void moveRemotePointer(KeyEvent event) {
        if (root == null || remotePointer == null) return;
        // Precise at first; accelerate while held to cross a 1080p screen quickly.
        float progress = Math.min(1.0f, event.getRepeatCount() / 12.0f);
        float step = dp(26) + (dp(110) - dp(26)) * progress * progress;
        if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT) remotePointerX -= step;
        else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT) remotePointerX += step;
        else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP) remotePointerY -= step;
        else if (event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN) remotePointerY += step;
        float width = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        float height = root.getHeight() > 0 ? root.getHeight() : getResources().getDisplayMetrics().heightPixels;
        float margin = dp(15);
        remotePointerX = Math.max(margin, Math.min(width - margin, remotePointerX));
        remotePointerY = Math.max(margin, Math.min(height - margin, remotePointerY));
        positionRemotePointer();
        dispatchPointerMotion(MotionEvent.ACTION_HOVER_MOVE);
    }

    private void positionRemotePointer() {
        if (root == null || remotePointer == null) return;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) remotePointer.getLayoutParams();
        params.leftMargin = Math.round(remotePointerX - dp(15));
        params.topMargin = Math.round(remotePointerY - dp(15));
        root.updateViewLayout(remotePointer, params);
    }

    private float[] pointerWindowPosition() {
        if (root == null) return null;
        View decor = getWindow().getDecorView();
        if (decor == null || root.getWidth() <= 0 || root.getHeight() <= 0) return null;
        int[] rootLocation = new int[2];
        int[] decorLocation = new int[2];
        root.getLocationOnScreen(rootLocation);
        decor.getLocationOnScreen(decorLocation);
        return new float[] {
                remotePointerX + rootLocation[0] - decorLocation[0],
                remotePointerY + rootLocation[1] - decorLocation[1]
        };
    }

    /**
     * Send real mouse hover through Android's Activity/window hit testing.
     * This is needed because the BingeAPI controls may only appear on hover.
     */
    private void dispatchPointerMotion(int action) {
        float[] point = pointerWindowPosition();
        if (point == null) return;
        long now = SystemClock.uptimeMillis();
        MotionEvent hover = MotionEvent.obtain(now, now, action, point[0], point[1], 0);
        hover.setSource(InputDevice.SOURCE_MOUSE);
        try {
            dispatchGenericMotionEvent(hover);
            if (action == MotionEvent.ACTION_HOVER_ENTER || action == MotionEvent.ACTION_HOVER_EXIT) {
                android.util.Log.d("SecondShowPointer", "hover_action=" + action
                        + " x=" + Math.round(point[0]) + " y=" + Math.round(point[1]));
            }
        } finally {
            hover.recycle();
        }
    }

    /**
     * Send a native tap through the Activity/window, not directly to the
     * WebView child. Android then hit-tests the actual surface under the
     * cursor, including the cross-origin BingeAPI iframe.
     */
    private void clickAtRemotePointer() {
        float[] point = pointerWindowPosition();
        if (point == null) return;
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, point[0], point[1], 0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            dispatchTouchEvent(down);
        } finally {
            down.recycle();
        }

        MotionEvent up = MotionEvent.obtain(now, now + 60, MotionEvent.ACTION_UP, point[0], point[1], 0);
        up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            dispatchTouchEvent(up);
        } finally {
            up.recycle();
        }
        android.util.Log.i("SecondShowPointer", "tap_dispatched x="
                + Math.round(point[0]) + " y=" + Math.round(point[1]));
        dispatchPointerMotion(MotionEvent.ACTION_HOVER_MOVE);
    }

    private final class RemotePointerView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();

        RemotePointerView() {
            super(MainActivity.this);
            setWillNotDraw(false);
            setEnabled(false);
            setClickable(false);
            setFocusable(false);
            setElevation(dp(16));
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            arrow.reset();
            arrow.moveTo(dp(2), dp(2));
            arrow.lineTo(dp(2), dp(27));
            arrow.lineTo(dp(9), dp(20));
            arrow.lineTo(dp(14), dp(31));
            arrow.lineTo(dp(19), dp(29));
            arrow.lineTo(dp(14), dp(18));
            arrow.lineTo(dp(24), dp(18));
            arrow.close();

            paint.setColor(Color.BLACK);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeWidth(dp(4));
            canvas.drawPath(arrow, paint);
            paint.setColor(Color.WHITE);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawPath(arrow, paint);
            paint.setColor(GOLD);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth((1.5f * getResources().getDisplayMetrics().density));
            canvas.drawPath(arrow, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) { return false; }
        @Override public boolean onHoverEvent(MotionEvent event) { return false; }
    }

    private boolean isPlayerNavigationKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A;
    }

    private void updatePlayerTime() {
        if (playerTime != null) playerTime.setText(formatTime(currentTime) + " / " + formatTime(duration));
    }

    private void saveCurrentProgress() {
        if (!"player".equals(screen) || selectedItem == null || currentTime < 5) return;
        lastProgressSave = System.currentTimeMillis();
        ArrayList<WatchProgress> values = loadProgress();
        WatchProgress updated = new WatchProgress(selectedItem, playerSeason, playerEpisode, currentTime, duration);
        boolean replaced = false;
        for (int i = 0; i < values.size(); i++) {
            WatchProgress old = values.get(i);
            if (old.item.id.equals(updated.item.id) && old.season == updated.season && old.episode == updated.episode) {
                values.set(i, updated); replaced = true; break;
            }
        }
        if (!replaced) values.add(0, updated);
        Collections.sort(values, (a, b) -> Long.compare(b.updated, a.updated));
        while (values.size() > 12) values.remove(values.size() - 1);
        JSONArray array = new JSONArray();
        for (WatchProgress p : values) array.put(p.toJson());
        prefs.edit().putString("progress", array.toString()).apply();
    }

    private void removeProgress(String id, int season, int episode) {
        ArrayList<WatchProgress> values = loadProgress();
        Iterator<WatchProgress> it = values.iterator();
        while (it.hasNext()) {
            WatchProgress p = it.next();
            if (p.item.id.equals(id) && p.season == season && p.episode == episode) it.remove();
        }
        JSONArray array = new JSONArray();
        for (WatchProgress p : values) array.put(p.toJson());
        prefs.edit().putString("progress", array.toString()).apply();
    }

    private WatchProgress findProgress(String id, int season, int episode) {
        for (WatchProgress p : loadProgress())
            if (p.item.id.equals(id) && p.season == season && p.episode == episode) return p;
        return null;
    }

    private ArrayList<WatchProgress> loadProgress() {
        ArrayList<WatchProgress> values = new ArrayList<>();
        try {
            JSONArray data = new JSONArray(prefs.getString("progress", "[]"));
            for (int i = 0; i < data.length(); i++) {
                JSONObject item = data.optJSONObject(i);
                if (item == null || item.optJSONObject("media") == null) continue;
                values.add(new WatchProgress(MediaItem.fromStoredJson(item.optJSONObject("media")),
                        item.optInt("season", 1), item.optInt("episode", 1),
                        item.optDouble("position", 0), item.optDouble("duration", 0),
                        item.optLong("updated", 0)));
            }
        } catch (JSONException ignored) { }
        Collections.sort(values, (a, b) -> Long.compare(b.updated, a.updated));
        return values;
    }

    private static final class WatchProgress {
        final MediaItem item;
        final int season, episode;
        final double position, duration;
        final long updated;
        WatchProgress(MediaItem item, int season, int episode, double position, double duration) {
            this(item, season, episode, position, duration, System.currentTimeMillis());
        }
        WatchProgress(MediaItem item, int season, int episode, double position, double duration, long updated) {
            this.item = item; this.season = season; this.episode = episode;
            this.position = position; this.duration = duration; this.updated = updated;
        }
        JSONObject toJson() {
            JSONObject json = new JSONObject();
            try {
                json.put("media", item.toJson());
                json.put("season", season);
                json.put("episode", episode);
                json.put("position", position);
                json.put("duration", duration);
                json.put("updated", updated);
            } catch (JSONException ignored) { }
            return json;
        }
    }

    private void hideFullscreen(boolean notifyCallback) {
        if (fullscreenView == null) return;
        try { root.removeView(fullscreenView); } catch (Exception ignored) { }
        fullscreenView = null;
        if (playerView != null) playerView.setVisibility(View.VISIBLE);
        WebChromeClient.CustomViewCallback cb = fullscreenCallback;
        fullscreenCallback = null;
        if (notifyCallback && cb != null) {
            try { cb.onCustomViewHidden(); } catch (Exception ignored) { }
        }
        if (playerControls != null) playerControls.bringToFront();
        if (playerStatus != null) playerStatus.bringToFront();
        if (remotePointer != null && remotePointer.getVisibility() == View.VISIBLE)
            remotePointer.bringToFront();
        immersive();
    }

    private void closePlayer() {
        if (playerOverlayHideRunnable != null) handler.removeCallbacks(playerOverlayHideRunnable);
        playerInteractionMode = false;
        saveCurrentProgress();
        hideFullscreen(true);
        if (playerView != null) {
            try {
                playerView.stopLoading();
                playerView.removeJavascriptInterface("SecondShowBridge");
                CookieManager.getInstance().flush();
                playerView.onPause();
                playerView.destroy();
            } catch (Exception ignored) { }
            playerView = null;
        }
        playerControls = null;
        playerStatus = null;
        playPauseButton = null;
        playerTime = null;
        if (selectedItem != null) renderDetails(selectedItem); else renderHome();
    }

    // -------------------- Shared UI helpers and remote behaviour --------------------

    private LinearLayout panel() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(18), dp(20), dp(18));
        box.setBackground(round(PANEL, 14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(16);
        box.setLayoutParams(p);
        return box;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER_VERTICAL);
        if (bold) view.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        return view;
    }

    private TextView action(String value, int size) {
        TextView view = text(value, size, WHITE, true);
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        view.setGravity(Gravity.CENTER);
        view.setPadding(dp(10), dp(4), dp(10), dp(4));
        view.setBackground(round(PANEL_HI, 10));
        view.setOnFocusChangeListener((v, focused) -> {
            v.setBackground(round(focused ? GOLD : PANEL_HI, 10));
            ((TextView) v).setTextColor(focused ? Color.BLACK : WHITE);
            v.setScaleX(focused ? 1.03f : 1f);
            v.setScaleY(focused ? 1.03f : 1f);
        });
        return view;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private void toast(String value) { android.widget.Toast.makeText(this, value, android.widget.Toast.LENGTH_LONG).show(); }

    private String shortError(Exception e) {
        String message = e == null ? "Unknown error" : e.getMessage();
        if (message == null || message.trim().isEmpty()) return "Unknown error";
        return message.length() > 95 ? message.substring(0, 92) + "…" : message;
    }

    private static String enc(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (Exception ignored) { return value; }
    }

    private String htmlEscape(String value) {
        return value.replace("&", "&amp;").replace("\"", "&quot;")
                .replace("<", "%3C").replace(">", "%3E");
    }

    private double parseNumber(String value, double fallback) {
        try { return Double.parseDouble(clean(value)); }
        catch (Exception ignored) { return fallback; }
    }

    private String clean(String value) {
        if (value == null) return "";
        return value.replace("\"", "").replace("null", "").trim();
    }

    private String formatTime(double seconds) {
        int total = (int)Math.max(0, seconds);
        int h = total / 3600, m = (total % 3600) / 60, s = total % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, s)
                : String.format(Locale.US, "%02d:%02d", m, s);
    }

    private void immersive() {
        Window w = getWindow();
        w.setStatusBarColor(Color.BLACK);
        w.setNavigationBarColor(Color.BLACK);
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void exitApp() {
        saveCurrentProgress();
        hideFullscreen(true);
        if (playerView != null) {
            try { playerView.stopLoading(); playerView.destroy(); } catch (Exception ignored) { }
            playerView = null;
        }
        io.shutdownNow();
        finishAndRemoveTask();
    }

    private boolean hideSearchKeyboardOnBack() {
        if (!"search".equals(screen) || !searchKeyboardActive) return false;
        searchKeyboardActive = false;
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        View decor = getWindow().getDecorView();
        if (imm != null && decor != null && decor.getWindowToken() != null) {
            imm.hideSoftInputFromWindow(decor.getWindowToken(), 0);
        }
        return true;
    }

    private void shortBack() {
        if ("player".equals(screen)) {
            if (fullscreenView != null) hideFullscreen(true);
            else if (playerInteractionMode) showPlayerOverlay(true);
            else closePlayer();
        } else if ("details".equals(screen)) navigate(returnScreen);
        else if (!"home".equals(screen)) renderHome();
        else toast("Hold BACK to exit Second Show.");
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) backDownAt = SystemClock.uptimeMillis();
                return true;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                long held = backDownAt == 0 ? 0 : SystemClock.uptimeMillis() - backDownAt;
                backDownAt = 0;
                if (held >= LONG_BACK_MS) exitApp();
                else if (!hideSearchKeyboardOnBack()) shortBack();
                return true;
            }
        }
        if ("player".equals(screen) && playerInteractionMode && handleEmbeddedRemoteKey(event))
            return true;

        if ("player".equals(screen) && !playerInteractionMode && event.getAction() == KeyEvent.ACTION_DOWN
                && isPlayerNavigationKey(event.getKeyCode())) {
            if (!playerOverlayVisible) {
                showPlayerOverlay(true);
                return true;
            }
            if (playing) schedulePlayerOverlayHide();
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public void onBackPressed() { shortBack(); }

    @Override protected void onResume() {
        super.onResume();
        immersive();
        if (playerView != null) playerView.onResume();
    }

    @Override protected void onPause() {
        saveCurrentProgress();
        super.onPause();
        if (playerView != null) playerView.onPause();
    }

    @Override protected void onDestroy() {
        if (playerView != null) {
            try { playerView.destroy(); } catch (Exception ignored) { }
            playerView = null;
        }
        io.shutdownNow();
        super.onDestroy();
    }
}
