package com.samp.mobile.launcher.data;

public class StoryItem {
    public final int id;
    public final String badge;
    public final String title;
    public final String subtitle;
    public final String image;
    public final String actionUrl;
    public final String actionLabel;

    public StoryItem(int id, String badge, String title, String subtitle, String image, String actionUrl, String actionLabel) {
        this.id = id;
        this.badge = badge != null ? badge : "";
        this.title = title != null ? title : "";
        this.subtitle = subtitle != null ? subtitle : "";
        this.image = image != null ? image : "";
        this.actionUrl = actionUrl != null ? actionUrl : "";
        this.actionLabel = actionLabel != null ? actionLabel : "";
    }
}
