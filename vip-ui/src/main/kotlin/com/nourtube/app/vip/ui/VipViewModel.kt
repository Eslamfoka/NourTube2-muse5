package com.nourtube.app.vip.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Entitlement
import com.nourtube.app.vip.api.EntitlementRepository
import com.nourtube.app.vip.api.PurchaseProvider
import com.nourtube.app.vip.api.PurchaseResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.nourtube.app.vip.ui.R

@HiltViewModel
class VipViewModel @Inject constructor(
    entitlementRepository: EntitlementRepository,
    private val purchaseProvider: PurchaseProvider,
) : ViewModel() {

    val entitlement: StateFlow<Entitlement> = entitlementRepository.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Entitlement.free())

    private val _events = MutableSharedFlow<VipUiEvent>()
    val events: SharedFlow<VipUiEvent> = _events

    fun redeemPromoCode(code: String) {
        viewModelScope.launch {
            when (val result = purchaseProvider.redeemPromoCode(code)) {
                is PurchaseResult.Success -> _events.emit(
                    VipUiEvent.Message(R.string.vip_msg_unlocked, result.entitlement.expiresAt.toString()),
                )
                is PurchaseResult.Failed -> _events.emit(VipUiEvent.Message(R.string.vip_msg_failed, result.reason))
                PurchaseResult.Cancelled -> _events.emit(VipUiEvent.Message(R.string.vip_msg_cancelled))
            }
        }
    }
}
