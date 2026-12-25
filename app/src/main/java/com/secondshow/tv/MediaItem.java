package com.secondshow.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;

/** IMDb-backed item returned by Cinemeta and used directly by BingeAPI. */
public final class MediaItem {
    public final String id;
    public final String type; // "movie" or "series"
    public final String title;
    public final String description;
    public final String poster;
    public final String background;
    public final String releaseInfo;
    public final double rating;
    public final ArrayList<Episode> episodes;

    public MediaItem(String id, String type, String title, String description,
                     String poster, String background, String releaseInfo,
                     double rating, ArrayList<Episode> episodes) {
        this.id = id == null ? "" : id;
        this.type = "series".equals(type) ? "series" : "movie";
        this.title = title == null || title.trim().isEmpty() ? "Untitled" : title;
        this.description = description == null ? "" : description;
        this.poster = poster == null ? "" : poster;
        this.background = background == null ? "" : background;
        this.releaseInfo = releaseInfo == null ? "" : releaseInfo;
        this.rating = rating;
        this.episodes = episodes == null ? new ArrayList<>() : episodes;
    }

    public static MediaItem fromJson(JSONObject json, String fallbackType) {
        String type = json.optString("type", fallbackType);
        if (!"series".equals(type) && !"movie".equals(type)) type = fallbackType;
        JSONArray videos = json.optJSONArray("videos");
        ArrayList<Episode> episodes = new ArrayList<>();
        if (videos != null) {
            for (int i = 0; i < videos.length(); i++) {
                JSONObject value = videos.optJSONObject(i);
                if (value == null) continue;
                int season = value.optInt("season", 0);
                int episode = value.optInt("episode", 0);
                if (season > 0 && episode > 0) {
                    episodes.add(new Episode(season, episode,
                            value.optString("title", "Episode " + episode),
                            value.optString("released", "")));
                }
            }
        }
        String ratingText = json.optString("imdbRating", "");
        double rating = json.optDouble("imdbRating", 0.0);
        if (rating == 0.0 && !ratingText.isEmpty()) {
            try { rating = Double.parseDouble(ratingText); } catch (Exception ignored) { }
        }
        return new MediaItem(
                json.optString("id", ""),
                type,
                json.optString("name", json.optString("title", "")),
                json.optString("description", ""),
                json.optString("poster", ""),
                json.optString("background", ""),
                json.optString("releaseInfo", ""),
                rating,
                episodes
        );
    }

    public static MediaItem fromStoredJson(JSONObject json) {
        return fromJson(json, json.optString("type", "movie"));
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("id", id);
            json.put("type", type);
            json.put("name", title);
            json.put("description", description);
            json.put("poster", poster);
            json.put("background", background);
            json.put("releaseInfo", releaseInfo);
            json.put("imdbRating", rating);
            JSONArray videos = new JSONArray();
            for (Episode episode : episodes) videos.put(episode.toJson());
            json.put("videos", videos);
        } catch (JSONException ignored) { }
        return json;
    }

    public String key() { return id; }

    public boolean isSeries() { return "series".equals(type); }

    public static final class Episode {
        public final int season;
        public final int number;
        public final String title;
        public final String released;

        public Episode(int season, int number, String title, String released) {
            this.season = season;
            this.number = number;
            this.title = title == null ? "" : title;
            this.released = released == null ? "" : released;
        }

        JSONObject toJson() {
            JSONObject json = new JSONObject();
            try {
                json.put("season", season);
                json.put("episode", number);
                json.put("title", title);
                json.put("released", released);
            } catch (JSONException ignored) { }
            return json;
        }
    }
}
