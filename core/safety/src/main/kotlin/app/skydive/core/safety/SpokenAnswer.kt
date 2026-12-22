/*
 * Extends VoicemailRequest.affirmative from GlideCommands.swift in skydive-ios
 * (cell-use, Copyright 2026 Raynan Wuyep and contributors, Apache-2.0).
 */
package app.skydive.core.safety

/** Reads the answer to a confirmation. Anything but a clear yes is a no. */
object SpokenAnswer {
    private val yes =
        setOf(
            "yes",
            "yes yes",
            "yeah",
            "yep",
            "yes please",
            "yes send",
            "send it",
            "yes do it",
            "yes go ahead",
            "yes confirm",
            "confirm",
            "go ahead",
            "do it",
            "yes send it",
            "yes pay",
            "yes pay it",
            "yes delete it",
            "yes allow it",
            "yes install it",
            "yes tap it",
            "si",
            "si hazlo",
            "si confirmo",
            "oui",
            "oui vas y",
            "oui je confirme",
            "ja",
            "ja bitte",
            "ja mach das",
            "sim",
            "sim confirmo",
            "نعم",
            "ايوه",
            "ايوا",
            "نعم افعل",
            "نعم اؤكد",
            "نعم أؤكد",
        ).map { Words.of(it) }.toSet()

    private val no =
        listOf(
            "no",
            "nope",
            "no thanks",
            "no thank you",
            "no stop",
            "no don't",
            "no don't send it",
            "no don't do it",
            "don't",
            "don't send it",
            "don't do it",
            "stop",
            "cancel",
            "no cancel",
            "non",
            "nein",
            "não",
            "لا",
            "لا لا",
            "لا شكرا",
            "توقف",
        ).map { Words.of(it) }.toSet()

    /** A no with nothing else in it. "No, say hello instead" is a new wish, so it isn't one. */
    fun isPlainNo(answer: String): Boolean = Words.of(answer) in no

    /** True when the answer starts with a no, whatever follows. */
    fun startsWithNo(answer: String): Boolean {
        val words = Words.of(answer)
        return no.any { words.take(it.size) == it }
    }

    /** The whole answer must be a known yes, so "okay, don't" and "yes, wait" both count as no. */
    fun isYes(answer: String): Boolean = Words.of(answer) in yes
}
