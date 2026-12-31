package io.github.techguru4lyfe.pxdroid;


/** The Pixels with a Qualcomm chip, and the Android version each one was sold with. */
enum Model {
    PIXEL("Pixel", "sailfish", "Snapdragon 821", 2016, "7.1", Image.N_MR1, 720, 1280, 280),
    PIXEL_XL("Pixel XL", "marlin", "Snapdragon 821", 2016, "7.1", Image.N_MR1, 720, 1280, 280),
    PIXEL_2("Pixel 2", "walleye", "Snapdragon 835", 2017, "8.0", Image.O, 720, 1280, 280),
    PIXEL_2_XL("Pixel 2 XL", "taimen", "Snapdragon 835", 2017, "8.0", Image.O, 720, 1440, 280),
    PIXEL_3("Pixel 3", "blueline", "Snapdragon 845", 2018, "9", Image.P, 720, 1440, 293),
    PIXEL_3_XL("Pixel 3 XL", "crosshatch", "Snapdragon 845", 2018, "9", Image.P, 720, 1480, 280),
    PIXEL_3A("Pixel 3a", "sargo", "Snapdragon 670", 2019, "9", Image.P, 720, 1480, 293),
    PIXEL_3A_XL("Pixel 3a XL", "bonito", "Snapdragon 670", 2019, "9", Image.P, 720, 1440, 267),
    PIXEL_4("Pixel 4", "flame", "Snapdragon 855", 2019, "10", Image.Q, 720, 1520, 293),
    PIXEL_4_XL("Pixel 4 XL", "coral", "Snapdragon 855", 2019, "10", Image.Q, 720, 1520, 280),
    PIXEL_4A("Pixel 4a", "sunfish", "Snapdragon 730G", 2020, "10", Image.Q, 720, 1560, 293),
    PIXEL_4A_5G("Pixel 4a (5G)", "bramble", "Snapdragon 765G", 2020, "11", Image.R, 720, 1560, 280),
    PIXEL_5("Pixel 5", "redfin", "Snapdragon 765G", 2020, "11", Image.R, 720, 1560, 293),
    PIXEL_5A("Pixel 5a", "barbet", "Snapdragon 765G", 2021, "11", Image.R, 720, 1600, 280);

    final String title, code, chip, android;
    final int year, w, h, dpi;
    final Image image;

    /** w, h and dpi are two thirds (XL: half) of the real panel, so everything keeps its real size on screen. */
    Model(String title, String code, String chip, int year, String android, Image image, int w, int h, int dpi) {
        this.title = title; this.code = code; this.chip = chip; this.year = year; this.android = android;
        this.image = image; this.w = w; this.h = h; this.dpi = dpi;
    }
}
