package fr.hybridcoach

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = CoachApplication::class, qualifiers = "w360dp-h800dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PersonalCoachUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun remembersPreferenceAndAppliesWeekFromCoachScreen() {
        compose.waitUntil(15000) {
            compose.onAllNodesWithContentDescription("Créer une séance").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Mon coach").performClick()
        compose.onNodeWithText("Mémoire").performClick()
        compose.onNodeWithText("dimanche").performScrollTo().performClick()
        compose.waitUntil(10000) {
            compose.onAllNodesWithText("Jour retenu · dimanche").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Conseils").performScrollTo().performClick()
        compose.onNodeWithText("Préparer ma sortie d’endurance").performClick()
        compose.onNodeWithText("Vous préférez le dimanche", substring = true).assertExists()

        compose.onNodeWithText("Planifier").performClick()
        val date = LocalDate.now()
        val day = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.FRENCH)
        compose.onNodeWithText("$day ${date.dayOfMonth}").performClick()
        compose.onNodeWithText("Minutes disponibles par sortie").performTextInput("35")
        compose.onNodeWithText("Durée confortable en minutes").performScrollTo().performTextInput("30")
        compose.onNodeWithText("Préparer ma semaine").performScrollTo().performClick()
        compose.onNodeWithText("Ajouter au calendrier").performScrollTo().performClick()
        compose.waitUntil(10000) {
            compose.onAllNodesWithText("1 séance(s) ajoutée(s).").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Ouvrir le calendrier").performScrollTo().performClick()
        compose.onNodeWithText("Footing facile").assertExists()
    }
}
