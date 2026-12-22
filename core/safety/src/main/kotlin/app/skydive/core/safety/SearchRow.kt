package app.skydive.core.safety

import app.skydive.core.model.ScreenSnapshot
import app.skydive.core.model.UiNode

/** Recognizes the small buttons that sit in a search box, such as the cross that empties it. */
internal object SearchRow {
    /** A search box is a thin bar. Anything taller is a page that happens to mention searching. */
    private const val BARS_PER_SCREEN = 8
    private const val BUTTONS_PER_BAR = 4

    private val clear =
        words(
            "clear close cancel dismiss x borrar limpiar cerrar cancelar effacer fermer annuler " +
                "loschen schliessen schließen abbrechen limpar fechar مسح إغلاق إلغاء",
        )
    private val about =
        words(
            "search text query input box field bar the button busqueda texto la el recherche texte suche text " +
                "pesquisa busca o a البحث بحث النص",
        )

    private fun words(list: String) = Words.of(list).toSet()

    /** True when [button] is small and on the same line as a search box in the same window. */
    fun holds(
        button: UiNode,
        screen: ScreenSnapshot,
    ): Boolean {
        val area = screen.tapArea
        if (button.bounds.width * BUTTONS_PER_BAR > area.width) return false
        return screen.nodes.any { bar ->
            bar.id != button.id &&
                bar.window == button.window &&
                !bar.secret &&
                (bar.editable || bar.clickable) &&
                bar.bounds.width * 2 > area.width &&
                bar.bounds.height * BARS_PER_SCREEN < area.height &&
                button.bounds.center.y in bar.bounds.top..bar.bounds.bottom &&
                (bar.searchKey || SearchWords.matches(bar))
        }
    }

    /** True when every word on the button only says that it empties or closes the search. */
    fun isClearButton(
        button: UiNode,
        screen: ScreenSnapshot,
    ): Boolean {
        val said = button.labels.flatMap(Words::of)
        return said.any { it in clear } && said.all { it in clear || it in about } && holds(button, screen)
    }
}
