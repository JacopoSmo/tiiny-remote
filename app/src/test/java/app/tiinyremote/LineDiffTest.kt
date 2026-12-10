package app.tiinyremote

import org.junit.Assert.assertEquals
import org.junit.Test

class LineDiffTest {
    private fun d(a: String, b: String) = lineDiff(a.split(","), b.split(",")).joinToString("") { "${it.first}${it.second}" }

    @Test fun same() = assertEquals(" a b c", d("a,b,c", "a,b,c"))
    @Test fun changedMiddle() = assertEquals(" a-b+x c", d("a,b,c", "a,x,c"))
    @Test fun addedThere() = assertEquals(" a+b c", d("a,c", "a,b,c"))
    @Test fun removedThere() = assertEquals(" a-b c", d("a,b,c", "a,c"))
    @Test fun nothingShared() = assertEquals("-a-b+x+y", d("a,b", "x,y"))
    @Test fun oneSideEmpty() = assertEquals("+a+b", lineDiff(emptyList(), listOf("a", "b")).joinToString("") { "${it.first}${it.second}" })
    @Test fun repeatedLines() = assertEquals(" a a-a", d("a,a,a", "a,a"))
}
