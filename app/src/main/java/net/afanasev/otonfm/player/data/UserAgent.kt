package net.afanasev.otonfm.player.data

import net.afanasev.otonfm.BuildConfig

/** Sent with the stream and track data requests, so the relay's logs show who listens. */
internal const val USER_AGENT = "OtonFM-Android/${BuildConfig.VERSION_NAME}"
