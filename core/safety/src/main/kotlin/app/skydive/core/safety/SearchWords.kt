package app.skydive.core.safety

import app.skydive.core.model.UiNode

/** Recognizes search and address boxes, and the buttons that open them. */
object SearchWords {
    private val phrases =
        Phrases(
            listOf(
                "search",
                "find",
                "url",
                "url bar",
                "address bar",
                "location bar",
                "web address",
                "buscar",
                "busca",
                "pesquisar",
                "rechercher",
                "recherche",
                "suche",
                "suchen",
                "بحث",
                "البحث",
                "ابحث",
            ),
        )

    /** True when the element's visible or spoken name says so. Stronger than a developer's id. */
    fun namedIn(node: UiNode): Boolean = node.labels.any { phrases.findIn(it) != null }

    fun matches(node: UiNode): Boolean =
        namedIn(node) ||
            (node.childResourceNames + node.resourceName).any { phrases.findIn(Words.ofResource(it)) != null }
}
