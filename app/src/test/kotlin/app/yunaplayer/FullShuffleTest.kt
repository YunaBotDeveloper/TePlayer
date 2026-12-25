package app.yunaplayer

import androidx.media3.common.C
import androidx.media3.exoplayer.source.ShuffleOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class FullShuffleTest {
    private fun ShuffleOrder.all() = generateSequence(firstIndex) { getNextIndex(it) }.takeWhile { it != C.INDEX_UNSET }.toList()

    @Test
    fun putsASongBehindAnother() {
        assertEquals(listOf(1, 0, 2), listOf(0, 1, 2).placed(0, 1))
        assertEquals(listOf(0, 2, 1), listOf(0, 1, 2).placed(2, 0))
        assertEquals(listOf(0, 1, 2), listOf(0, 1, 2).placed(2, 1))
        assertEquals("at the start", listOf(2, 0, 1), listOf(0, 1, 2).placed(2, null))
    }

    @Test
    fun playsEverySong() = repeat(50) {
        val ten = FullShuffle().cloneAndSet(10, 7)
        assertEquals("the chosen song first", 7, ten.all().first())
        assertEquals((0..9).toList(), ten.all().sorted())

        val more = ten.cloneAndInsert(10, 5)
        assertEquals("added songs do not change what comes before", ten.all(), more.all().take(10))
        assertEquals((10..14).toList(), more.all().drop(10).sorted())
        assertEquals("in the middle", ten.all().map { if (it >= 3) it + 2 else it }, ten.cloneAndInsert(3, 2).all().take(10))

        assertEquals(ten.all().filter { it !in 2..3 }.map { if (it > 3) it - 2 else it }, ten.cloneAndRemove(2, 4).all())
        assertEquals("no chosen song", (0..9).toList(), FullShuffle().cloneAndSet(10, C.INDEX_UNSET).all().sorted())
    }
}
