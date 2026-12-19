package net.afanasev.otonfm.auth.data

import com.google.firebase.Timestamp

data class UserModel(
    var displayName: String = "",
    var countryFlag: String = "",
    @JvmField var isAdmin: Boolean = false,
    @JvmField var isPremium: Boolean = false,
    var lastMessageAt: Timestamp? = null,
    // Nullable so a document with an explicit null still maps.
    var createdAt: Timestamp? = null,
)
