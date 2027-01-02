package net.afanasev.otonfm.screenshots

import android.app.Application
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.SuccessResult
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.afanasev.otonfm.MainScreen
import net.afanasev.otonfm.chat.ui.ChatScreen
import net.afanasev.otonfm.common.navigation.RouteBottomSheet
import net.afanasev.otonfm.common.ui.style.OtonFmTheme
import net.afanasev.otonfm.player.ui.PlayerContent
import net.afanasev.otonfm.player.ui.components.Background
import net.afanasev.otonfm.player.ui.components.PlayerButtonState
import net.afanasev.otonfm.player.ui.components.TrackTitle
import net.afanasev.otonfm.player.ui.components.background.winter.WinterScene
import net.afanasev.otonfm.player.ui.components.background.winter.WinterSceneContent
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The devices the screenshots are taken on. Each matches the shape of the editor's device frame. */
internal enum class StoreDevice(val folder: String, val qualifiers: String) {
    PHONE("phone", "w360dp-h780dp-port-xxhdpi"),
    TABLET_7("tablet7", "w600dp-h960dp-port-xhdpi"),
    TABLET_10("tablet10", "w800dp-h1280dp-port-xhdpi"),
}

/**
 * Draws the Play Store screenshots on the JVM, with no emulator, into the folder the editor in
 * `tools/store-screenshots` reads. Run them with `-PstoreScreenshots` (see AGENTS.md).
 */
@OptIn(DelicateCoilApi::class, ExperimentalMaterial3Api::class, ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Not OtonFmApplication, which starts Remote Config.
@Config(application = Application::class)
internal class StoreScreenshotsTest(private val device: StoreDevice, private val locale: String) {

    private val composeRule = createComposeRule()

    // The compose rule starts its activity before @Before runs, so the device has to be set first.
    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(object : ExternalResource() {
            override fun before() {
                RuntimeEnvironment.setQualifiers("$locale-${device.qualifiers}")
            }
        })
        .around(composeRule)

    @Before
    fun setUp() {
        composeRule.mainClock.autoAdvance = false
        SingletonImageLoader.setUnsafe { context ->
            ImageLoader.Builder(context).components { add(DemoArtworkInterceptor) }.build()
        }
    }

    @After
    fun tearDown() {
        SingletonImageLoader.reset()
    }

    @Test
    fun idle() = capture("01-idle") {
        HomeScreen(
            artwork = null,
            title = TrackTitle(song = ""),
            nextTrackTitle = "",
            buttonState = PlayerButtonState.PAUSED,
        )
    }

    @Test
    fun playingSakha() = capture("02-playing-sakha") {
        PlayingScreen(StoreScreenshotData.sakhaTrack)
    }

    @Test
    fun playingEnglish() {
        assumeTrue(device == StoreDevice.PHONE)
        capture("03-playing-english") { PlayingScreen(StoreScreenshotData.englishTrack) }
    }

    @Test
    fun chat() {
        assumeTrue(device == StoreDevice.PHONE)
        capture("04-chat") {
            PlayingScreen(StoreScreenshotData.sakhaTrack)
            RouteBottomSheet(onDismissRequest = {}) {
                ChatScreen(
                    messages = StoreScreenshotData.chatMessages,
                    pinnedMessage = null,
                    audioSubmission = null,
                    inputText = "",
                    canSend = true,
                    containsProfanity = false,
                    onTextChange = {},
                    onSend = {},
                    onAudioSubmissionClick = {},
                )
            }
        }
    }

    private fun capture(name: String, content: @Composable () -> Unit) {
        composeRule.setContent {
            OtonFmTheme(isDarkMode = true) {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    // Robolectric has no system bars, so leave the status bar's space here.
                    Box(Modifier.padding(innerPadding).padding(top = 24.dp)) { content() }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(CAPTURE_TIME_MS)
        captureScreenRoboImage(File("$SCREENSHOTS_DIR/${device.folder}/$locale/$name.png"))
    }

    companion object {
        /**
         * When the artwork's tilt passes through level: half of its 5.5 s swing. The chat sheet has
         * slid in and the fades are over by then.
         */
        private const val CAPTURE_TIME_MS = 2_750L

        /** Relative to the module, where Gradle runs the tests. */
        private const val SCREENSHOTS_DIR = "../tools/store-screenshots/public/screenshots/android"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} {1}")
        fun parameters(): List<Array<Any>> = StoreDevice.entries.flatMap { device ->
            listOf("ru", "en").map { locale -> arrayOf(device, locale) }
        }
    }
}

@Composable
private fun PlayingScreen(track: DemoTrack) {
    HomeScreen(
        artwork = track.artwork,
        title = track.title,
        nextTrackTitle = track.nextTrackTitle,
        buttonState = PlayerButtonState.PLAYING,
    )
}

@Composable
private fun HomeScreen(
    artwork: String?,
    title: TrackTitle,
    nextTrackTitle: String,
    buttonState: PlayerButtonState,
) {
    MainScreen(
        adminStatus = null,
        isDarkMode = true,
        onShareClick = {},
        onMenuClick = {},
        onChatClick = {},
        background = { modifier ->
            if (artwork == null) {
                // Background picks a random winter scene and keeps moving, so draw one still.
                WinterSceneContent(WinterScene.Aurora, time = { 12f }, modifier = modifier)
            } else {
                Background(artworkUri = artwork, modifier = modifier)
            }
        },
        player = { modifier, footer ->
            PlayerContent(
                artworkUri = artwork,
                title = title,
                nextTrackTitle = nextTrackTitle,
                buttonState = buttonState,
                onPlayClick = {},
                isDarkMode = true,
                modifier = modifier,
                footer = footer,
            )
        },
    )
}

/**
 * Answers requests for a demo artwork with the image from the test resources. It says the image came
 * from the memory cache, so Coil doesn't crossfade it: that fade runs on the real clock, not the
 * test's.
 */
private object DemoArtworkInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain) =
        when (val data = chain.request.data) {
            is String -> SuccessResult(
                image = load(data).asImage(),
                request = chain.request,
                dataSource = DataSource.MEMORY_CACHE,
            )
            // No artwork: Coil fails the request and shows the default one.
            else -> chain.proceed()
        }

    private fun load(name: String) =
        checkNotNull(javaClass.getResourceAsStream("/store-screenshots/$name")) { "No $name" }
            .use(BitmapFactory::decodeStream)
}
