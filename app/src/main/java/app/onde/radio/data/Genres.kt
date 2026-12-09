package app.onde.radio.data

/**
 * Un style musical affiché en onglet. [tags] sont les étiquettes Radio-Browser correspondantes
 * (recherche partielle : « rock » trouve aussi « pop rock », « hard rock »…).
 */
data class Genre(val key: String, val label: String, val tags: List<String>)

object Genres {
    const val FOR_YOU = "pour-toi"
    const val OTHERS = "autres"

    /** Les grands styles, en onglets sur l'accueil (et dans Android Auto). */
    val ALL = listOf(
        Genre("pop", "Pop", listOf("pop")),
        Genre("rock", "Rock", listOf("rock")),
        Genre("hiphop", "Hip-hop & Rap", listOf("hip", "rap")),
        Genre("electro", "Électro & Dance", listOf("electronic", "dance", "house", "techno")),
        Genre("rnb", "R&B, Soul & Funk", listOf("rnb", "soul", "funk")),
        Genre("jazz", "Jazz & Blues", listOf("jazz", "blues")),
        Genre("classique", "Classique", listOf("classical", "classique")),
        Genre("chanson", "Chanson & Variété", listOf("chanson", "french", "variete")),
        Genre("retro", "Rétro", listOf("oldies", "70s", "80s", "90s")),
        Genre("chill", "Chill", listOf("chillout", "lounge", "ambient")),
        Genre("infos", "Infos & Talk", listOf("news", "talk")),
    )

    /** Les autres styles, en tête de l'onglet « Tous les genres ». */
    val MORE = listOf(
        Genre("metal", "Métal", listOf("metal")),
        Genre("punk", "Punk", listOf("punk")),
        Genre("indie", "Indé", listOf("indie", "alternative")),
        Genre("reggae", "Reggae", listOf("reggae")),
        Genre("latino", "Latino & Reggaeton", listOf("latin", "salsa", "reggaeton")),
        Genre("afro", "Afro", listOf("afro", "african")),
        Genre("caraibes", "Zouk & Caraïbes", listOf("zouk", "kompa", "caribbean")),
        Genre("disco", "Disco", listOf("disco")),
        Genre("trance", "Trance", listOf("trance")),
        Genre("dnb", "Drum & bass", listOf("drum and bass", "dnb")),
        Genre("folk", "Folk", listOf("folk")),
        Genre("country", "Country", listOf("country")),
        Genre("2000s", "Années 2000", listOf("2000s")),
        Genre("opera", "Opéra", listOf("opera")),
        Genre("kpop", "K-pop", listOf("k-pop", "kpop")),
        Genre("arabe", "Musique arabe", listOf("arabic")),
        Genre("bollywood", "Bollywood", listOf("bollywood")),
        Genre("monde", "Musiques du monde", listOf("world")),
        Genre("gospel", "Gospel", listOf("gospel")),
        Genre("bo", "Musiques de films", listOf("soundtrack", "film")),
        Genre("enfants", "Enfants", listOf("children", "kids")),
        Genre("sport", "Sport", listOf("sport")),
        Genre("humour", "Humour", listOf("comedy")),
    )

    private val byKey = (ALL + MORE).associateBy { it.key }

    fun find(key: String): Genre? = byKey[key] ?: if (key.startsWith("tag:")) {
        val tag = key.removePrefix("tag:")
        Genre(key, tag.replaceFirstChar(Char::uppercase), listOf(tag))
    } else null

    /** Étiquettes déjà couvertes par un style (masquées dans « Autres genres »). */
    val coveredTags: Set<String> = (ALL + MORE).flatMap { it.tags }.toSet()

    /** Étiquettes trop vagues pour être un genre. */
    val genericTags = setOf(
        "music", "musique", "radio", "fm", "am", "online", "internet", "webradio", "local", "various",
        "misc", "public radio", "community radio", "hits", "top 40", "top40", "adult contemporary",
        "entertainment", "information", "culture", "college radio", "student", "university", "pública",
        "noticias", "musica", "música", "ac", "chr", "commercial", "regional", "community",
    )
}
