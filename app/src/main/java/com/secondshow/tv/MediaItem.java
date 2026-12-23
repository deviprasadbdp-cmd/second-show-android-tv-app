package com.secondshow.tv;

import org.json.JSONObject;

/** Lightweight catalogue model shared by movie and TV screens. */
public final class MediaItem {
    public final int id;
    public final String type;
    public final String title;
    public final String overview;
    public final String posterPath;
    public final String backdropPath;
    public final String releaseDate;
    public final double rating;

    public MediaItem(int id, String type, String title, String overview,
                     String posterPath, String backdropPath, String releaseDate,
                     double rating) {
        this.id = id;
        this.type = type == null ? "movie" : type;
        this.title = title == null || title.trim().isEmpty() ? "Untitled" : title;
        this.overview = overview == null ? "" : overview;
        this.posterPath = posterPath == null ? "" : posterPath;
        this.backdropPath = backdropPath == null ? "" : backdropPath;
        this.releaseDate = releaseDate == null ? "" : releaseDate;
        this.rating = rating;
    }

    public static MediaItem fromJson(JSONObject value, String fallbackType) {
        String type = value.optString("media_type", fallbackType);
        if (!"tv".equals(type) && !"movie".equals(type)) type = fallbackType;
        String title = "tv".equals(type)
                ? value.optString("name", value.optString("original_name", ""))
                : value.optString("title", value.optString("original_title", ""));
        String date = "tv".equals(type)
                ? value.optString("first_air_date", "")
                : value.optString("release_date", "");
        return new MediaItem(
                value.optInt("id"),
                type,
                title,
                value.optString("overview", ""),
                value.optString("poster_path", ""),
                value.optString("backdrop_path", ""),
                date,
                value.optDouble("vote_average", 0.0)
        );
    }

    public String key() {
        return type + ":" + id;
    }

    public String posterUrl() {
        return posterPath.isEmpty() ? "" : "https://image.tmdb.org/t/p/w342" + posterPath;
    }

    public String backdropUrl() {
        return backdropPath.isEmpty() ? "" : "https://image.tmdb.org/t/p/w780" + backdropPath;
    }
}
