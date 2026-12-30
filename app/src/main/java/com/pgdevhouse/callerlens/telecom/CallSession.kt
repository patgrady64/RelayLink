package com.pgdevhouse.callerlens.telecom

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.BlockedNumberContract
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.os.Bundle
import android.net.Uri
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import com.pgdevhouse.callerlens.data.isUsablePhoneNumber
import kotlinx.coroutines.flow.asStateFlow


data class CallUiState(
    val hasCall: Boolean = false,
    val number: String = "",
    val displayName: String? = null,
    val numberPresentation: Int = TelecomManager.PRESENTATION_UNKNOWN,
    val state: Int = Call.STATE_DISCONNECTED,
    val isIncoming: Boolean = true,
    val isMuted: Boolean = false,
    val isSpeaker: Boolean = false,
    val otherCalls: List<OtherCall> = emptyList(),
    val canHold: Boolean = false,
    val canSwap: Boolean = false,
    val canMerge: Boolean = false,
    val canAdd: Boolean = false,
    val isConference: Boolean = false,
    val contactName: String? = null,
    val networkName: String? = null,
    val verificationStatus: Int? = null
)

data class OtherCall(val label: String, val state: Int)

object CallSession {
    private val calls = linkedSetOf<Call>()
    private val handler = Handler(Looper.getMainLooper())
    private var toneCall: Call? = null
    private val stopTone = Runnable { runCatching { toneCall?.stopDtmfTone() }; toneCall = null }
    internal fun foregroundCall(): Call? {
        val live = calls.filter { callState(it) != Call.STATE_DISCONNECTED }
        return live.filter { it.parent == null }.ifEmpty { live }.minByOrNull { priority(callState(it)) }
    }
    private fun priority(state: Int): Int = when(state) {
        Call.STATE_RINGING, Call.STATE_SIMULATED_RINGING -> 0
        Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_SELECT_PHONE_ACCOUNT -> 1
        Call.STATE_ACTIVE -> 2
        Call.STATE_HOLDING -> 3
        else -> 4
    }
    private fun has(call: Call, capability: Int) = call.details.can(capability)
    private fun heldOther(call: Call): Call? = calls.firstOrNull { it !== call && it.parent == null && callState(it) == Call.STATE_HOLDING && has(it,Call.Details.CAPABILITY_HOLD) }
    private fun conferenceOther(call: Call): Call? = call.conferenceableCalls.firstOrNull { it in calls && it.parent == null && callState(it) in listOf(Call.STATE_ACTIVE, Call.STATE_HOLDING) }

    private var currentCall: Call? = null
    private var service: DialSpaceInCallService? = null

    private val _uiState = MutableStateFlow(CallUiState())
    val uiState: StateFlow<CallUiState> = _uiState.asStateFlow()

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) { refresh() }
        override fun onDetailsChanged(call: Call, details: Call.Details) { refresh() }
        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: List<Call>) { refresh() }
        override fun onParentChanged(call: Call, parent: Call?) { refresh() }
        override fun onChildrenChanged(call: Call, children: List<Call>) { refresh() }
        override fun onCallDestroyed(call: Call) { detach(call) }
    }

    fun attach(service: DialSpaceInCallService, call: Call) {
        this.service = service
        if (calls.add(call)) call.registerCallback(callback)
        refresh()
    }

    fun detach(call: Call) {
        if (toneCall === call) { handler.removeCallbacks(stopTone); runCatching { call.stopDtmfTone() }; toneCall = null }
        if (calls.remove(call)) runCatching { call.unregisterCallback(callback) }
        refresh()
    }

    fun clear() {
        handler.removeCallbacks(stopTone)
        runCatching { toneCall?.stopDtmfTone() }; toneCall = null
        calls.forEach { runCatching { it.unregisterCallback(callback) } }
        calls.clear(); service = null; refresh()
    }
    fun refreshCapabilities() = refresh()

    fun toggleHold() {
        val call = currentCall ?: return
        if (!has(call, Call.Details.CAPABILITY_HOLD)) return
        when(callState(call)) { Call.STATE_ACTIVE -> call.hold(); Call.STATE_HOLDING -> call.unhold() }
    }
    fun swap() {
        val call = currentCall ?: return
        if (has(call,Call.Details.CAPABILITY_SWAP_CONFERENCE)) call.swapConference()
        else if (callState(call) == Call.STATE_ACTIVE && has(call,Call.Details.CAPABILITY_HOLD)) heldOther(call)?.unhold()
    }
    fun merge() {
        val call = currentCall ?: return
        if (has(call,Call.Details.CAPABILITY_MERGE_CONFERENCE)) call.mergeConference()
        else conferenceOther(call)?.let { call.conference(it) }
    }
    fun addCall(number: String): Boolean {
        val svc = service ?: return false
        if (!_uiState.value.canAdd || number.isBlank()) return false
        return runCatching { svc.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel",number,null),Bundle.EMPTY); true }.getOrDefault(false)
    }
    fun dtmf(digit: Char) {
        val call = currentCall ?: return
        if (callState(call) != Call.STATE_ACTIVE || digit !in "0123456789*#") return
        handler.removeCallbacks(stopTone)
        runCatching { toneCall?.stopDtmfTone(); call.playDtmfTone(digit); toneCall=call; handler.postDelayed(stopTone,160) }
    }

    fun updateAudioState(audioState: CallAudioState?) {
        val current = _uiState.value
        _uiState.value = current.copy(
            isMuted = audioState?.isMuted ?: current.isMuted,
            isSpeaker = audioState?.route == CallAudioState.ROUTE_SPEAKER
        )
    }

    fun answer() {
        val call = currentCall ?: return
        if (callState(call) == Call.STATE_RINGING || callState(call) == Call.STATE_SIMULATED_RINGING) {
            call.answer(VideoProfile.STATE_AUDIO_ONLY)
        }
    }

    fun sendToVoicemail() {
        val call = currentCall ?: return
        if (callState(call) == Call.STATE_RINGING || callState(call) == Call.STATE_SIMULATED_RINGING) {
            // A rejected cellular call is normally routed to carrier voicemail when voicemail is configured.
            // Android does not provide a universal "send this PSTN call directly to voicemail" API.
            call.reject(false, null)
        }
    }

    fun reject() {
        val call = currentCall ?: return
        if (callState(call) == Call.STATE_RINGING || callState(call) == Call.STATE_SIMULATED_RINGING) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                call.reject(Call.REJECT_REASON_DECLINED)
            } else {
                call.reject(false, null)
            }
        }
    }

    fun hangUp() {
        val call = currentCall ?: return
        if (callState(call) !in listOf(Call.STATE_RINGING, Call.STATE_SIMULATED_RINGING, Call.STATE_DISCONNECTED)) call.disconnect()
    }

    fun toggleMute() {
        val svc = service ?: return
        val muted = !_uiState.value.isMuted
        svc.setMuted(muted)
        _uiState.value = _uiState.value.copy(isMuted = muted)
    }

    @Suppress("DEPRECATION")
    fun toggleSpeaker() {
        val svc = service ?: return
        val speakerOn = _uiState.value.isSpeaker
        svc.setAudioRoute(if (speakerOn) CallAudioState.ROUTE_EARPIECE else CallAudioState.ROUTE_SPEAKER)
        _uiState.value = _uiState.value.copy(isSpeaker = !speakerOn)
    }

    fun blockNumber(context: Context): Boolean {
        val current = _uiState.value
        val number = current.number
        if (!isUsablePhoneNumber(number, current.numberPresentation)) return false
        if (!com.pgdevhouse.callerlens.data.BlockedNumberRepository.blockNow(context, number)) return false
        rejectAsUnwanted()
        return true
    }

    private fun rejectAsUnwanted() {
        val call = currentCall ?: return
        if (callState(call) == Call.STATE_RINGING || callState(call) == Call.STATE_SIMULATED_RINGING) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                call.reject(Call.REJECT_REASON_UNWANTED)
            } else {
                call.reject(false, null)
            }
        }
    }

    private fun refresh() {
        val call = foregroundCall()
        currentCall = call
        if (call == null) { _uiState.value = CallUiState(); return }
        val state = callState(call)
        val details = call.details
        val number = details.handle?.schemeSpecificPart.orEmpty()
        val contactName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) details.contactDisplayName else null
        val networkName = details.callerDisplayName.takeIf { details.callerDisplayNamePresentation == TelecomManager.PRESENTATION_ALLOWED }
        val presentation = details.handlePresentation
        val direction = details.callDirection
        val conference = details.hasProperty(Call.Details.PROPERTY_CONFERENCE)
        val manageable = state == Call.STATE_ACTIVE || state == Call.STATE_HOLDING
        _uiState.value = _uiState.value.copy(
            hasCall = true, number = number,
            displayName = if(conference) "Conference call" else if (presentation == TelecomManager.PRESENTATION_ALLOWED) contactName?.takeIf { it.isNotBlank() } ?: networkName?.takeIf { it.isNotBlank() } else null,
            contactName = contactName.takeIf { presentation == TelecomManager.PRESENTATION_ALLOWED },
            networkName = networkName.takeIf { presentation == TelecomManager.PRESENTATION_ALLOWED },
            verificationStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && direction == Call.Details.DIRECTION_INCOMING && presentation == TelecomManager.PRESENTATION_ALLOWED) details.callerNumberVerificationStatus else null,
            numberPresentation = presentation, state = state,
            isIncoming = direction != Call.Details.DIRECTION_OUTGOING,
            otherCalls = calls.filter { it !== call && it.parent == null && callState(it) != Call.STATE_DISCONNECTED }.map { other ->
                val d=other.details
                val label = if (d.hasProperty(Call.Details.PROPERTY_CONFERENCE)) "Conference call" else if(d.handlePresentation != TelecomManager.PRESENTATION_ALLOWED) "Private / unknown caller" else (if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) d.contactDisplayName else null) ?: d.callerDisplayName.takeIf { d.callerDisplayNamePresentation == TelecomManager.PRESENTATION_ALLOWED } ?: d.handle?.schemeSpecificPart ?: "Unknown caller"
                OtherCall(label,callState(other))
            },
            canHold = manageable && has(call,Call.Details.CAPABILITY_HOLD),
            canSwap = manageable && (has(call,Call.Details.CAPABILITY_SWAP_CONFERENCE) || (state == Call.STATE_ACTIVE && has(call,Call.Details.CAPABILITY_HOLD) && heldOther(call)!=null)),
            canMerge = manageable && (has(call,Call.Details.CAPABILITY_MERGE_CONFERENCE) || conferenceOther(call)!=null),
            canAdd = manageable && (service?.canAddCall() == true),
            isConference = conference
        )
    }

    @Suppress("DEPRECATION")
    private fun callState(call: Call): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) call.details.state else call.state
}
