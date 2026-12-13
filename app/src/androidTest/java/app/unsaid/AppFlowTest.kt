package app.unsaid

import android.view.WindowManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** End-to-end flows through the real UI, Keystore, SQLCipher database and lock lifecycle. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AppFlowTest {
    private val container get() = (ApplicationProvider.getApplicationContext<UnsaidApp>()).container

    @Before fun reset() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { container.fullReset() }
    }

    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun typeCode(code: String) = code.forEach { rule.onNodeWithContentDescription(it.toString()).performClick() }

    private fun completeOnboarding(code: String = "482915") {
        rule.onNodeWithText("Continue").performClick(); rule.onNodeWithText("Continue").performClick()
        rule.onNodeWithText("Create my passcode").performClick()
        rule.onNodeWithText("Create your passcode").assertIsDisplayed()
        typeCode(code)
        rule.onNodeWithText("Confirm your passcode").assertIsDisplayed()
        typeCode(code)
        rule.waitUntilAtLeastOneExists(hasText("What’s weighing on you?").or(hasText("Not now")), 60_000)
        if (rule.onAllNodesWithText("Not now").fetchSemanticsNodes().isNotEmpty()) rule.onNodeWithText("Not now").performClick()
        rule.waitUntilAtLeastOneExists(hasText("What’s weighing on you?"), 10_000)
    }

    @Test fun windowIsSecureAgainstScreenshots() {
        val flags = rule.activity.window.attributes.flags
        assertTrue(flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    @Test fun firstLaunchCannotReachJournalWithoutPasscode() {
        rule.onNodeWithText("Unsaid").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("What’s weighing on you?").fetchSemanticsNodes().isEmpty())
    }

    @Test fun setupWriteSaveLockUnlockSearchDelete() {
        completeOnboarding()
        rule.onNodeWithText("Nothing here yet. Whenever you’re ready.").assertIsDisplayed()

        rule.onNodeWithText("Write").performClick()
        rule.onNodeWithText("Title (optional)").performTextInput("Tuesday")
        rule.onNodeWithText("Write whatever you need to.").performTextInput("A heavy day but I said it out loud")
        rule.onAllNodesWithText("Save")[0].performClick()
        rule.waitUntilAtLeastOneExists(hasText("You can leave it here."), 10_000)
        rule.waitUntilAtLeastOneExists(hasText("Tuesday"), 10_000)

        // manual lock hides everything
        rule.onNodeWithContentDescription("Lock now").performClick()
        rule.onNodeWithText("Your space is private.").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("Tuesday").fetchSemanticsNodes().isEmpty())

        // wrong passcode: generic message, still locked
        typeCode("999000")
        rule.waitUntilAtLeastOneExists(hasText("That wasn’t right."), 60_000)
        assertTrue(rule.onAllNodesWithText("Tuesday").fetchSemanticsNodes().isEmpty())

        // correct passcode
        typeCode("482915")
        rule.waitUntilAtLeastOneExists(hasText("What’s weighing on you?"), 60_000)
        rule.waitUntilAtLeastOneExists(hasText("Tuesday"), 10_000)

        // search
        rule.onNodeWithContentDescription("Search journal").performClick()
        rule.onNodeWithText("Search your entries").performTextInput("heavy")
        rule.waitUntilAtLeastOneExists(hasText("Tuesday"), 10_000)

        // open, delete
        rule.onNodeWithText("Tuesday").performClick()
        rule.onNodeWithContentDescription("Delete entry").performClick()
        rule.onNodeWithText("Delete").performClick()
        rule.waitUntilAtLeastOneExists(hasText("Nothing matches that.").or(hasText("Nothing here yet. Whenever you’re ready.")), 10_000)
    }

    @Test fun unsavedEditsAskBeforeDiscarding() {
        completeOnboarding()
        rule.onNodeWithText("Write").performClick()
        rule.onNodeWithText("Write whatever you need to.").performTextInput("half a thought")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Discard what you’ve written?").assertIsDisplayed()
        rule.onNodeWithText("Keep writing").performClick()
        rule.onNodeWithText("Discard what you’ve written?").let { assertTrue(rule.onAllNodesWithText("Discard what you’ve written?").fetchSemanticsNodes().isEmpty()) }
    }

    @Test fun weakPasscodeRejected() {
        rule.onNodeWithText("Continue").performClick(); rule.onNodeWithText("Continue").performClick()
        rule.onNodeWithText("Create my passcode").performClick()
        typeCode("111111")
        rule.onNodeWithText("That one is easy to guess. Try mixing the digits.").assertIsDisplayed()
    }
}
