package com.pgdevhouse.callerlens.messaging

/** NotificationManager filters: 1 all, 2 priority, 3 none, 4 alarms, 0 unknown. */
internal fun dndActive(filter: Int) = filter in 2..4
