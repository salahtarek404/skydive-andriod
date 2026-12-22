package app.skydive.device.accessibility

import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import app.skydive.core.model.PhoneAction
import app.skydive.core.model.SettingsPage

/** The kind of row WhatsApp adds to a contact. */
const val CHAT_ROW = "vnd.android.cursor.item/vnd.com.whatsapp.profile"

/** Requests that Android passes to the right app. Each has a fixed form, so nothing else can be started. */
internal object PhoneIntents {
    fun link(action: PhoneAction.OpenLink): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(action.uri)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(action.app)

    /** WhatsApp adds a row to each contact it knows. Opening that row opens the chat and sends nothing. */
    fun chat(contact: Long): Intent =
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, contact), CHAT_ROW)
            .setPackage(PhoneAction.OpenChat.APP)

    fun settings(page: SettingsPage): Intent =
        Intent(
            when (page) {
                SettingsPage.MAIN -> Settings.ACTION_SETTINGS
                SettingsPage.WIFI -> Settings.ACTION_WIFI_SETTINGS
                SettingsPage.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
                SettingsPage.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS
                SettingsPage.SOUND -> Settings.ACTION_SOUND_SETTINGS
                SettingsPage.STORAGE -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
                SettingsPage.BATTERY -> Intent.ACTION_POWER_USAGE_SUMMARY
                SettingsPage.APPS -> Settings.ACTION_APPLICATION_SETTINGS
                SettingsPage.LOCATION -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
                SettingsPage.DATE -> Settings.ACTION_DATE_SETTINGS
                SettingsPage.LANGUAGE -> Settings.ACTION_LOCALE_SETTINGS
                SettingsPage.ABOUT -> Settings.ACTION_DEVICE_INFO_SETTINGS
            },
        )

    fun timer(seconds: Int): Intent =
        Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)

    fun timers() = Intent(AlarmClock.ACTION_SHOW_TIMERS)

    fun alarm(
        hour: Int,
        minute: Int,
    ): Intent =
        Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)

    fun alarms() = Intent(AlarmClock.ACTION_SHOW_ALARMS)
}
