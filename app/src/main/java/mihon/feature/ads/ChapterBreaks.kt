package mihon.feature.ads

internal class ChapterBreaks {
    private var previousNext: Long? = null
    private var forwards = 0

    fun advance(current: Long, next: Long?, eligible: Boolean, now: Long, lastShown: Long): Boolean {
        val forward = current == previousNext
        previousNext = next
        if (!eligible || !forward) return false
        forwards++
        return forwards >= 3 && (lastShown == 0L || now - lastShown >= 10 * 60_000L)
    }

    fun shown() {
        forwards = 0
    }
}
