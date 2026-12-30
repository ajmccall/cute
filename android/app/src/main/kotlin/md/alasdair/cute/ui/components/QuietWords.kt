package md.alasdair.cute.ui.components

/**
 * The [words] a screen reader finds when it reads an item, whose change is reported to it only
 * when [reported] changes too: TalkBack says every reported change to a live region, and to the
 * item it rests on. Two are equal, and so not a change, when they are [reported] as the same.
 */
internal class QuietWords<T>(private val words: T, private val reported: String = "") :
    AbstractList<T>() {
    override val size = 1

    override fun get(index: Int) = words

    override fun equals(other: Any?) =
        if (other is QuietWords<*>) other.reported == reported else super.equals(other)

    override fun hashCode() = reported.hashCode()
}
