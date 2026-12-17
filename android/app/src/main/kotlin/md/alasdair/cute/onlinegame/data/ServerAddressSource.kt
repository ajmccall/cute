package md.alasdair.cute.onlinegame.data

/** Where the online game service is reached. */
fun interface ServerAddressSource {
    /** The online game service's HTTPS address. Throws when this build has none or it can't be read. */
    fun read(): String
}
