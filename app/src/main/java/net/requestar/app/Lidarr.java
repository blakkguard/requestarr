package net.requestar.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

final class Lidarr {
    final String address;
    private final String key;

    Lidarr(String address, String key) {
        URI uri = URI.create(address);
        if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null
                || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
            throw new IllegalArgumentException("Enter a valid HTTP or HTTPS Lidarr address.");
        }
        if (key.isEmpty()) throw new IllegalArgumentException("Enter your Lidarr API key.");
        this.address = address.replaceAll("/+$", "");
        this.key = key;
    }

    JSONArray find(String term) throws Exception {
        return list("search?term=" + URLEncoder.encode(term, "UTF-8"));
    }

    JSONArray list(String path) throws Exception {
        return (JSONArray) request(path, null);
    }

    JSONObject status() throws Exception {
        return (JSONObject) request("system/status", null);
    }

    JSONObject add(JSONObject entry, boolean album, JSONObject root,
                   int quality, int metadata, String monitor, String future) throws Exception {
        JSONObject item = new JSONObject(entry.toString());
        item.remove("id");
        item.put("monitored", true);
        JSONObject artist = album ? item.getJSONObject("artist") : item;
        if (artist.optInt("id") <= 0 || !album) {
            artist.remove("id");
            artist.remove("path");
            artist.put("rootFolderPath", root.getString("path"));
            artist.put("qualityProfileId", quality);
            artist.put("metadataProfileId", metadata);
            artist.put("monitored", true);
            artist.put("monitorNewItems", future);
            artist.put("addOptions", new JSONObject().put("monitor", monitor)
                    .put("monitored", true).put("searchForMissingAlbums", false));
        }
        if (album) {
            item.put("addOptions", new JSONObject().put("searchForNewAlbum", false));
        }
        return (JSONObject) request(album ? "album" : "artist", item);
    }

    void grab(JSONObject release) throws Exception {
        request("release", new JSONObject().put("guid", release.getString("guid"))
                .put("indexerId", release.getInt("indexerId")));
    }

    private Object request(String path, JSONObject body) throws Exception {
        HttpURLConnection connection = (HttpURLConnection)
                URI.create(address + "/api/v1/" + path).toURL().openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(120000);
            connection.setRequestProperty("X-Api-Key", key);
            connection.setRequestProperty("Accept", "application/json");
            if (body != null) {
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setFixedLengthStreamingMode(bytes.length);
                try (java.io.OutputStream output = connection.getOutputStream()) {
                    output.write(bytes);
                }
            }
            int code = connection.getResponseCode();
            if (code == 401 || code == 403) throw new IOException("Lidarr rejected the API key.");
            if (code < 200 || code >= 300) throw new IOException("Lidarr returned HTTP " + code + ".");
            try (InputStream stream = connection.getInputStream()) {
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int count;
                while ((count = stream.read(buffer)) != -1) data.write(buffer, 0, count);
                String json = data.toString("UTF-8");
                return json.trim().isEmpty() ? null : new JSONTokener(json).nextValue();
            }
        } finally {
            connection.disconnect();
        }
    }
}
