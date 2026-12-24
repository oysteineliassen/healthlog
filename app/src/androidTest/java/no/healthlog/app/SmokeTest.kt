package no.healthlog.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import no.healthlog.app.data.AppDatabase
import no.healthlog.app.data.HealthDay
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Røyktest: starter appen på en emulator, åpner hver fane og registreringssiden. Fanger
 * krasj som bare skjer på ekte Android (f.eks. regex-flagg som JVM-testene godtar).
 */
@RunWith(AndroidJUnit4::class)
class SmokeTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun opensEveryTabAndTheEntryPage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // Hopper over velkomstsidene, så testen havner rett på I dag.
        OnboardingPreferences.setCompleted(context)

        ActivityScenario.launch(MainActivity::class.java).use {
            val tabs = listOf(
                R.string.nav_trends, R.string.nav_history, R.string.nav_more, R.string.nav_today
            )
            for (tab in tabs) {
                compose.onNode(hasText(context.getString(tab)) and hasClickAction()).performClick()
                compose.waitForIdle()
            }

            compose.onNode(hasText(context.getString(R.string.fab_register_description)) and hasClickAction()).performClick()
            compose.onNodeWithText(context.getString(R.string.entry_dialog_title)).assertIsDisplayed()
        }
    }

    /** Mangellisten -> dagen -> skrive noe -> tilbake uten å lagre: alle sidene ligger oppå hverandre. */
    @Test
    fun missingDayOpensTheFormAndAsksBeforeDiscarding() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        OnboardingPreferences.setCompleted(context)
        val today = LocalDate.now()
        val dao = AppDatabase.getInstance(context).healthDayDao()
        runBlocking {
            // Alt er på plass bortsett fra i går.
            (2L..5L).forEach { ago ->
                dao.upsert(
                    HealthDay(
                        date = today.minusDays(ago).toString(), sleepMinutes = 420, steps = 9000, sleepScore = 70,
                        hrvMs = 35.0, stress = 30, bodyBatteryMax = 60, bodyBatteryMin = 10
                    )
                )
            }
        }

        ActivityScenario.launch(MainActivity::class.java).use {
            val row = context.resources.getQuantityString(R.plurals.missing_days_title, 1, 1)
            compose.waitUntil(10_000) { compose.onAllNodesWithText(row).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(row).performClick()
            compose.onNodeWithText(context.getString(R.string.missing_pick_screenshots)).assertIsDisplayed()

            val weekday = today.minusDays(1).format(DateTimeFormatter.ofPattern("EEEE d. MMM", Locale.getDefault()))
                .replaceFirstChar { c -> c.titlecase(Locale.getDefault()) }
            compose.onNodeWithText(weekday).performClick()
            compose.onNodeWithText(today.minusDays(1).format(dateFormatter)).assertIsDisplayed()

            compose.onNodeWithText(context.getString(R.string.label_sleep_reflection)).performTextInput("Test")
            compose.onAllNodesWithContentDescription(context.getString(R.string.action_back)).onLast().performClick()
            compose.onNodeWithText(context.getString(R.string.unsaved_title)).assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.unsaved_discard)).performClick()
            compose.onNodeWithText(context.getString(R.string.missing_pick_screenshots)).assertIsDisplayed()
        }
    }
}
