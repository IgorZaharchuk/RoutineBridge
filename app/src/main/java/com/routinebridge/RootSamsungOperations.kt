package com.routinebridge

import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Fixed Samsung operations executed inside RootCore's UID 0 process.
 * No caller-supplied executable, component, flags or shell command is accepted.
 */
class RootSamsungOperations {

    fun query(uri: String): String {
        require(uri.startsWith(PROVIDER_URI_PREFIX)) {
            "Unsupported Samsung Provider URI"
        }
        return runCommand(
            listOf(CONTENT_COMMAND, "query", "--uri", uri),
            QUERY_TIMEOUT_SECONDS
        )
    }

    /**
     * Reproduces the 0.9.9 root Activity launch: /system/bin/am start,
     * explicit Samsung component, original flags and UUID extra.
     */
    fun launchRoutine(routineUuid: Long, userId: Int): String {
        require(routineUuid > 0L) { "Routine UUID must be positive" }
        require(userId >= 0) { "Android user ID must not be negative" }

        return runCommand(
            listOf(
                ACTIVITY_COMMAND,
                "start",
                "--user",
                userId.toString(),
                "-n",
                ROUTINE_ACTIVITY,
                "-f",
                ACTIVITY_FLAGS,
                "--el",
                ROUTINE_UUID_EXTRA,
                routineUuid.toString()
            ),
            ACTIVITY_TIMEOUT_SECONDS
        )
    }

    private fun runCommand(command: List<String>, timeoutSeconds: Long): String {
        val process = ProcessBuilder(command)
            .redirectErrorStream(true)
            .start()
        val output = ByteArrayOutputStream()
        val readError = AtomicReference<Throwable?>()

        val reader = Thread({
            try {
                process.inputStream.use { input ->
                    val buffer = ByteArray(4096)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total <= MAX_OUTPUT_BYTES) {
                            output.write(buffer, 0, count)
                        } else {
                            readError.compareAndSet(
                                null,
                                IllegalStateException("Samsung command output exceeds the size limit")
                            )
                        }
                    }
                }
            } catch (error: Throwable) {
                readError.compareAndSet(null, error)
            }
        }, "RoutineBridge-RootCommandOutput").apply {
            isDaemon = true
            start()
        }

        try {
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                process.waitFor(1L, TimeUnit.SECONDS)
                throw IllegalStateException("Samsung command timed out")
            }

            reader.join(READER_JOIN_TIMEOUT_MS)
            check(!reader.isAlive) {
                "Samsung command output stream did not close"
            }
            readError.get()?.let {
                throw IllegalStateException("Failed to read Samsung command output", it)
            }

            val text = output.toString(Charsets.UTF_8.name()).trim()
            check(process.exitValue() == 0) {
                "Samsung command failed (exitCode=${process.exitValue()}): $text"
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
        const val ACTIVITY_COMMAND = "/system/bin/am"
        const val PROVIDER_URI_PREFIX =
            "content://com.samsung.android.app.routines.externalprovider/routine_list"
        const val ROUTINE_ACTIVITY =
            "com.samsung.android.app.routines/com.samsung.android.app.routines.ui.shortcut.ShortcutLaunchActivity"
        const val ROUTINE_UUID_EXTRA = "EXTRA_KEY_ROUTINE_UUID"
        const val ACTIVITY_FLAGS = "0x10008000"
        const val QUERY_TIMEOUT_SECONDS = 10L
        const val ACTIVITY_TIMEOUT_SECONDS = 15L
        const val READER_JOIN_TIMEOUT_MS = 1_000L
        const val MAX_OUTPUT_BYTES = 1_048_576
    }
}
