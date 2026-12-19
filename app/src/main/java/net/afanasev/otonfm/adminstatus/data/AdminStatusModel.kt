package net.afanasev.otonfm.adminstatus.data

import com.google.firebase.Timestamp

data class AdminStatusModel(
    var text: String = "",
    var type: String = TYPE_NORMAL,
    @JvmField var isActive: Boolean = false,
    /** Nullable so a document with an explicit null still maps. */
    var updatedAt: Timestamp? = null,
) {
    val isUrgent: Boolean get() = type == TYPE_URGENT

    companion object {
        const val TYPE_NORMAL = "normal"
        const val TYPE_URGENT = "urgent"
    }
}
