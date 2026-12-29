package lab.turn

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w336dp-h748dp-xxhdpi")
class GeometryTest {
    @Test fun scrollBranches() {
        val rows = mutableListOf<String>()
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use {
            it.get().setContent { GeometryCheck { row -> rows.add(row) } }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(40))
            rows.forEach { println(it) }
            check(rows.size == 12)
            // Order per shape is forward, backward, each from rest then after the drag.
            val starts = listOf("MM.", "...", "MM.", "...", "M..", "...", "MM.", "...",
                "...", "...", ".M.", "...")
            val counts = listOf(16, 16, 12, 12, 16, 16, 12, 12, 20, 20, 16, 16)
            rows.forEachIndexed { i, row ->
                val fields = row.split(',')
                check(fields[4] == starts[i] && fields[5].length == 64)
                check(fields[5].count { it == 'M' } == counts[i])
            }
        }
    }
}
