package com.samp.mobile.launcher.data;

public class FilesData {

    private final String name;
    private final long size;
    private final String path;
    private final String url;
    private final String crc32;

    public FilesData(String name, long size, String path, String url) {
        this(name, size, path, url, "");
    }

    public FilesData(String name, long size, String path, String url, String crc32) {
        this.name = name;
        this.size = size;
        this.path = path;
        this.url = url;
        this.crc32 = crc32 != null ? crc32.toLowerCase() : "";
    }

    public String getName() {
        return name;
    }

    public long getSize() {
        return size;
    }

    public String getPath() {
        return path;
    }

    public String getUrl() {
        return url;
    }

    public String getCrc32() {
        return crc32;
    }
}
