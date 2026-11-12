package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AtomicFileWritesTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun writeTextAtomicallyCreatesParentAndReplacesExistingContent() {
        val target = File(temp.root, "status/clawhark_status.json")

        target.writeTextAtomically("""{"stress_score":64}""")
        target.writeTextAtomically("""{"stress_score":73,"stress_short_text":"STR 73"}""")

        assertEquals("""{"stress_score":73,"stress_short_text":"STR 73"}""", target.readText())
        assertTrue(target.parentFile!!.exists())
        assertFalse(target.parentFile!!.listFiles().orEmpty().any { it.name.contains(".tmp.") })
    }
}
