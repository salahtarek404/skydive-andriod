package app.skydive.agent

import app.skydive.core.model.PhoneAction
import java.net.URLEncoder

/** Web addresses that open a result page straight away, so nothing has to be typed on the screen. */
internal object Shortcuts {
    /** Where a search can open. [url] takes the words at its end. */
    enum class SearchIn(
        val url: String,
        val app: String?,
    ) {
        YOUTUBE("https://www.youtube.com/results?search_query=", "com.google.android.youtube"),
        MAPS("https://www.google.com/maps/search/?api=1&query=", "com.google.android.apps.maps"),
        PLAY_STORE("https://play.google.com/store/search?c=apps&q=", "com.android.vending"),
        SPOTIFY("https://open.spotify.com/search/", "com.spotify.music"),
        WEB("https://www.google.com/search?q=", null),
    }

    private const val DIRECTIONS = "https://www.google.com/maps/dir/?api=1&destination="

    fun search(
        place: SearchIn,
        words: String,
    ) = PhoneAction.OpenLink(place.url + encode(words), place.app)

    fun directions(destination: String) = PhoneAction.OpenLink(DIRECTIONS + encode(destination), SearchIn.MAPS.app)

    /** Words can't leave their place in the address, because every special character is escaped. */
    private fun encode(words: String) = URLEncoder.encode(words.trim(), "UTF-8").replace("+", "%20")
}
