package com.nourtube.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.library.api.ProfileRepository
import com.nourtube.app.library.api.UserProfile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * Backs [NourTubeApp]'s onboarding-vs-shell decision.
 *
 * [profile] mirrors [ProfileRepository.profile] (`null` while onboarding hasn't been completed).
 * [loaded] flips to `true` the moment the repository has emitted at least once -- this is what
 * distinguishes "DataStore hasn't produced its initial value yet" (loaded=false, profile=null)
 * from "read, and there's genuinely no saved profile yet" (loaded=true, profile=null), so
 * `NourTubeApp` can avoid flashing the onboarding screen on cold start before the real value
 * arrives.
 *
 * Both flows use [SharingStarted.Eagerly]: the app shell is the sole long-lived consumer for the
 * whole process lifetime, so collection starting the moment this ViewModel is constructed is
 * simpler and more predictable here than `WhileSubscribed`, which would only start collecting once
 * a Composable actually subscribes (and would need care around resubscription timing).
 */
@HiltViewModel
class AppShellViewModel @Inject constructor(
    profileRepository: ProfileRepository,
) : ViewModel() {

    val profile: StateFlow<UserProfile?> = profileRepository.profile
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val loaded: StateFlow<Boolean> = profileRepository.profile
        .map { true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
}
