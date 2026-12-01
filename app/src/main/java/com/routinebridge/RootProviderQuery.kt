package com.routinebridge

import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * Fixed, narrowly scoped Samsung Provider query executed inside RootCore's
 * UID 0 process. No caller-supplied executable or shell command is accepted.
 */
class RootProviderQuery {

    fun query(uri: String): String {
        require(uri.startsWith(PROVIDER_URI_PREFIX)) {
            "Unsupported Samsung Provider URI"
        }

        val process = ProcessBuilder(
            CONTENT_COMMAND,
            "query",
            "--uri",
            uri
        ).redirectErrorStream(true).start()

        val output = ByteArrayOutputStream()
        val reader = Thread({
            process.inputStream.use { input ->
                val buffer = ByteArray(4096)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    check(total <= MAX_OUTPUT_BYTES) {
                        "Samsung Provider output exceeds the size limit"
                    }
                    output.write(buffer, 0, count)
                }
            }
        }, "RoutineBridge-ProviderOutput").apply {
            isDaemon = true
            start()
        }

        try {
            if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                throw IllegalStateException("Samsung Provider query timed out")
            }
            reader.join(READER_JOIN_TIMEOUT_MS)
            check(!reader.isAlive) {
                "Samsung Provider output stream did not close"
            }

            val text = output.toString(Charsets.UTF_8.name())
            check(process.exitValue() == 0) {
                "Samsung Provider query failed: $text"
            }
            return text
        } finally {
            if (process.isAlive) {
                process.destroyForcibly()
            }
            try {
                process.inputStream.close()
            } catch (_: Exception) {
            }
        }
    }

    private companion object {
        const val CONTENT_COMMAND = "/system/bin/content"
        const val PROVIDER_URI_PREFIX =
            "content://com.samsung.android.app.routines.externalprovider/routine_list"
        const val COMMAND_TIMEOUT_SECONDS = 10L
        const val READER_JOIN_TIMEOUT_MS = 1_000L
        const val MAX_OUTPUT_BYTES = 1_048_576
    }
}
