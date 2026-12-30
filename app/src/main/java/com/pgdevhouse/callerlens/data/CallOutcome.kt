package com.pgdevhouse.callerlens.data

/** Android's CallLog.Calls.TYPE values. Voicemail only when the log says so. */
internal enum class CallOutcome(val label: String, val filterable: Boolean = true) {
    ANSWERED("Answered"), MISSED("Missed"), OUTGOING("Outgoing"), VOICEMAIL("Voicemail"),
    DECLINED("Declined"), BLOCKED("Blocked"), ELSEWHERE("Answered elsewhere", false), UNKNOWN("Unknown", false);

    companion object {
        fun of(type: Int) = when (type) {
            1 -> ANSWERED; 2 -> OUTGOING; 3 -> MISSED; 4 -> VOICEMAIL
            5 -> DECLINED; 6 -> BLOCKED; 7 -> ELSEWHERE; else -> UNKNOWN
        }
    }
}
