package net.afanasev.otonfm.player.data

/** Where the stream, track data, and station images come from. */
enum class StreamRoute {
    /** radio.co itself. */
    DIRECT,

    /** Our relay of radio.co, for listeners whose network blocks it (e.g. in Russia). */
    RELAY,
}
