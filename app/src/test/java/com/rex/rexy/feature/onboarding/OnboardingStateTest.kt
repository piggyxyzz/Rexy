package com.rex.rexy.feature.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingStateTest {
    @Test
    fun freshInstallStartsAtWelcomeAndUpgradeSkips() {
        assertEquals(OnboardingStage.Welcome, initialOnboardingStage(null, freshInstall = true))
        assertEquals(OnboardingStage.Complete, initialOnboardingStage(null, freshInstall = false))
    }

    @Test
    fun savedStageSurvivesRecreationIndependentlyOfInstallState() {
        assertEquals(
            OnboardingStage.Preparing,
            initialOnboardingStage(OnboardingStage.Preparing, freshInstall = false)
        )
        assertEquals(
            OnboardingStage.Complete,
            initialOnboardingStage(OnboardingStage.Complete, freshInstall = true)
        )
    }

    @Test
    fun welcomeAndLegacyPermissionStageBothAcceptDirectPermissionRequests() {
        assertTrue(OnboardingStage.Welcome.canRequestMusic)
        assertTrue(OnboardingStage.MusicAccess.canRequestMusic)
        assertFalse(OnboardingStage.Preparing.canRequestMusic)
        assertFalse(OnboardingStage.Complete.canRequestMusic)
    }

    @Test
    fun preparationWaitsForRealLoadingAndKeepsFailuresVisible() {
        assertFalse(preparationFinished(permissionGranted = true, loading = true, readFailed = false))
        assertFalse(preparationFinished(permissionGranted = true, loading = false, readFailed = true))
        assertTrue(preparationFinished(permissionGranted = true, loading = false, readFailed = false))
    }

    @Test
    fun revokingPermissionDuringPreparationAllowsHome() {
        assertTrue(preparationFinished(permissionGranted = false, loading = false, readFailed = false))
    }
}
