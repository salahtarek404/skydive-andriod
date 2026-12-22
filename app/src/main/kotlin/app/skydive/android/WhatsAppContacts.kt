package app.skydive.android

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract.Data
import app.skydive.agent.People
import app.skydive.agent.Person
import app.skydive.device.accessibility.CHAT_ROW
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads who has a WhatsApp chat, if the owner allowed it. The list is never stored or sent. */
object WhatsAppContacts {
    fun allowed(context: Context) =
        context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    suspend fun read(context: Context): People = if (allowed(context)) People(query(context)) else People(null)

    private suspend fun query(context: Context): List<Person> =
        withContext(Dispatchers.IO) {
            val found = mutableListOf<Person>()
            context.contentResolver
                .query(
                    Data.CONTENT_URI,
                    arrayOf(Data._ID, Data.DISPLAY_NAME),
                    "${Data.MIMETYPE} = ?",
                    arrayOf(CHAT_ROW),
                    null,
                )?.use { rows ->
                    while (rows.moveToNext()) rows.getString(1)?.let { found += Person(rows.getLong(0), it) }
                }
            found
        }
}
