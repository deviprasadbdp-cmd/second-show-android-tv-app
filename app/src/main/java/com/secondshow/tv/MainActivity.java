package com.secondshow.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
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
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import android.util.LruCache;

/**
 * Second Show native Android TV catalogue. TMDB supplies catalogue metadata;
 * BingeAPI's documented iframe embed supplies playback.
 */
public final class MainActivity extends Activity {
    private static final String PREFS = "second_show_settings";
    private static final long LONG_BACK_MS = 750L;
    private static final int BG = Color.rgb(7, 9, 14);
    private static final int PANEL = Color.rgb(18, 22, 31);
    private static final int PANEL_HI = Color.rgb(37, 47, 64);
    private static final int GOLD = Color.rgb(232, 190, 104);
    private static final int WHITE = Color.rgb(245, 246, 249);
    private static final int MUTED = Color.rgb(160, 170, 185);
    private static final String AUTH_CALLBACK = "secondshow://tmdb-auth";

    private final ExecutorService io = Executors.newFixedThreadPool(4);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> images = new LruCache<>(24 * 1024 * 1024);

    private SharedPreferences prefs;
    private SecureStore secureStore;
    private String tmdbToken = "";
    private String tmdbSession = "";
    private String tmdbAccountId = "";
    private String screen = "home";
    private String returnScreen = "home";
    private MediaItem selectedItem;
    private FrameLayout root;
    private LinearLayout content;
    private ScrollView contentScroll;
    private LinearLayout seasonContainer;
    private LinearLayout episodeContainer;
    private WebView playerView;
    private TextView playButton;
    private TextView timeView;
    private TextView playerTitleView;
    private boolean playerReady;
    private boolean playing;
    private boolean muted;
    private double playhead;
    private double duration;
    private double volume = 0.8;
    private double pendingSeek = -1;
    private int currentSeason = 1;
    private int currentEpisode = 1;
    private long backDownAt;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        secureStore = new SecureStore(this);
        tmdbToken = secureStore.get("tmdb_token");
        tmdbSession = secureStore.get("tmdb_session");
        tmdbAccountId = prefs.getString("tmdb_account", "");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        immersive();
        if (!handleAuthCallback(getIntent())) renderHome();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleAuthCallback(intent);
    }

    private boolean handleAuthCallback(Intent intent) {
        Uri uri = intent == null ? null : intent.getData();
        if (uri == null || !"secondshow".equals(uri.getScheme())
                || !"tmdb-auth".equals(uri.getHost())) return false;
        String requestToken = secureStore.get("pending_tmdb_request");
        if (requestToken.isEmpty() || "false".equalsIgnoreCase(uri.getQueryParameter("approved"))) {
            toast("TMDB account approval was not completed.");
            renderSettings();
            return true;
        }
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("request_token", requestToken);
                JSONObject result = TmdbApi.post("/authentication/session/new", tmdbToken, body);
                String session = result.optString("session_id", "");
                if (session.isEmpty()) throw new IllegalStateException("TMDB did not return a session ID.");
                JSONObject account = TmdbApi.get("/account?session_id=" + enc(session), tmdbToken);
                String accountId = account.optString("id", "");
                if (accountId.isEmpty()) throw new IllegalStateException("TMDB did not return an account ID.");
                secureStore.put("tmdb_session", session);
                secureStore.remove("pending_tmdb_request");
                prefs.edit().putString("tmdb_account", accountId).apply();
                tmdbSession = session;
                tmdbAccountId = accountId;
                int imported = syncLocalWatchlist(session, accountId);
                runOnUiThread(() -> {
                    toast("TMDB account connected. Imported " + imported + " saved titles.");
                    renderSettings();
                });
            } catch (Exception error) {
                runOnUiThread(() -> { toast("TMDB sign-in failed: " + shortError(error)); renderSettings(); });
            }
        });
        return true;
    }


    private int syncLocalWatchlist(String session, String accountId) {
        int imported = 0;
        for (MediaItem item : loadLocalList()) {
            try {
                JSONObject body = new JSONObject();
                body.put("media_type", item.type);
                body.put("media_id", item.id);
                body.put("watchlist", true);
                TmdbApi.post("/account/" + accountId + "/watchlist?session_id="
                        + enc(session), tmdbToken, body);
                imported++;
            } catch (Exception ignored) {
                // Continue importing the rest of the local list.
            }
        }
        return imported;
    }

    private boolean hasToken() { return tmdbToken != null && !tmdbToken.trim().isEmpty(); }

    private void renderHome() {
        browseShell("home", "Home", "Discover something worth watching");
        if (!hasToken()) { setupPanel(); return; }
        addRow("Trending Movies", "/trending/movie/week?language=en-US", "movie");
        addRow("Trending Series", "/trending/tv/week?language=en-US", "tv");
        addRow("Popular Movies", "/movie/popular?language=en-US&page=1", "movie");
        addRow("Popular Series", "/tv/popular?language=en-US&page=1", "tv");
    }

    private void renderMovies() {
        browseShell("movies", "Movies", "Films for every mood");
        if (!hasToken()) { setupPanel(); return; }
        addRow("Now Playing", "/movie/now_playing?language=en-US&page=1", "movie");
        addRow("Trending This Week", "/trending/movie/week?language=en-US", "movie");
        addRow("Popular Movies", "/movie/popular?language=en-US&page=1", "movie");
        addRow("Top Rated", "/movie/top_rated?language=en-US&page=1", "movie");
        addRow("Upcoming", "/movie/upcoming?language=en-US&page=1", "movie");
    }

    private void renderSeries() {
        browseShell("series", "Series", "Explore television");
        if (!hasToken()) { setupPanel(); return; }
        addRow("Airing Today", "/tv/airing_today?language=en-US&page=1", "tv");
        addRow("On The Air", "/tv/on_the_air?language=en-US&page=1", "tv");
        addRow("Trending This Week", "/trending/tv/week?language=en-US", "tv");
        addRow("Popular Series", "/tv/popular?language=en-US&page=1", "tv");
        addRow("Top Rated", "/tv/top_rated?language=en-US&page=1", "tv");
    }

    private void browseShell(String destination, String heading, String subtitle) {
        screen = destination;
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
        logo.setPadding(dp(10), 0, 0, dp(26));
        nav.addView(logo, new LinearLayout.LayoutParams(-1, dp(92)));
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
        shell.addView(right, new LinearLayout.LayoutParams(0, -1, 1));
        right.addView(text(heading, 30, WHITE, true), new LinearLayout.LayoutParams(-1, dp(44)));
        right.addView(text(subtitle, 14, MUTED, false), new LinearLayout.LayoutParams(-1, dp(26)));
        contentScroll = new ScrollView(this);
        contentScroll.setFillViewport(true);
        contentScroll.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(8), 0, dp(24));
        contentScroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        right.addView(contentScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private void addNav(LinearLayout nav, String title, String destination, boolean selected) {
        TextView view = action(title, 16);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(dp(12), 0, dp(6), 0);
        view.setBackground(round(selected ? PANEL_HI : Color.TRANSPARENT, 10));
        view.setTextColor(selected ? GOLD : WHITE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(50));
        p.bottomMargin = dp(5);
        nav.addView(view, p);
        view.setOnClickListener(v -> navigate(destination));
    }

    private void navigate(String destination) {
        switch (destination) {
            case "home": renderHome(); break;
            case "movies": renderMovies(); break;
            case "series": renderSeries(); break;
            case "search": renderSearch(); break;
            case "list": renderMyList(); break;
            case "settings": renderSettings(); break;
            case "about": renderAbout(); break;
        }
    }

    private void setupPanel() {
        LinearLayout panel = panel();
        panel.addView(text("Connect your catalogue", 24, WHITE, true));
        panel.addView(text("Second Show uses TMDB for movie and series information. Add your TMDB API Read Access Token in Settings to load titles, search and posters.", 16, MUTED, false));
        TextView button = action("Open Settings", 17);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(220), dp(52));
        p.topMargin = dp(16);
        panel.addView(button, p);
        button.setOnClickListener(v -> renderSettings());
        content.addView(panel);
        content.addView(text("Your BingeAPI player is ready. Connect TMDB to browse the catalogue.", 15, MUTED, false));
    }

    private void addRow(String title, String path, String mediaType) {
        LinearLayout section = new LinearLayout(this);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setPadding(0, dp(12), 0, dp(16));
        section.addView(text(title, 20, WHITE, true), new LinearLayout.LayoutParams(-1, dp(34)));
        TextView loading = text("Loading titles…", 14, MUTED, false);
        section.addView(loading, new LinearLayout.LayoutParams(-1, dp(34)));
        content.addView(section);
        io.execute(() -> {
            try {
                JSONObject result = TmdbApi.get(path, tmdbToken);
                JSONArray list = result.optJSONArray("results");
                runOnUiThread(() -> {
                    section.removeView(loading);
                    fillCards(section, list, mediaType);
                });
            } catch (Exception error) {
                runOnUiThread(() -> loading.setText("Could not load: " + shortError(error)));
            }
        });
    }

    private void fillCards(LinearLayout section, JSONArray list, String fallbackType) {
        if (list == null || list.length() == 0) {
            section.addView(text("No titles found.", 14, MUTED, false));
            return;
        }
        HorizontalScrollView horizontal = new HorizontalScrollView(this);
        horizontal.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        horizontal.addView(row);
        for (int i = 0; i < list.length(); i++) {
            JSONObject json = list.optJSONObject(i);
            if (json == null) continue;
            String type = json.optString("media_type", fallbackType);
            // TMDB multi-search includes people; the catalogue displays only movies and TV.
            if (!"tv".equals(type) && !"movie".equals(type)) continue;
            MediaItem item = MediaItem.fromJson(json, type);
            if (item.id > 0) row.addView(createMediaCard(item));
        }
        section.addView(horizontal, new LinearLayout.LayoutParams(-1, dp(244)));
    }

    private View createMediaCard(MediaItem item) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);
        card.setPadding(dp(5), dp(5), dp(5), dp(7));
        card.setBackground(round(PANEL, 10));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(150), dp(232));
        p.rightMargin = dp(12);
        card.setLayoutParams(p);

        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackground(round(PANEL_HI, 8));
        card.addView(poster, new LinearLayout.LayoutParams(-1, dp(178)));
        loadImage(item.posterUrl(), poster);

        TextView title = text(item.title, 13, WHITE, true);
        title.setMaxLines(2);
        title.setPadding(dp(2), dp(6), dp(2), 0);
        card.addView(title, new LinearLayout.LayoutParams(-1, 0, 1));
        card.setOnFocusChangeListener((v, focus) -> {
            v.setBackground(round(focus ? PANEL_HI : PANEL, 10));
            title.setTextColor(focus ? GOLD : WHITE);
            v.setScaleX(focus ? 1.04f : 1f);
            v.setScaleY(focus ? 1.04f : 1f);
        });
        card.setOnClickListener(v -> openDetails(item));
        return card;
    }

    private void loadImage(String url, ImageView image) {
        if (url == null || url.isEmpty()) return;
        image.setTag(url);
        Bitmap cached = images.get(url);
        if (cached != null) { image.setImageBitmap(cached); return; }
        io.execute(() -> {
            try {
                byte[] bytes = TmdbApi.download(url);
                Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (bitmap != null) {
                    images.put(url, bitmap);
                    runOnUiThread(() -> { if (url.equals(image.getTag())) image.setImageBitmap(bitmap); });
                }
            } catch (Exception ignored) { }
        });
    }

    private void renderSearch() {
        browseShell("search", "Search", "Search for a film or series");
        if (!hasToken()) { setupPanel(); return; }
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setHint("Enter a title");
        input.setTextSize(17);
        input.setPadding(dp(14), 0, dp(14), 0);
        input.setBackground(round(PANEL, 10));
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.addView(input, new LinearLayout.LayoutParams(0, dp(54), 1));
        TextView search = action("Search", 16);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(130), dp(54));
        sp.leftMargin = dp(10);
        line.addView(search, sp);
        content.addView(line);
        LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        content.addView(results);
        Runnable doSearch = () -> {
            String query = input.getText().toString().trim();
            if (query.isEmpty()) return;
            results.removeAllViews();
            results.addView(text("Searching…", 14, MUTED, false));
            io.execute(() -> {
                try {
                    JSONObject json = TmdbApi.get("/search/multi?query=" + enc(query)
                            + "&include_adult=false&language=en-US&page=1", tmdbToken);
                    JSONArray values = json.optJSONArray("results");
                    runOnUiThread(() -> { results.removeAllViews(); fillCards(results, values, "movie"); });
                } catch (Exception e) {
                    runOnUiThread(() -> { results.removeAllViews(); results.addView(text(shortError(e), 14, MUTED, false)); });
                }
            });
        };
        search.setOnClickListener(v -> doSearch.run());
        input.setOnEditorActionListener((v, actionId, event) -> { doSearch.run(); return true; });
    }

    private void openDetails(MediaItem item) {
        returnScreen = screen.equals("details") ? returnScreen : screen;
        selectedItem = item;
        renderDetails(item);
    }

    private void renderDetails(MediaItem item) {
        browseShell("details", item.title, "tv".equals(item.type) ? "Series" : "Movie");
        LinearLayout box = panel();
        content.addView(box);
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.HORIZONTAL);
        box.addView(hero);
        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackground(round(PANEL_HI, 10));
        hero.addView(poster, new LinearLayout.LayoutParams(dp(188), dp(280)));
        loadImage(item.posterUrl(), poster);

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(22), dp(4), dp(10), dp(4));
        hero.addView(copy, new LinearLayout.LayoutParams(0, -1, 1));
        copy.addView(text(item.title, 27, WHITE, true));
        String date = item.releaseDate.isEmpty() ? "Release date unavailable" : item.releaseDate;
        copy.addView(text(date + "     ★ " + String.format(Locale.US, "%.1f", item.rating), 15, GOLD, true));
        TextView overview = text(item.overview.isEmpty() ? "No overview available." : item.overview, 15, MUTED, false);
        overview.setPadding(0, dp(12), 0, dp(16));
        copy.addView(overview);
        TextView save = action(isInList(item) ? "✓  In My List" : "+  Add to My List", 15);
        copy.addView(save, new LinearLayout.LayoutParams(dp(218), dp(48)));
        save.setOnClickListener(v -> {
            toggleList(item);
            save.setText(isInList(item) ? "✓  In My List" : "+  Add to My List");
        });
        TextView play = action("▶  Play", 16);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(dp(218), dp(50));
        pp.topMargin = dp(9);
        copy.addView(play, pp);
        play.setOnClickListener(v -> {
            if ("movie".equals(item.type)) launchPlayer(item, 1, 1, 0);
            else toast("Choose a season and episode below.");
        });
        if ("tv".equals(item.type)) {
            TextView heading = text("Choose a season and episode", 19, WHITE, true);
            heading.setPadding(0, dp(15), 0, dp(8));
            content.addView(heading);
            seasonContainer = new LinearLayout(this);
            seasonContainer.setOrientation(LinearLayout.VERTICAL);
            content.addView(seasonContainer);
            episodeContainer = new LinearLayout(this);
            episodeContainer.setOrientation(LinearLayout.VERTICAL);
            content.addView(episodeContainer);
            loadSeasons(item);
        } else {
            seasonContainer = null;
            episodeContainer = null;
        }
    }

    private void loadSeasons(MediaItem item) {
        io.execute(() -> {
            try {
                JSONObject data = TmdbApi.get("/tv/" + item.id + "?language=en-US", tmdbToken);
                JSONArray seasons = data.optJSONArray("seasons");
                runOnUiThread(() -> {
                    if (!"details".equals(screen) || seasonContainer == null) return;
                    seasonContainer.removeAllViews();
                    if (seasons == null) return;
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    seasonContainer.addView(row);
                    int firstSeason = -1;
                    for (int i = 0; i < seasons.length(); i++) {
                        JSONObject season = seasons.optJSONObject(i);
                        if (season == null) continue;
                        int number = season.optInt("season_number");
                        if (number <= 0) continue;
                        if (firstSeason < 0) firstSeason = number;
                        TextView button = action("Season " + number, 14);
                        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(125), dp(44));
                        p.rightMargin = dp(8);
                        row.addView(button, p);
                        button.setOnClickListener(v -> loadEpisodes(item, number));
                    }
                    if (firstSeason > 0) loadEpisodes(item, firstSeason);
                });
            } catch (Exception e) {
                runOnUiThread(() -> toast("Could not load seasons: " + shortError(e)));
            }
        });
    }

    private void loadEpisodes(MediaItem item, int season) {
        io.execute(() -> {
            try {
                JSONObject data = TmdbApi.get("/tv/" + item.id + "/season/" + season + "?language=en-US", tmdbToken);
                JSONArray episodes = data.optJSONArray("episodes");
                runOnUiThread(() -> {
                    if (!"details".equals(screen) || episodeContainer == null) return;
                    episodeContainer.removeAllViews();
                    TextView heading = text("Season " + season + " episodes", 18, WHITE, true);
                    episodeContainer.addView(heading);
                    if (episodes == null) return;
                    for (int i = 0; i < episodes.length(); i++) {
                        JSONObject episode = episodes.optJSONObject(i);
                        if (episode == null) continue;
                        int number = episode.optInt("episode_number");
                        String name = episode.optString("name", "Episode " + number);
                        TextView button = action(String.format(Locale.US, "%02d   %s", number, name), 14);
                        button.setGravity(Gravity.CENTER_VERTICAL);
                        button.setPadding(dp(14), 0, dp(10), 0);
                        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(48));
                        p.bottomMargin = dp(5);
                        episodeContainer.addView(button, p);
                        button.setOnClickListener(v -> launchPlayer(item, season, number, 0));
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> toast("Could not load episodes: " + shortError(e)));
            }
        });
    }

    private void renderMyList() {
        browseShell("list", "My List", tmdbSession.isEmpty()
                ? "Saved on this device · connect TMDB for account sync"
                : "TMDB account watchlist · synced across devices");
        ArrayList<MediaItem> local = loadLocalList();
        if (!local.isEmpty()) {
            content.addView(text("Saved on this device", 19, WHITE, true));
            fillCards(content, toJson(local), "movie");
        }
        if (!hasToken()) {
            content.addView(text("Add a TMDB API Read Access Token in Settings to browse titles and connect account watchlist sync.", 15, MUTED, false));
            return;
        }
        if (!tmdbSession.isEmpty() && !tmdbAccountId.isEmpty()) {
            addRow("TMDB Movie Watchlist", "/account/" + tmdbAccountId
                    + "/watchlist/movies?language=en-US&page=1&session_id=" + enc(tmdbSession), "movie");
            addRow("TMDB Series Watchlist", "/account/" + tmdbAccountId
                    + "/watchlist/tv?language=en-US&page=1&session_id=" + enc(tmdbSession), "tv");
        } else {
            LinearLayout box = panel();
            box.addView(text("Sync your list across devices", 20, WHITE, true));
            box.addView(text("Connect a TMDB account in Settings to sync this app's watchlist. This is separate from BingeBang and does not sync video resume positions.", 15, MUTED, false));
            TextView connect = action("Open account settings", 16);
            box.addView(connect, new LinearLayout.LayoutParams(dp(240), dp(50)));
            connect.setOnClickListener(v -> renderSettings());
            content.addView(box);
        }
    }

    private void toggleList(MediaItem item) {
        ArrayList<MediaItem> list = loadLocalList();
        boolean exists = false;
        for (MediaItem value : list) if (value.key().equals(item.key())) exists = true;
        if (exists) {
            Iterator<MediaItem> iterator = list.iterator();
            while (iterator.hasNext()) if (iterator.next().key().equals(item.key())) iterator.remove();
        } else list.add(item);
        prefs.edit().putString("local_watchlist", toJson(list).toString()).apply();

        if (!tmdbSession.isEmpty() && !tmdbAccountId.isEmpty()) {
            boolean add = !exists;
            io.execute(() -> {
                try {
                    JSONObject body = new JSONObject();
                    body.put("media_type", item.type);
                    body.put("media_id", item.id);
                    body.put("watchlist", add);
                    TmdbApi.post("/account/" + tmdbAccountId + "/watchlist?session_id="
                            + enc(tmdbSession), tmdbToken, body);
                    runOnUiThread(() -> toast(add ? "Added to TMDB watchlist." : "Removed from TMDB watchlist."));
                } catch (Exception error) {
                    runOnUiThread(() -> toast("Saved locally; TMDB sync failed: " + shortError(error)));
                }
            });
        } else toast(exists ? "Removed from this TV." : "Saved on this TV. Connect TMDB to sync.");
    }

    private boolean isInList(MediaItem item) {
        for (MediaItem saved : loadLocalList()) if (saved.key().equals(item.key())) return true;
        return false;
    }

    private ArrayList<MediaItem> loadLocalList() {
        ArrayList<MediaItem> list = new ArrayList<>();
        try {
            JSONArray data = new JSONArray(prefs.getString("local_watchlist", "[]"));
            for (int i = 0; i < data.length(); i++) {
                JSONObject obj = data.optJSONObject(i);
                if (obj != null) list.add(MediaItem.fromJson(obj, obj.optString("media_type", "movie")));
            }
        } catch (JSONException ignored) { }
        return list;
    }

    private JSONArray toJson(ArrayList<MediaItem> list) {
        JSONArray array = new JSONArray();
        for (MediaItem item : list) {
            JSONObject o = new JSONObject();
            try {
                o.put("id", item.id); o.put("media_type", item.type);
                o.put("title", item.title); o.put("name", item.title);
                o.put("overview", item.overview); o.put("poster_path", item.posterPath);
                o.put("backdrop_path", item.backdropPath); o.put("release_date", item.releaseDate);
                o.put("first_air_date", item.releaseDate); o.put("vote_average", item.rating);
                array.put(o);
            } catch (JSONException ignored) { }
        }
        return array;
    }

    private void renderSettings() {
        browseShell("settings", "Settings", "Catalogue account and playback defaults");
        LinearLayout api = panel();
        api.addView(text("TMDB catalogue access", 21, WHITE, true));
        api.addView(text("Paste your TMDB API Read Access Token. It is stored only on this TV and used for catalogue requests.", 14, MUTED, false));
        EditText entry = new EditText(this);
        entry.setSingleLine(true);
        entry.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        entry.setTextColor(WHITE); entry.setHintTextColor(MUTED);
        entry.setHint("TMDB API Read Access Token"); entry.setText(tmdbToken);
        entry.setPadding(dp(12), 0, dp(12), 0);
        entry.setBackground(round(PANEL_HI, 8));
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, dp(52));
        ep.topMargin = dp(12);
        api.addView(entry, ep);
        TextView save = action("Save token", 15);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(dp(180), dp(48));
        bp.topMargin = dp(10);
        api.addView(save, bp);
        save.setOnClickListener(v -> {
            tmdbToken = entry.getText().toString().trim();
            try {
                secureStore.put("tmdb_token", tmdbToken);
                toast("TMDB token saved securely on this TV.");
                renderSettings();
            } catch (Exception error) {
                toast("Could not securely save the TMDB token: " + shortError(error));
            }
        });
        TextView test = action("Test connection", 15);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(200), dp(46));
        tp.topMargin = dp(8);
        api.addView(test, tp);
        test.setOnClickListener(v -> {
            tmdbToken = entry.getText().toString().trim();
            try {
                secureStore.put("tmdb_token", tmdbToken);
            } catch (Exception error) {
                toast("Could not securely save the TMDB token: " + shortError(error));
                return;
            }
            io.execute(() -> {
                try { TmdbApi.get("/trending/movie/day?language=en-US", tmdbToken); runOnUiThread(() -> toast("TMDB connection successful.")); }
                catch (Exception e) { runOnUiThread(() -> toast("TMDB connection failed: " + shortError(e))); }
            });
        });
        TextView apiSite = action("Open TMDB API settings", 15);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(dp(250), dp(46));
        ap.topMargin = dp(8);
        api.addView(apiSite, ap);
        apiSite.setOnClickListener(v -> openExternal("https://www.themoviedb.org/settings/api"));
        content.addView(api);

        LinearLayout account = panel();
        account.addView(text("TMDB watchlist sync", 21, WHITE, true));
        if (tmdbSession.isEmpty()) {
            account.addView(text("Connect your TMDB user account to sync this app's My List between devices. This is not BingeBang account integration.", 14, MUTED, false));
            TextView signIn = action("Connect TMDB account", 15);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(240), dp(48));
            sp.topMargin = dp(10);
            account.addView(signIn, sp);
            signIn.setOnClickListener(v -> startTmdbApproval());
        } else {
            account.addView(text("Connected to TMDB account " + tmdbAccountId + ". The TMDB movie and TV watchlists can sync across devices.", 14, MUTED, false));
            TextView disconnect = action("Disconnect TMDB account", 15);
            LinearLayout.LayoutParams dpv = new LinearLayout.LayoutParams(dp(240), dp(48));
            dpv.topMargin = dp(10);
            account.addView(disconnect, dpv);
            disconnect.setOnClickListener(v -> {
                secureStore.remove("tmdb_session");
                prefs.edit().remove("tmdb_account").apply();
                tmdbSession = ""; tmdbAccountId = ""; renderSettings();
            });
        }
        content.addView(account);

        LinearLayout playback = panel();
        playback.addView(text("Playback defaults", 21, WHITE, true));
        playback.addView(text("These preferences are passed to the BingeAPI embed when playback starts or restarts.", 14, MUTED, false));
        TextView sub = action("Subtitle language: " + subtitleName(), 15);
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(dp(300), dp(46));
        p1.topMargin = dp(10); playback.addView(sub, p1);
        sub.setOnClickListener(v -> chooseSubtitle());
        TextView server = action("Server order: " + serverName(), 15);
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(dp(300), dp(46));
        p2.topMargin = dp(8); playback.addView(server, p2);
        server.setOnClickListener(v -> chooseServers());
        content.addView(playback);

        content.addView(text("Catalogue data and images are provided by TMDB. Second Show is not endorsed or certified by TMDB. Video playback is provided separately by BingeAPI.", 13, MUTED, false));
    }

    private void startTmdbApproval() {
        if (!hasToken()) { toast("Save your TMDB API Read Access Token first."); return; }
        io.execute(() -> {
            try {
                JSONObject data = TmdbApi.get("/authentication/token/new", tmdbToken);
                String request = data.optString("request_token", "");
                if (request.isEmpty()) throw new IllegalStateException("No request token returned.");
                secureStore.put("pending_tmdb_request", request);
                String url = "https://www.themoviedb.org/authenticate/" + request
                        + "?redirect_to=" + enc(AUTH_CALLBACK);
                runOnUiThread(() -> openExternal(url));
            } catch (Exception e) {
                runOnUiThread(() -> toast("Could not start TMDB sign-in: " + shortError(e)));
            }
        });
    }

    private void chooseSubtitle() {
        String[] labels = {"Off", "English", "Hindi", "Japanese"};
        String[] codes = {"", "eng", "hin", "jpn"};
        String value = prefs.getString("subtitle_language", "");
        int selected = "eng".equals(value) ? 1 : ("hin".equals(value) ? 2 : ("jpn".equals(value) ? 3 : 0));
        new AlertDialog.Builder(this).setTitle("Default subtitles")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    prefs.edit().putString("subtitle_language", codes[which]).apply();
                    dialog.dismiss();
                    if ("player".equals(screen)) restartPlayerWithPreferences();
                    else renderSettings();
                }).setNegativeButton("Cancel", null).show();
    }

    private void chooseServers() {
        String[] labels = {"BingeAPI default", "4K servers first (87, 80)", "Indian multi-audio first (81)"};
        String[] values = {"", "87,80", "81"};
        String current = prefs.getString("server_priority", "");
        int selected = "87,80".equals(current) ? 1 : ("81".equals(current) ? 2 : 0);
        new AlertDialog.Builder(this).setTitle("Server priority")
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    prefs.edit().putString("server_priority", values[which]).apply();
                    dialog.dismiss();
                    if ("player".equals(screen)) restartPlayerWithPreferences();
                    else renderSettings();
                }).setNegativeButton("Cancel", null).show();
    }

    private String subtitleName() {
        String s = prefs.getString("subtitle_language", "");
        return "eng".equals(s) ? "English" : ("hin".equals(s) ? "Hindi" : ("jpn".equals(s) ? "Japanese" : "Off"));
    }

    private String serverName() {
        String s = prefs.getString("server_priority", "");
        return "87,80".equals(s) ? "4K first" : ("81".equals(s) ? "Indian audio first" : "BingeAPI default");
    }

    private void renderAbout() {
        browseShell("about", "About", "Second Show services and credits");
        LinearLayout box = panel();
        box.addView(text("SECOND SHOW", 28, GOLD, true));
        box.addView(text("Native Android TV browsing with BingeAPI-powered playback.", 16, WHITE, false));
        box.addView(text("TMDB provides catalogue metadata and images.", 14, MUTED, false));
        WebView tmdbLogo = new WebView(this);
        tmdbLogo.setFocusable(false);
        tmdbLogo.setBackgroundColor(PANEL);
        tmdbLogo.setHorizontalScrollBarEnabled(false);
        tmdbLogo.setVerticalScrollBarEnabled(false);
        tmdbLogo.getSettings().setJavaScriptEnabled(false);
        String attributionHtml = "<!doctype html><html><head><meta name='viewport' content='width=device-width, initial-scale=1'></head>"
                + "<body style='margin:0;background:#12161f;display:flex;align-items:center;height:100%;'>"
                + "<img alt='TMDB' style='height:42px;width:auto;max-width:180px;object-fit:contain;' "
                + "src='https://www.themoviedb.org/assets/2/v4/logos/v2/blue_short-8e7b30f73a4020692ccca9c88bafe5dcb6f8a62a4c6bc55cd9ba82bb2cd95f6c.svg'>"
                + "</body></html>";
        tmdbLogo.loadDataWithBaseURL("https://www.themoviedb.org/", attributionHtml, "text/html", "UTF-8", null);
        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(dp(190), dp(54));
        logoParams.topMargin = dp(8);
        box.addView(tmdbLogo, logoParams);
        box.addView(text("This product uses the TMDB API but is not endorsed or certified by TMDB.", 14, MUTED, false));
        box.addView(text("BingeAPI provides video playback through its official iframe integration. BingeBang account watchlists and playback history are not exposed through a documented BingeAPI account API.", 14, MUTED, false));
        content.addView(box);
    }

    private void launchPlayer(MediaItem item, int season, int episode, double resumeAt) {
        selectedItem = item;
        currentSeason = season;
        currentEpisode = episode;
        prefs.edit().putInt("current_season", season).putInt("current_episode", episode).apply();
        screen = "player";
        playhead = 0;
        duration = 0;
        pendingSeek = resumeAt > 0 ? resumeAt : -1;
        playing = false;
        playerReady = false;
        muted = false;

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        playerView = new WebView(this);
        playerView.setBackgroundColor(Color.BLACK);
        playerView.setFocusable(true);
        playerView.setFocusableInTouchMode(true);
        playerView.setVerticalScrollBarEnabled(false);
        playerView.setHorizontalScrollBarEnabled(false);
        WebSettings settings = playerView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(playerView, true);
        playerView.addJavascriptInterface(new PlayerBridge(), "SecondShowBridge");
        playerView.setWebViewClient(new WebViewClient());
        playerView.setWebChromeClient(new WebChromeClient());
        root.addView(playerView, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(10), dp(7), dp(10), dp(7));
        controls.setBackground(round(Color.rgb(10, 13, 20), 14));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, dp(122), Gravity.BOTTOM);
        cp.setMargins(dp(12), 0, dp(12), dp(10));
        root.addView(controls, cp);

        LinearLayout firstRow = new LinearLayout(this);
        firstRow.setOrientation(LinearLayout.HORIZONTAL);
        firstRow.setGravity(Gravity.CENTER_VERTICAL);
        controls.addView(firstRow, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout secondRow = new LinearLayout(this);
        secondRow.setOrientation(LinearLayout.HORIZONTAL);
        secondRow.setGravity(Gravity.CENTER_VERTICAL);
        controls.addView(secondRow, new LinearLayout.LayoutParams(-1, 0, 1));

        playerControl(firstRow, "Back", () -> closePlayer(), 70);
        playerControl(firstRow, "−10s", () -> seek(-10), 74);
        playButton = playerControl(firstRow, "Pause", () -> sendCommand(playing ? "pause" : "play", null), 82);
        playerControl(firstRow, "+10s", () -> seek(10), 74);
        playerControl(secondRow, "Vol−", () -> changeVolume(-0.1), 58);
        playerControl(secondRow, "Vol+", () -> changeVolume(0.1), 58);
        playerControl(secondRow, "Mute", () -> {
            muted = !muted;
            sendCommand(muted ? "mute" : "unmute", null);
        }, 58);
        playerControl(secondRow, "Options", () -> showPlaybackOptions(), 78);
        timeView = text("00:00 / 00:00", 12, MUTED, false);
        secondRow.addView(timeView, new LinearLayout.LayoutParams(0, -1, 1));
        playerTitleView = text(item.title + "  ·  Loading…", 14, WHITE, true);
        FrameLayout.LayoutParams titleParams = new FrameLayout.LayoutParams(-1, dp(36), Gravity.TOP);
        titleParams.setMargins(dp(20), dp(10), dp(20), 0);
        root.addView(playerTitleView, titleParams);
        setContentView(root);

        String url = playerUrl(item, season, episode);
        io.execute(() -> {
            try (java.io.InputStream in = getAssets().open("player.html");
                 java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
                String html = new String(out.toByteArray(), StandardCharsets.UTF_8)
                        .replace("__PLAYER_URL__", htmlEscape(url));
                runOnUiThread(() -> {
                    if (playerView != null) {
                        playerView.loadDataWithBaseURL("https://secondshow.app/", html, "text/html", "UTF-8", null);
                        playButton.requestFocus();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> toast("Could not open the BingeAPI player: " + shortError(e)));
            }
        });
    }

    private String playerUrl(MediaItem item, int season, int episode) {
        String path = "movie".equals(item.type) ? "/embed/movie/" + item.id
                : "/embed/tv/" + item.id + "/" + season + "/" + episode;
        StringBuilder url = new StringBuilder("https://bingeapi.st").append(path).append("?autoplay=1&theme=dark&right_click=0");
        String servers = prefs.getString("server_priority", "");
        String subtitle = prefs.getString("subtitle_language", "");
        if (!servers.isEmpty()) url.append("&servers=").append(enc(servers));
        if (!subtitle.isEmpty()) url.append("&sub_lang=").append(enc(subtitle)).append("&sub_os=1");
        return url.toString();
    }

    private TextView playerControl(LinearLayout row, String title, Runnable action, int width) {
        TextView button = action(title, 13);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(width), dp(50));
        p.rightMargin = dp(6);
        row.addView(button, p);
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private void seek(int seconds) {
        if (!playerReady || duration <= 0) { toast("Player is still loading."); return; }
        sendCommand("seek", Math.max(0, Math.min(duration, playhead + seconds)));
    }

    private void sendCommand(String command, Double value) {
        if (playerView == null) return;
        String js = "window.secondShowPlayerCommand&&window.secondShowPlayerCommand("
                + JSONObject.quote(command) + "," + (value == null ? "null" : value) + ");";
        playerView.evaluateJavascript(js, null);
    }

    private void showPlaybackOptions() {
        String[] choices = {"Subtitle language: " + subtitleName(),
                "Server priority: " + serverName()};
        new AlertDialog.Builder(this).setTitle("Playback options").setItems(choices, (dialog, which) -> {
            if (which == 0) chooseSubtitle();
            else chooseServers();
        }).setNegativeButton("Close", null).show();
    }

    private void changeVolume(double delta) {
        if (!playerReady) { toast("Player is still loading."); return; }
        volume = Math.max(0, Math.min(1, volume + delta));
        muted = volume == 0;
        sendCommand("volume", volume);
        if (muted) sendCommand("mute", null); else sendCommand("unmute", null);
        toast("Volume " + Math.round(volume * 100) + "%");
    }

    private void restartPlayerWithPreferences() {
        if (selectedItem == null) return;
        double resume = playhead;
        launchPlayer(selectedItem, currentSeason, currentEpisode, resume);
    }

    private void closePlayer() {
        if (playerView != null) {
            try { playerView.stopLoading(); playerView.removeJavascriptInterface("SecondShowBridge"); playerView.destroy(); }
            catch (Exception ignored) { }
            playerView = null;
        }
        screen = "details";
        if (selectedItem != null) renderDetails(selectedItem);
        else renderHome();
    }

    private final class PlayerBridge {
        @JavascriptInterface public void onPlayerEvent(String event, String info) {
            runOnUiThread(() -> playerEvent(event, info));
        }
    }

    private void playerEvent(String event, String info) {
        playerReady = true;
        if ("play".equals(event)) {
            playing = true;
            if (playButton != null) playButton.setText("Pause");
        } else if ("pause".equals(event) || "ended".equals(event)) {
            playing = false;
            if (playButton != null) playButton.setText("Play");
        } else if ("time".equals(event)) {
            playhead = number(info, playhead);
            updatePlayerTime();
            if (pendingSeek >= 0 && duration > 0) {
                double target = pendingSeek;
                pendingSeek = -1;
                handler.postDelayed(() -> sendCommand("seek", target), 900);
            }
        } else if ("duration".equals(event)) {
            duration = number(info, duration);
            updatePlayerTime();
        } else if ("serverchange".equals(event) && playerTitleView != null) {
            playerTitleView.setText(trim(info));
        } else if ("error".equals(event) && playerTitleView != null) {
            playerTitleView.setText("Player error: " + trim(info));
        }
    }

    private void updatePlayerTime() {
        if (timeView != null) timeView.setText(time(playhead) + " / " + time(duration));
    }

    private void renderSettingsFromPlayer() { renderSettings(); }

    private void openExternal(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { toast("Could not open the browser."); }
    }

    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }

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

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String shortError(Exception e) {
        String msg = e == null ? "Unknown error" : e.getMessage();
        if (msg == null || msg.trim().isEmpty()) return "Unknown error";
        return msg.length() > 120 ? msg.substring(0, 117) + "…" : msg;
    }

    private static String enc(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (Exception ignored) { return value; }
    }

    private String htmlEscape(String value) {
        return value.replace("&", "&amp;").replace("\"", "&quot;")
                .replace("<", "%3C").replace(">", "%3E");
    }

    private double number(String value, double fallback) {
        try { return Double.parseDouble(trim(value)); }
        catch (Exception ignored) { return fallback; }
    }

    private String trim(String value) {
        if (value == null) return "";
        return value.replace("\"", "").replace("\\", "").trim();
    }

    private String time(double seconds) {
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
        if (playerView != null) {
            try { playerView.stopLoading(); playerView.destroy(); } catch (Exception ignored) { }
            playerView = null;
        }
        io.shutdownNow();
        finishAndRemoveTask();
    }

    private void back() {
        if ("player".equals(screen)) closePlayer();
        else if ("details".equals(screen)) navigate(returnScreen);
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
                if (held >= LONG_BACK_MS) exitApp(); else back();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public void onBackPressed() { back(); }

    @Override protected void onResume() {
        super.onResume();
        immersive();
        if (playerView != null) playerView.onResume();
    }

    @Override protected void onPause() {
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
