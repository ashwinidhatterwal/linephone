package com.bsnlvoip.dialer

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

data class ContactItem(
    val id: String,
    val name: String,
    val number: String,
    val digitsOnly: String,
    val t9Key: String
)

data class RecentCallItem(
    val id: String,
    val name: String,
    val number: String,
    val type: Int,
    val dateMillis: Long,
    val durationSec: Long
)

/**
 * Off-main-thread repository for phone Contacts & Call Log.
 * Keeps UI smooth even with large directories and precomputes T9 search keys once.
 */
object PhoneRepository {

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    var cachedContacts: List<ContactItem> = emptyList()
        private set

    fun hasContactsPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    fun hasCallLogPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

    fun loadContactsAsync(context: Context, onResult: (List<ContactItem>) -> Unit) {
        val appCtx = context.applicationContext
        if (!hasContactsPermission(appCtx)) {
            mainHandler.post { onResult(emptyList()) }
            return
        }
        ioExecutor.execute {
            val loaded = loadContactsBlocking(appCtx)
            cachedContacts = loaded
            mainHandler.post { onResult(loaded) }
        }
    }

    fun loadRecentCallsAsync(context: Context, limit: Int = 100, onResult: (List<RecentCallItem>) -> Unit) {
        val appCtx = context.applicationContext
        if (!hasCallLogPermission(appCtx)) {
            mainHandler.post { onResult(emptyList()) }
            return
        }
        ioExecutor.execute {
            val loaded = loadRecentCallsBlocking(appCtx, limit)
            mainHandler.post { onResult(loaded) }
        }
    }

    fun searchT9(queryDigits: String, maxResults: Int = 6): List<ContactItem> {
        val q = queryDigits.filter { it.isDigit() }
        if (q.length < 2) return emptyList()
        val list = cachedContacts
        if (list.isEmpty()) return emptyList()

        val matches = ArrayList<ContactItem>(maxResults)
        for (item in list) {
            if (item.digitsOnly.contains(q) || item.t9Key.contains(q)) {
                matches.add(item)
                if (matches.size >= maxResults) break
            }
        }
        return matches
    }

    private fun loadContactsBlocking(context: Context): List<ContactItem> {
        val result = mutableListOf<ContactItem>()
        val seen = HashSet<String>()

        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty()
                    val num = cursor.getString(numIdx)?.trim().orEmpty()
                    if (num.isNotEmpty()) {
                        val digits = num.filter { it.isDigit() }
                        val key = "${name.lowercase()}|$digits"
                        if (seen.add(key)) {
                            val displayName = name.ifEmpty { num }
                            result.add(
                                ContactItem(
                                    id = key,
                                    name = displayName,
                                    number = num,
                                    digitsOnly = digits,
                                    t9Key = toT9Digits(displayName)
                                )
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    private fun loadRecentCallsBlocking(context: Context, limit: Int): List<RecentCallItem> {
        val result = mutableListOf<RecentCallItem>()
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION
        )
        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(CallLog.Calls._ID)
                val nameIdx = cursor.getColumnIndex(CallLog.Calls.CACHED_NAME)
                val numIdx = cursor.getColumnIndex(CallLog.Calls.NUMBER)
                val typeIdx = cursor.getColumnIndex(CallLog.Calls.TYPE)
                val dateIdx = cursor.getColumnIndex(CallLog.Calls.DATE)
                val durIdx = cursor.getColumnIndex(CallLog.Calls.DURATION)
                var count = 0
                while (cursor.moveToNext() && count < limit) {
                    val id = cursor.getString(idIdx).orEmpty()
                    val cachedName = cursor.getString(nameIdx)?.trim().orEmpty()
                    val number = cursor.getString(numIdx)?.trim().orEmpty()
                    val type = cursor.getInt(typeIdx)
                    val date = cursor.getLong(dateIdx)
                    val duration = cursor.getLong(durIdx)
                    if (number.isNotEmpty()) {
                        result.add(
                            RecentCallItem(
                                id = id.ifEmpty { "$number|$date" },
                                name = cachedName.ifEmpty { number },
                                number = number,
                                type = type,
                                dateMillis = date,
                                durationSec = duration
                            )
                        )
                        count++
                    }
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun lookupContactName(context: Context, number: String): String? {
        if (!hasContactsPermission(context) || number.isBlank()) return null
        // Fast check in memory cache first
        val targetDigits = number.filter { it.isDigit() }
        if (targetDigits.length >= 7) {
            val suffix = targetDigits.takeLast(10)
            cachedContacts.firstOrNull { it.digitsOnly.endsWith(suffix) }?.let { return it.name }
        }
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(number)
        )
        try {
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) return cursor.getString(0)
            }
        } catch (_: Exception) {
        }
        return null
    }

    fun logCallToPhoneHistory(
        context: Context,
        number: String,
        outgoing: Boolean,
        durationSec: Long
    ) {
        val appCtx = context.applicationContext
        val hasWrite = ContextCompat.checkSelfPermission(
            appCtx,
            Manifest.permission.WRITE_CALL_LOG
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasWrite) return

        ioExecutor.execute {
            try {
                val callType = when {
                    outgoing -> CallLog.Calls.OUTGOING_TYPE
                    durationSec > 0 -> CallLog.Calls.INCOMING_TYPE
                    else -> CallLog.Calls.MISSED_TYPE
                }
                val values = ContentValues().apply {
                    put(CallLog.Calls.NUMBER, number)
                    put(CallLog.Calls.DATE, System.currentTimeMillis())
                    put(CallLog.Calls.DURATION, durationSec)
                    put(CallLog.Calls.TYPE, callType)
                    put(CallLog.Calls.NEW, 1)
                }
                appCtx.contentResolver.insert(CallLog.Calls.CONTENT_URI, values)
            } catch (_: Exception) {
            }
        }
    }

    private fun toT9Digits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input.lowercase()) {
            val d = when (ch) {
                'a', 'b', 'c' -> '2'
                'd', 'e', 'f' -> '3'
                'g', 'h', 'i' -> '4'
                'j', 'k', 'l' -> '5'
                'm', 'n', 'o' -> '6'
                'p', 'q', 'r', 's' -> '7'
                't', 'u', 'v' -> '8'
                'w', 'x', 'y', 'z' -> '9'
                in '0'..'9' -> ch
                else -> continue
            }
            sb.append(d)
        }
        return sb.toString()
    }
}
