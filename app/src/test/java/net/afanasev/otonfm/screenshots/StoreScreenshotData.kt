package net.afanasev.otonfm.screenshots

import net.afanasev.otonfm.chat.data.MessageModel
import net.afanasev.otonfm.player.ui.components.TrackTitle

/** What a store screenshot of the playing screen shows. */
internal class DemoTrack(
    /** A file in the test resources, under `store-screenshots`. */
    val artwork: String,
    /** Short enough to fit one line on a phone: a longer title is caught in the middle of scrolling. */
    val title: TrackTitle,
    val nextTrackTitle: String,
)

/** The values the store screenshots are drawn from, the same in every locale. */
internal object StoreScreenshotData {

    // TODO(store-screenshots): the Sakha track, its next track, and a light artwork.
    val sakhaTrack = DemoTrack(
        artwork = "artwork-light.png",
        title = TrackTitle.parse("Дайаана - Үрдүккэ көттөрбүн"),
        nextTrackTitle = "OTON FM - Ырыа-тойук",
    )

    // TODO(store-screenshots): the English track, its next track, and a dark artwork.
    val englishTrack = DemoTrack(
        artwork = "artwork-dark.png",
        title = TrackTitle.parse("Massive Attack - Teardrop"),
        nextTrackTitle = "Portishead - Glory Box",
    )

    // TODO(store-screenshots): the chat messages, oldest first. Authors use the yakutia flag, which
    //  is a drawable: the other flags are emoji, which may not draw here.
    val chatMessages = listOf(
        message("Айаал", "Дорообо! 👋"),
        message("Сардаана", "Үтүө киэһэнэн!"),
        message("Нюргун", "Бэрт ырыа"),
        message("Туйаара", "Привет из Якутска!"),
        message("Айаал", "Всем хорошего вечера"),
        message("Сардаана", "Махтал, OTON FM!"),
    ).mapIndexed { index, message -> message.copy(id = "$index") }

    private fun message(author: String, text: String) =
        MessageModel(authorName = author, authorFlag = "yakutia", text = text)
}
