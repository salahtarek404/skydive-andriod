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
            "yes please",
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
            "نعم افعل",
            "نعم اؤكد",
            "نعم أؤكد",
        ).map { Words.of(it) }.toSet()

    /** The whole answer must be a known yes, so "okay, don't" and "yes, wait" both count as no. */
    fun isYes(answer: String): Boolean = Words.of(answer) in yes
}
