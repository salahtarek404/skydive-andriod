package app.skydive.core.commands

import app.skydive.core.model.PhoneAction

/**
 * Understands a plainly worded timer or alarm without a model. Anything unclear is null, because a wrong
 * time is worse than asking the model.
 */
object ClockRequest {
    private const val MINUTE = 60
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR
    private const val NOON = 12
    private const val LAST_HOUR = 23
    private const val LAST_MINUTE = 59

    private val timerWords = setOf("timer", "countdown")

    /** Words that don't change what is asked for. */
    private val fillers =
        "please can could you hey set start make create put me my the new for of to on timer countdown now"
            .split(" ")
            .toSet()
    private val changes =
        "stop cancel delete remove pause resume clear reset dismiss turn change edit check show".split(" ").toSet()
    private val starts = "set start make create put for".split(" ").toSet()

    private val units =
        mapOf(
            "hour" to HOUR,
            "hours" to HOUR,
            "hr" to HOUR,
            "hrs" to HOUR,
            "minute" to MINUTE,
            "minutes" to MINUTE,
            "min" to MINUTE,
            "mins" to MINUTE,
            "second" to 1,
            "seconds" to 1,
            "sec" to 1,
            "secs" to 1,
        )
    private val small =
        (
            "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen " +
                "sixteen seventeen eighteen nineteen"
        ).split(" ")
            .withIndex()
            .associate { (index, word) -> word to index + 1 }
    private val tens =
        "twenty thirty forty fifty sixty seventy eighty ninety"
            .split(" ")
            .withIndex()
            .associate { (index, word) -> word to (index + 2) * 10 }

    private val alarm =
        Regex(
            "(?:please )?(?:(?:can|could) you )?(?:set|create|make|put) (?:me )?(?:an |the |my )?alarm (?:for |at )?" +
                "(\\d{1,2})(?:[:.](\\d{2}))? ?(?:([ap])\\.? ?m\\.?)?(?: please)?",
        )

    fun parse(task: String): PhoneAction? {
        val text = plain(task)
        return parseAlarm(text) ?: parseTimer(text)
    }

    /** An alarm such as "at 7:30" that could be morning or evening, so the owner has to say which. */
    data class Halfless(
        val hour: Int,
        val minute: Int,
    ) {
        val question = "$hour:${minute.toString().padStart(2, '0')}, AM or PM?"

        /** The alarm the answer means, or null when it still isn't clear. */
        fun answered(words: String): PhoneAction? {
            val said = words.lowercase().replace(".", "")
            val tokens = said.split(Regex("[^\\p{L}\\p{N}]+")).toSet()
            // Twelve in the morning or evening means different things to different people.
            val morning = tokens.any { it == "am" || (it == "morning" && hour != NOON) } || "a m" in said
            val evening =
                tokens.any { it == "pm" || (it in later && hour != NOON) } || "p m" in said
            if (morning == evening) return null
            return PhoneAction.SetAlarm(hour % NOON + if (evening) NOON else 0, minute)
        }
    }

    private val later = setOf("afternoon", "evening")

    fun halfless(task: String): Halfless? {
        val parts = alarm.matchEntire(plain(task))?.groupValues ?: return null
        val hour = parts[1].toInt()
        val minute = parts[2].ifEmpty { "0" }.toInt()
        return Halfless(hour, minute).takeIf { parts[3].isEmpty() && hour in 1..NOON && minute <= LAST_MINUTE }
    }

    /** True when the task is to start a timer, however it is worded. */
    fun startsTimer(task: String): Boolean {
        val words = words(task.lowercase())
        return words.any { it in timerWords } && words.any { it in starts } && words.none { it in changes }
    }

    private fun plain(task: String) = task.trim().lowercase().trimEnd('.', '!', '?')

    private fun words(text: String) = text.split(Regex("[^\\p{L}\\p{N}.:]+")).filter { it.isNotEmpty() }

    private fun parseTimer(text: String): PhoneAction? {
        val words = words(text)
        if (words.none { it in timerWords }) return null
        val seconds = Duration(words.filter { it !in fillers }).read() ?: return null
        return if (seconds in 1..DAY) PhoneAction.SetTimer(seconds) else null
    }

    private fun parseAlarm(text: String): PhoneAction? {
        val parts = alarm.matchEntire(text)?.groupValues ?: return null
        val hour = parts[1].toInt()
        val minute = parts[2].ifEmpty { "0" }.toInt()
        val half = parts[3]
        val hour24 =
            when {
                minute > LAST_MINUTE -> null
                // "7" alone could be morning or evening.
                half.isEmpty() -> hour.takeIf { it in NOON + 1..LAST_HOUR }
                hour !in 1..NOON -> null
                else -> hour % NOON + if (half == "p") NOON else 0
            }
        return hour24?.let { PhoneAction.SetAlarm(it, minute) }
    }

    /** Reads words such as "1 hour and 5 minutes". Every word has to fit, and units only get smaller. */
    private class Duration(
        private val words: List<String>,
    ) {
        private var at = 0
        private var total = 0
        private var lastUnit = Int.MAX_VALUE

        fun read(): Int? {
            while (at < words.size) if (!part()) return null
            return total
        }

        private fun part(): Boolean {
            if (skipJoin()) return true
            if (next("half")) {
                next("an")
                next("a")
                return add(0, half = true, singular = true)
            }
            if (words[at] == "a" || words[at] == "an") {
                at++
                return add(1, half = false, singular = true)
            }
            val amount = number() ?: return false
            return add(amount, half = nextAll("and", "a", "half"), singular = false)
        }

        /** Skips a word that only joins: "a 5 minute", "a half hour", "and 10 seconds". Also reads a closing "and a half". */
        private fun skipJoin(): Boolean {
            if (lastUnit in MINUTE..HOUR && at == words.size - HALF_WORDS && nextAll("and", "a", "half")) {
                total += lastUnit / 2
                return true
            }
            val following = words.getOrNull(at + 1)
            val joins =
                when (words[at]) {
                    "and" -> total > 0 && following != null && following != "and"
                    "a", "an" -> following != null && following !in units
                    else -> false
                }
            if (joins) at++
            return joins
        }

        private fun number(): Int? {
            val word = words[at++]
            word.toIntOrNull()?.let { return it.takeIf { number -> number in 0..DAY } }
            small[word]?.let { return it }
            val ten = tens[word] ?: return null
            val one = words.getOrNull(at)?.let(small::get)?.takeIf { it < 10 } ?: return ten
            at++
            return ten + one
        }

        private fun add(
            amount: Int,
            half: Boolean,
            singular: Boolean,
        ): Boolean {
            val word = words.getOrNull(at) ?: return false
            val unit = units[word] ?: return false
            if (unit >= lastUnit || (singular && word.endsWith("s")) || (half && unit == 1)) return false
            at++
            lastUnit = unit
            val seconds = amount.toLong() * unit + if (half) unit / 2 else 0
            if (seconds > DAY) return false
            total += seconds.toInt()
            return true
        }

        private fun next(word: String): Boolean = (words.getOrNull(at) == word).also { if (it) at++ }

        private fun nextAll(vararg wanted: String): Boolean {
            val fits = words.drop(at).take(wanted.size) == wanted.toList()
            if (fits) at += wanted.size
            return fits
        }

        private companion object {
            const val HALF_WORDS = 3
        }
    }
}
