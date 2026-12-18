package io.github.fpqc.doxa.paginatedreader

import org.jsoup.Jsoup
import java.util.concurrent.Callable
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HtmlWorkTest {
    @Test fun whitespaceDoesNotStarveWorkersOrChangeVisitOrder() {
        val nodes = Jsoup.parse("lead<p>A</p> <p>B</p> <p>C</p> <p>D</p>tail").body().childNodes()
        val caller = Thread.currentThread()
        val results = mutableListOf<String>()
        val visited = mutableListOf<org.jsoup.nodes.Node>()
        HtmlWork(1, 2).walk(nodes, { group ->
            Callable {
                assertTrue(Thread.currentThread() !== caller)
                group.single().text()
            }
        }, { results += it }, { visited += it })
        assertEquals(listOf("A", "B", "C", "D"), results)
        assertEquals(nodes, visited)
    }
}
