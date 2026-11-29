package net.requestar.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private static final String DEFAULT_ADDRESS = "";
    private static final int INK = 0xfff0ede8;
    private static final int MUTED = 0xffb9b3ae;
    private static final int ACCENT = 0xfff9bc8b;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private LinearLayout page;
    private LinearLayout results;
    private SharedPreferences preferences;
    private Lidarr lidarr;
    private Runnable back;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        preferences = getSharedPreferences("connection", MODE_PRIVATE);
        try {
            String key = Secrets.load(preferences);
            if (!key.isEmpty()) lidarr = new Lidarr(preferences.getString("address", DEFAULT_ADDRESS), key);
        } catch (Exception ignored) {
            // A reset keystore requires signing in again.
        }
        if (lidarr == null) settings();
        else home();
    }

    @Override public void onBackPressed() {
        if (back == null) super.onBackPressed();
        else back.run();
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private void screen(String title, Runnable previous) {
        back = previous;
        getWindow().setStatusBarColor(0xff171519);
        getWindow().setNavigationBarColor(0xff171519);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xff171519);
        page = column();
        page.setPadding(dp(22), dp(20), dp(22), dp(28));
        scroll.addView(page);
        setContentView(scroll);
        if (previous != null) button(page, "‹  Back", previous, false);
        TextView heading = label(page, title, 32, INK);
        heading.setTypeface(null, Typeface.BOLD);
    }

    private void settings() {
        screen("Connect to Lidarr", lidarr == null ? null : this::home);
        label(page, "Use your Lidarr address with Tailscale connected.", 15, MUTED);
        EditText address = field(page, "Server address", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(preferences.getString("address", DEFAULT_ADDRESS));
        EditText key = field(page, "API key", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setSaveEnabled(false);
        button(page, "Test and save connection", () -> {
            String endpoint = address.getText().toString().trim();
            String secret = key.getText().toString().trim();
            run("Connecting to Lidarr…", () -> {
                Lidarr candidate = new Lidarr(endpoint, secret);
                JSONObject status = candidate.status();
                if (!"Lidarr".equalsIgnoreCase(status.optString("appName"))) {
                    throw new IllegalArgumentException("That address did not return Lidarr system status.");
                }
                Secrets.save(preferences, candidate.address, secret);
                return candidate;
            }, candidate -> {
                lidarr = candidate;
                home();
            });
        }, true);
    }

    private void home() {
        screen("Requestarr", null);
        label(page, "Add music to your Lidarr library", 16, MUTED);
        EditText query = field(page, "Search artists or albums", InputType.TYPE_CLASS_TEXT);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        Runnable search = () -> {
            String term = query.getText().toString().trim();
            if (term.isEmpty()) {
                query.setError("Enter an artist or album name.");
                return;
            }
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(query.getWindowToken(), 0);
            run("Searching Lidarr…", () -> lidarr.find(term), this::showMatches);
        };
        query.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            search.run();
            return true;
        });
        button(page, "Search library catalog", search, true);
        button(page, "Connection settings", this::settings, false);
        results = column();
        page.addView(results);
    }

    private void showMatches(JSONArray matches) {
        results.removeAllViews();
        if (matches.length() == 0) label(results, "No matching artists or albums.", 16, MUTED);
        for (int i = 0; i < matches.length(); i++) {
            JSONObject match = matches.optJSONObject(i);
            if (match == null) continue;
            JSONObject album = match.optJSONObject("album");
            JSONObject artist = match.optJSONObject("artist");
            JSONObject item = album == null ? artist : album;
            if (item == null) continue;
            if (album != null && album.optJSONObject("artist") == null && artist != null) {
                try {
                    album.put("artist", artist);
                } catch (org.json.JSONException e) {
                    throw new IllegalStateException(e);
                }
            }
            LinearLayout card = card(results);
            JSONObject albumArtist = album == null ? null : album.optJSONObject("artist");
            label(card, name(item, album != null), 20, INK);
            label(card, album == null ? "Artist" : "Album"
                    + (albumArtist == null ? "" : " · " + name(albumArtist, false)), 14, MUTED);
            button(card, item.optInt("id") > 0 ? "Open library item" : "Add to library",
                    () -> choose(item, album != null), false);
        }
    }

    private void choose(JSONObject item, boolean album) {
        if (item.optInt("id") > 0) {
            itemScreen(item, album);
            return;
        }
        JSONObject artist = album ? item.optJSONObject("artist") : item;
        if (artist == null) {
            notifyUser("Lidarr did not include an artist for this album.");
            return;
        }
        if (album && artist.optInt("id") > 0) {
            new AlertDialog.Builder(this).setTitle("Add " + name(item, true) + "?")
                    .setPositiveButton("Add", (dialog, which) -> add(item, true, null, 0, 0, "all", "all"))
                    .setNegativeButton("Cancel", null).show();
            return;
        }
        run("Loading library options…", () -> new JSONArray().put(lidarr.list("rootfolder"))
                .put(lidarr.list("qualityprofile")).put(lidarr.list("metadataprofile")),
                options -> addScreen(item, album, options));
    }

    private void addScreen(JSONObject item, boolean album, JSONArray options) {
        screen(name(item, album), this::home);
        JSONArray roots = options.optJSONArray(0);
        JSONArray qualities = options.optJSONArray(1);
        JSONArray metadata = options.optJSONArray(2);
        if (roots.length() == 0 || qualities.length() == 0 || metadata.length() == 0) {
            label(page, "Set up a root folder and profiles in Lidarr to add music.", 16, MUTED);
            return;
        }
        Spinner root = choices("Root folder", names(roots, "path"));
        Spinner quality = choices("Quality profile", names(qualities, "name"));
        Spinner profile = choices("Metadata profile", names(metadata, "name"));
        Runnable selectDefaults = () -> {
            JSONObject folder = roots.optJSONObject(root.getSelectedItemPosition());
            selectId(quality, qualities, folder.optInt("defaultQualityProfileId"));
            selectId(profile, metadata, folder.optInt("defaultMetadataProfileId"));
        };
        root.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                selectDefaults.run();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        Spinner monitor = choices("Monitor", new String[]{"All albums", "None"});
        Spinner future = choices("Monitor new albums", new String[]{"All albums", "None"});
        button(page, album ? "Add album" : "Add artist", () -> add(item, album,
                roots.optJSONObject(root.getSelectedItemPosition()),
                qualities.optJSONObject(quality.getSelectedItemPosition()).optInt("id"),
                metadata.optJSONObject(profile.getSelectedItemPosition()).optInt("id"),
                monitor.getSelectedItemPosition() == 0 ? "all" : "none",
                future.getSelectedItemPosition() == 0 ? "all" : "none"), true);
    }

    private void add(JSONObject item, boolean album, JSONObject root, int quality, int metadata,
                     String monitor, String future) {
        run("Adding to Lidarr…", () -> lidarr.add(item, album, root, quality, metadata, monitor, future),
                added -> itemScreen(added, album));
    }

    private void itemScreen(JSONObject item, boolean album) {
        screen(name(item, album), this::home);
        int id = item.optInt("id");
        if (id <= 0) {
            label(page, "Lidarr did not return a library ID. Search for this item again.", 16, MUTED);
            return;
        }
        button(page, "Interactive Search", () ->
                run("Searching configured indexers…",
                        () -> lidarr.list("release?" + (album ? "albumId=" : "artistId=") + id),
                        releases -> releaseScreen(item, album, releases)), true);
    }

    private void releaseScreen(JSONObject item, boolean album, JSONArray releases) {
        screen("Interactive Search", () -> itemScreen(item, album));
        label(page, name(item, album), 18, MUTED);
        if (releases.length() == 0) label(page, "Lidarr returned no releases.", 16, MUTED);
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.optJSONObject(i);
            if (release == null) continue;
            LinearLayout card = card(page);
            String title = release.optString("title", "Untitled release");
            label(card, title, 18, INK);
            JSONObject quality = release.optJSONObject("quality");
            JSONObject format = quality == null ? null : quality.optJSONObject("quality");
            String description = release.optString("indexer");
            if (format != null) description += " · " + format.optString("name");
            description += String.format(Locale.US, " · %.2f GiB", release.optLong("size") / 1073741824.0);
            if (!release.isNull("seeders")) description += " · " + release.optInt("seeders") + " seeders";
            if (!release.isNull("leechers")) description += " · " + release.optInt("leechers") + " leechers";
            label(card, description, 14, MUTED);
            JSONArray rejections = release.optJSONArray("rejections");
            if (rejections != null) {
                for (int j = 0; j < rejections.length(); j++) {
                    label(card, rejections.optString(j), 14, ACCENT);
                }
            }
            if (!release.isNull("guid") && !release.isNull("indexerId")) {
                Button queue = button(card, "Queue release", null, false);
                queue.setOnClickListener(view -> new AlertDialog.Builder(this).setTitle("Queue release?")
                        .setMessage(title)
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Queue", (dialog, which) -> run("Sending to Lidarr…", () -> {
                            lidarr.grab(release);
                            return true;
                        }, accepted -> {
                            queue.setText("Queued");
                            queue.setEnabled(false);
                        })).show());
            }
        }
    }

    private <T> void run(String message, Callable<T> action, Consumer<T> success) {
        ProgressDialog progress = ProgressDialog.show(this, null, message, true, false);
        worker.execute(() -> {
            try {
                T response = action.call();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    progress.dismiss();
                    success.accept(response);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    progress.dismiss();
                    notifyUser(e.getMessage() == null ? "Could not complete the Lidarr request." : e.getMessage());
                });
            }
        });
    }

    private void notifyUser(String message) {
        new AlertDialog.Builder(this).setMessage(message).setPositiveButton("OK", null).show();
    }

    private String name(JSONObject item, boolean album) {
        return item.optString(album ? "title" : "artistName", album ? "Album" : "Artist");
    }

    private String[] names(JSONArray items, String field) {
        String[] labels = new String[items.length()];
        for (int i = 0; i < labels.length; i++) labels[i] = items.optJSONObject(i).optString(field);
        return labels;
    }

    private void selectId(Spinner dropdown, JSONArray items, int id) {
        for (int i = 0; i < items.length(); i++) {
            if (items.optJSONObject(i).optInt("id") == id) {
                dropdown.setSelection(i);
                return;
            }
        }
    }

    private Spinner choices(String title, String[] values) {
        label(page, title, 15, MUTED);
        Spinner dropdown = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        dropdown.setAdapter(adapter);
        dropdown.setMinimumHeight(dp(48));
        page.addView(dropdown);
        return dropdown;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = column();
        card.setPadding(dp(16), dp(12), dp(16), dp(10));
        card.setBackground(shape(0xff28242b));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(12);
        parent.addView(card, params);
        return card;
    }

    private TextView label(LinearLayout parent, String value, int size, int color) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextColor(color);
        text.setTextSize(size);
        text.setPadding(0, dp(5), 0, dp(5));
        parent.addView(text);
        return text;
    }

    private EditText field(LinearLayout parent, String hint, int type) {
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setInputType(type);
        field.setHint(hint);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setPadding(dp(14), dp(8), dp(14), dp(8));
        field.setBackground(shape(0xff28242b));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(52));
        params.topMargin = dp(12);
        parent.addView(field, params);
        return field;
    }

    private Button button(LinearLayout parent, String title, Runnable action, boolean primary) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(title);
        button.setTextColor(primary ? 0xff2e1a13 : ACCENT);
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(primary ? ACCENT : 0xff38303a));
        if (action != null) button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(54));
        params.topMargin = dp(5);
        parent.addView(button, params);
        return button;
    }

    private GradientDrawable shape(int color) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(14));
        return background;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
