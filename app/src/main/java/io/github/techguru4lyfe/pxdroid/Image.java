package io.github.techguru4lyfe.pxdroid;


/** An official Android Emulator system image on Google's server. */
enum Image {
    N_MR1("android-25", "https://dl.google.com/android/repository/sys-img/google_apis/arm64-v8a-25_r20.zip",
            "08617b7edaa438d062a08bfb387632b33a75f7cabb6729b4803fa3dcef584332", 740445031L);

    final String dir, url, sha256;
    final long size;

    Image(String dir, String url, String sha256, long size) { this.dir = dir; this.url = url; this.sha256 = sha256; this.size = size; }
}
