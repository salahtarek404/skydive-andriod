package app.skydive.android

import app.skydive.backend.official.ServerLink

data class LinkState(
    val server: ServerLink?,
    val onlineSpeech: Boolean,
    /** A pairing link that was opened from the camera, waiting for the user's tap. */
    val offered: String,
    val blocked: Set<String> = emptySet(),
    /** True when Skydive may look up WhatsApp chats in the phone's contacts. */
    val contacts: Boolean = false,
)
