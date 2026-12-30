package net.afanasev.otonfm.screenshots

import net.afanasev.otonfm.chat.data.MessageModel
import net.afanasev.otonfm.chat.data.MessageType
import net.afanasev.otonfm.player.ui.components.TrackTitle

/** What a store screenshot of the playing screen shows. */
internal class DemoTrack(
    /** A file in the test resources, under `store-screenshots`. */
    val artwork: String,
    /** Short enough to fit one line on a phone: a longer title is caught in the middle of scrolling. */
    val title: TrackTitle,
    val nextTrackTitle: String,
)

/**
 * The values the store screenshots are drawn from, the same in every locale. The text comes from the
 * phone screenshots that were on Google Play in December 2026 (`media/screenshots-v2`).
 */
internal object StoreScreenshotData {

    // TODO(store-screenshots): a light artwork.
    val sakhaTrack = DemoTrack(
        artwork = "artwork-light.png",
        title = TrackTitle.parse("Айса - Ханна баарый"),
        nextTrackTitle = "OTON FM - Ырыа-тойук",
    )

    // TODO(store-screenshots): a dark artwork.
    val englishTrack = DemoTrack(
        artwork = "artwork-dark.png",
        title = TrackTitle.parse("Electric Guest - 24-7"),
        nextTrackTitle = "Tinashe - Nasty",
    )

    /**
     * Oldest first, spelled as the listeners wrote them, and only as many as fit the sheet. An emoji
     * newer than Robolectric's font, such as the smiling face with a tear, draws as an empty box.
     */
    val chatMessages = listOf(
        message("Mi", "yakutia", "Лена торообут куннунэн э5эрдэ!"),
        message("Кэбээйи", "yakutia", "Кэбээйилэргэ уруй айхал"),
        message("Declanq", "yakutia", "отон фм ханнык частота баар радиога"),
        message("OTON FM STUDIO", "🇺🇸", "Дорообо, биһигини интернеккэ эрэ истиэххэ сөп"),
        message("Smokey", "🇨🇦", "👋"),
        message("Smokey", "🇨🇦", "тута иһиккитин сууйа сылдьын😁"),
        message("OTON FM STUDIO", "🇺🇸", "Thanksgiving саҕаланна!"),
        message("LOS ANGELES STUDIO", "🇺🇸", "🦃🦃🦃"),
        message("Мирослав", "🇰🇿", "Бырааьынньыгынан✨"),
        message(
            "Мирослав",
            "🇰🇿",
            "Олимпия - сана ырыатын холбуоххут? 🙏🏻 Чао бомбито игин диэн тыллаах, не Дьукээбил😅",
        ),
        message("Мирослав", "🇰🇿", "Махтал!"),
        announcement("Дорообо, билигин көрдүөм, баар быһылаах этэ"),
        announcement("Сотору кэлиэ 🙌"),
    ).mapIndexed { index, message -> message.copy(id = "$index") }

    /** [flag] is `yakutia`, which is a drawable, or an emoji. */
    private fun message(author: String, flag: String, text: String) =
        MessageModel(authorName = author, authorFlag = flag, text = text)

    private fun announcement(text: String) =
        MessageModel(type = MessageType.ADMIN_ANNOUNCEMENT.value, text = text)
}
