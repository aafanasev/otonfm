package net.afanasev.otonfm.theme.data

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM,
    ARTWORK;

    companion object {
        /** The theme until the user picks one, and on the first frame, before the saved one loads. */
        val DEFAULT = ARTWORK
    }
}
