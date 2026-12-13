package ru.zvonilka.prototype

import org.junit.Assert.*
import org.junit.Test

class VkShotsTest {
    @Test fun findsTitlesButSkipsFooterAndSubtitle() {
        for (dark in listOf(true,false)) {
            val p = IntArray(712*1536) { if (dark) 0 else 0xffffff }
            fun block(x: Int,y: Int,w: Int,h: Int,c: Int) {
                for (j in y until y+h) for (i in x until x+w) p[j*712+i] = if (dark) c else 0xffffff-c
            }
            for (i in 0..8) {
                val y = 280+i*142
                block(634,y-21,35,if (i==8) 22 else 43,0xffffff)
                block(169,y-26,200,23,0xffffff)
                block(169,y+8,160,17,0x737373)
            }
            val rows = VkShots.locate(p,1536)
            assertEquals(8,rows.size)
            assertTrue(rows.all { it.dark==dark && it.bottom<it.center+8 })
        }
    }
}
