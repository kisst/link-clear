package app.linkclear.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

/** ADR 0004/0009: :core may use OkHttp's URL parser, never its networking. */
class CoreBoundaryTest {
    @Test fun `core imports nothing from okhttp but HttpUrl`() {
        val offending =
            File("src/main/kotlin").walk().filter { it.extension == "kt" }.flatMap { file ->
                file.readLines()
                    .filter { it.startsWith("import okhttp3.") && !it.startsWith("import okhttp3.HttpUrl") }
                    .map { "${file.name}: $it" }
            }.toList()
        assertEquals(emptyList<String>(), offending)
    }
}
