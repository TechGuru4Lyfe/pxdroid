package io.github.techguru4lyfe.pxdroid;


/** An official Android Emulator system image on Google's server. */
enum Image {
    N_MR1(25, "25_r20", "08617b7edaa438d062a08bfb387632b33a75f7cabb6729b4803fa3dcef584332", 740445031L),
    O(26, "26_r03", "d004708c0792c97ded8f7f9f8d341eac9534437b3dcd1b9b4b7f5589b35203d3", 733331565L),
    P(28, "28_r02", "b71e924e08b18cb176b3466aa16f4b1f27778017f82223b70eac709a065ed706", 857120029L),
    Q(29, "29_r13", "6f6afee33bd33576e88f5a3dc72ce525da89b31dfe0451f7e857175c10e20091", 1170273162L),
    R(30, "30_r16", "097c2808a738ba4c19038b75a085750dd61a7178c0234b14ac5f8270dd8cff54", 1244324730L);

    final int api;
    final String dir, url, sha256;
    final long size;

    Image(int api, String rev, String sha256, long size) {
        this.api = api;
        dir = "android-" + api;
        url = "https://dl.google.com/android/repository/sys-img/google_apis/arm64-v8a-" + rev + ".zip";
        this.sha256 = sha256;
        this.size = size;
    }

    /** Android 7.1 draws by itself; later ones hand their OpenGL ES to this phone. */
    boolean gl() { return api > 25; }

    /** the files the emulated phone needs; Android 10 and 11 have the vendor partition inside system.img */
    String[] files() {
        return api == 26 || api == 28 ? new String[]{"system.img", "ramdisk.img", "kernel-ranchu", "vendor.img"}
                : new String[]{"system.img", "ramdisk.img", "kernel-ranchu"};
    }
}
