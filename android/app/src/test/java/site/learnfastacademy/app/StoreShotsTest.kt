package site.learnfastacademy.app

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.util.TimeZone

/**
 * Store screenshots of the real app. Runs only with -PlfaShots=<folder>; the account comes from
 * -PlfaUser / -PlfaPass (never stored in code). Uses whatever server -PLFA_API_BASE_URL points at.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xxhdpi")
class StoreShotsTest {
    @get:Rule val rule = createEmptyComposeRule()

    private val out: String? = System.getProperty("lfa.shots")
    private lateinit var scenario: ActivityScenario<MainActivity>

    private fun waitText(text: String, ms: Long = 30_000) =
        rule.waitUntil(ms) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun settle(ms: Long = 2_500) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) { rule.waitForIdle(); Thread.sleep(100) }
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        settle()
        lateinit var bmp: Bitmap
        scenario.onActivity { a ->
            val v = a.window.decorView
            bmp = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            Canvas(bmp).also { c -> c.drawColor(Color.WHITE); v.draw(c) }
        }
        File(out!!).mkdirs()
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("SHOT $name ${bmp.width}x${bmp.height}")
    }

    private fun tap(text: String) = rule.onAllNodesWithText(text).onFirst().performClick()

    @Test fun storeShots() {
        assumeTrue(out != null)
        FakeAndroidKeyStore.install()
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Karachi"))
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.CAMERA)
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val caps = ShadowNetworkCapabilities.newInstance()
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        scenario = ActivityScenario.launch(MainActivity::class.java)
        waitText("Welcome back")
        shot("00_sign_in")
        rule.onAllNodesWithText("Mobile, username, email or roll no.").onFirst().performTextInput(System.getProperty("lfa.user")!!)
        rule.onAllNodesWithText("Password").onFirst().performTextInput(System.getProperty("lfa.pass")!!)
        tap("Sign in")
        waitText("Library", 60_000)
        settle(8_000)
        shot("01_home")
        val steps = listOf(
            listOf("Library") to "02_library_books",
            listOf("Videos") to "03_library_videos",
            listOf("Tasks") to "04_homework",
            listOf("Tests & MCQs") to "05_tests",
            listOf("Progress") to "06_progress",
            listOf("More") to "07_more",
        )
        for ((taps, name) in steps) {
            runCatching { taps.forEach { tap(it); settle(4_000) }; shot(name) }.onFailure { println("STEP $name failed: $it") }
        }
        scenario.close()
    }
}
