package com.nourtube.app.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.library.api.ProfileRepository
import com.nourtube.app.library.api.UserProfile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
) : ViewModel() {

    /**
     * Saves a profile completing onboarding. [isSignedIn] is derived from whether an [email] was
     * provided: the Google account picker supplies one (signed in), the manual name field doesn't
     * (not signed in -- NewPipeExtractor can't authenticate, so this is a local-only display name).
     */
    fun completeSignIn(displayName: String, email: String?) {
        viewModelScope.launch {
            profileRepository.save(UserProfile(displayName = displayName, email = email, isSignedIn = email != null))
        }
    }

    /** "Skip" completes onboarding as a guest: no name, no email, not signed in. */
    fun skip() {
        viewModelScope.launch {
            profileRepository.save(UserProfile(displayName = "Guest", email = null, isSignedIn = false))
        }
    }
}
