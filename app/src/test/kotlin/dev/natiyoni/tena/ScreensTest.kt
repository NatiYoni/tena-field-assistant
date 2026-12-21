package dev.natiyoni.tena

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import dev.natiyoni.tena.core.Assessment
import dev.natiyoni.tena.core.Kind
import dev.natiyoni.tena.core.Record
import dev.natiyoni.tena.data.ChildDetails
import dev.natiyoni.tena.data.json
import dev.natiyoni.tena.ui.TenaTheme
import dev.natiyoni.tena.ui.TenaUi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Walks through the app the way a health worker would and saves a picture of each screen. Names are made up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TestApp::class, qualifiers = "w411dp-h891dp-420dpi")
class ScreensTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as TestApp

    private fun picture(name: String) = compose.onRoot().captureRoboImage("build/screens/$name.png")
    /** The database answers on its own thread, so its results need waiting for. */
    private fun await(text: String) = compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun born(monthsAgo: Long) = LocalDate.now().minusMonths(monthsAgo).toString()

    private fun seed() = runBlocking {
        val r = app.repository
        val hana = r.saveChild(null, ChildDetails("Hana Tesfaye", true, born(9), "Meron Alemu", "Kela"))
        r.saveVisit(hana, Assessment(ageMonths = 9, cough = true, breathsPerMinute = 54, feverReported = true))
        val dawit = r.saveChild(null, ChildDetails("Dawit Bekele", false, born(30), "Tigist Haile", "Gola"))
        r.saveVisit(dawit, Assessment(ageMonths = 30))
        val saron = r.saveChild(null, ChildDetails("Saron Girma", true, born(14), "Almaz Girma", "Kela"))
        r.saveVisit(saron, Assessment(ageMonths = 14, convulsions = true, temperatureC = 39.2))
        val abel = r.saveChild(null, ChildDetails("Abel Mulu", false, born(20), "Selam Mulu", "Gola"))
        val theirs = ChildDetails("Abel Mulugeta", false, born(21), "Selam Mulu", "Kela")
        r.conflicted(r.pending().last(), Record(Kind.CHILD, abel, 2, json.encodeToJsonElement(theirs).jsonObject))
    }

    private fun start(dark: Boolean = false) = compose.setContent { TenaTheme(darkTheme = dark) { TenaUi(app) } }

    @Test
    fun `first run explains itself`() {
        start()
        await("No children yet")
        compose.onNodeWithText("No children yet").assertIsDisplayed()
        picture("empty")
    }

    @Test
    fun `add a child, record a visit with a danger sign and see the result`() {
        start()
        compose.onNodeWithContentDescription("Add child").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Enter the child's name.").assertIsDisplayed()
        compose.onNodeWithText("Child's name").performTextInput("Liya Abera")
        compose.onNodeWithText("Age in months").performTextInput("10")
        picture("child-form")
        compose.onNodeWithText("Save").performClick()
        await("New visit")
        compose.onNodeWithText("New visit").performClick()

        compose.onNodeWithText("Save visit").performClick()
        compose.onNodeWithText("Check for the four danger signs before saving.").assertIsDisplayed()
        compose.onAllNodesWithText("No warning signs found").assertCountEquals(0)
        compose.onNodeWithText("Has a cough or difficult breathing").performScrollTo().performClick()
        compose.onNodeWithText("Something is missing").assertIsDisplayed()
        compose.onNodeWithText("Breaths in one minute").performScrollTo().performTextInput("52")
        compose.onNodeWithText("Needs treatment today").assertIsDisplayed()
        compose.onNodeWithText("Convulsions in this illness").performScrollTo().performClick()
        compose.onNodeWithText("Refer urgently").assertIsDisplayed()
        picture("visit-form")
        compose.onNodeWithText("Save visit").performClick()
        await("Waiting to send")
        compose.onNodeWithText("Waiting to send").assertIsDisplayed()
        picture("child")
    }

    @Test
    fun `list puts conflicts and urgent children first`() {
        seed(); start()
        await("Hana Tesfaye")
        picture("children")
        compose.onNodeWithText("Abel Mulu").performClick()
        await("Keep mine")
        compose.onNodeWithText("Keep mine").assertIsDisplayed()
        picture("conflict")
        compose.onNodeWithText("Keep theirs").performClick()
        await("Abel Mulugeta")
    }

    @Test
    fun `guidance search works offline and warns about danger signs`() {
        start()
        compose.onNodeWithText("Guidance").performClick()
        compose.onNodeWithText("Search the guidance").performTextInput("baby had convulsions, how do I count breaths")
        await("Counting breaths")
        compose.onNodeWithText("Counting breaths").assertExists()
        compose.onNodeWithText("That sounds like a danger sign", substring = true).assertIsDisplayed()
        picture("guidance")
    }

    @Test
    fun `sync screen`() {
        seed(); start()
        await("Hana Tesfaye")
        compose.onNodeWithText("Sync").performClick()
        picture("sync")
    }

    @Test
    fun `dark theme`() {
        seed(); start(dark = true)
        await("Hana Tesfaye")
        picture("children-dark")
    }

    @Test
    @Config(qualifiers = "am-w411dp-h891dp-420dpi", fontScale = 1.3f)
    fun `Amharic with large text`() {
        seed(); start()
        await("Hana Tesfaye")
        picture("children-am")
        compose.onNodeWithText("Hana Tesfaye").performClick()
        await("አዲስ ጉብኝት")
        compose.onNodeWithText("አዲስ ጉብኝት").performClick()
        picture("visit-form-am")
    }
}
