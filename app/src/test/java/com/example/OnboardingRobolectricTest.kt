package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.model.CandidateProfile
import com.example.ui.screens.CandidaturasScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.theme.CareerHubTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OnboardingRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `onboarding supports skip through 7 steps and renders summary`() {
        var confirmedProfile: CandidateProfile? = null
        composeRule.setContent {
            CareerHubTheme {
                OnboardingScreen(
                    initialProfile = CandidateProfile(),
                    onBack = {},
                    onConfirmAndGenerateSearch = { confirmedProfile = it }
                )
            }
        }

        repeat(7) {
            composeRule.onNodeWithTag("onboarding_skip_button").performScrollTo().performClick()
        }
        composeRule.onNodeWithText("Confira seu resumo antes de salvar").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_confirm_button").performScrollTo().performClick()
        assertTrue(confirmedProfile?.onboardingCompleted == true)
    }

    @Test
    fun `candidaturas screen renders manual control empty state`() {
        composeRule.setContent {
            CareerHubTheme {
                CandidaturasScreen(
                    applications = emptyList(),
                    onUpdateApplication = {},
                    onDeleteApplication = {},
                    onOpenInterviewPractice = {},
                    onOpenReflection = {},
                    onExploreJobs = {}
                )
            }
        }
        composeRule.onNodeWithText("Candidaturas").assertIsDisplayed()
        composeRule.onNodeWithText("Nenhuma candidatura registrada").assertIsDisplayed()
    }
}
