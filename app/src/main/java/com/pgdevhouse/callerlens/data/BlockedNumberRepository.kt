package com.pgdevhouse.callerlens.data

import android.content.Context
import android.content.ContentValues
import android.app.role.RoleManager
import com.pgdevhouse.callerlens.messaging.ordinaryProtectionPhone
import com.pgdevhouse.callerlens.messaging.ProtectionStore
import android.provider.BaseColumns
import android.provider.BlockedNumberContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class BlockedNumberItem(
    val id: Long,
    val number: String
)

class BlockedNumberRepository(private val context: Context) {
    companion object {
        fun canManage(context: Context): Boolean = runCatching {
            val manager = context.getSystemService(RoleManager::class.java)
            BlockedNumberContract.canCurrentUserBlockNumbers(context) &&
                (manager.isRoleHeld(RoleManager.ROLE_DIALER) || manager.isRoleHeld(RoleManager.ROLE_SMS))
        }.getOrDefault(false)

        /** Android owns the hard-block policy. Do not report success unless verified. */
        fun blockNow(context: Context, number: String): Boolean = runCatching {
            if (!canManage(context) || !ordinaryProtectionPhone(number)) return false
            val alreadyBlocked = BlockedNumberContract.isBlocked(context, number)
            if (!alreadyBlocked) {
                val values = ContentValues().apply { put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number.trim()) }
                context.contentResolver.insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, values)
            }
            val blocked = BlockedNumberContract.isBlocked(context, number)
            if (blocked && !alreadyBlocked) runCatching { ProtectionStore(context).recordSystemBlock(number, true) }
            blocked
        }.getOrDefault(false)
    }
    suspend fun block(number: String): Boolean = withContext(Dispatchers.IO) { blockNow(context, number) }


    suspend fun blockedNumbers(): List<BlockedNumberItem> = blockedNumbersResult().orEmpty()

    suspend fun blockedNumbersResult(): List<BlockedNumberItem>? = withContext(Dispatchers.IO) {
        if (!canManage(context)) return@withContext null

        runCatching {
            val items = mutableListOf<BlockedNumberItem>()
            val projection = arrayOf(
                BaseColumns._ID,
                BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER,
                BlockedNumberContract.BlockedNumbers.COLUMN_E164_NUMBER
            )

            context.contentResolver.query(
                BlockedNumberContract.BlockedNumbers.CONTENT_URI,
                projection,
                null,
                null,
                "${BaseColumns._ID} DESC"
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(BaseColumns._ID)
                val originalIndex = cursor.getColumnIndexOrThrow(
                    BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER
                )
                val e164Index = cursor.getColumnIndexOrThrow(
                    BlockedNumberContract.BlockedNumbers.COLUMN_E164_NUMBER
                )

                while (cursor.moveToNext()) {
                    val original = cursor.getString(originalIndex).orEmpty()
                    val e164 = cursor.getString(e164Index).orEmpty()
                    val number = original.ifBlank { e164 }
                    if (number.isNotBlank()) {
                        items += BlockedNumberItem(cursor.getLong(idIndex), number)
                    }
                }
            } ?: error("Blocked number provider unavailable")
            items
        }.getOrNull()
    }

    suspend fun unblock(item: BlockedNumberItem): Boolean = unblock(item.number)
    suspend fun unblock(number: String): Boolean = withContext(Dispatchers.IO) {
        if (!canManage(context)) return@withContext false

        runCatching {
            val removed = BlockedNumberContract.unblock(context, number) > 0
            val unblocked = removed && !BlockedNumberContract.isBlocked(context, number)
            if (unblocked) runCatching { ProtectionStore(context).recordSystemBlock(number, false) }
            unblocked
        }.getOrDefault(false)
    }
}
