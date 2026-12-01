package com.routinebridge

import android.content.Context
import android.net.Uri
import com.rootcore.RootCoreSession

class ManualRoutineRepository(
    private val context: Context
) {
    private val messages = AppLocale.wrap(context)
    private val providerUri = Uri.parse(
        "content://com.samsung.android.app.routines.externalprovider/" +
            "routine_list?routine_type=normal&condition_type=manual"
    )

    fun load(): List<ManualRoutine> {
        val session = RootCoreAccess.open(context)
        return try {
            load(session)
        } finally {
            RootCoreAccess.close(session)
        }
    }

    fun load(session: RootCoreSession): List<ManualRoutine> {
        val result = RootCoreProtocol.queryProvider(
            session,
            providerUri.toString()
        )

        val uuidRegex = Regex("""\\buuid=(\\d+)""")
        val nameRegex = Regex("""\\bname=(.*?), icon_resource_id=""")
        val runningRegex = Regex("""\\bis_running=([01])\\b""")
        val enabledRegex = Regex("""\\bis_enabled=([01])\\b""")

        val rows = result.lineSequence()
            .filter { it.startsWith("Row:") }
            .mapNotNull { line ->
                val uuid = uuidRegex.find(line)
                    ?.groupValues?.get(1)?.toLongOrNull()
                    ?.takeIf { it > 0L }
                    ?: return@mapNotNull null

                val name = nameRegex.find(line)
                    ?.groupValues?.get(1)?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: "Без названия"

                val running = runningRegex.find(line)
                    ?.groupValues?.get(1)
                    ?.let { it == "1" }

                val enabled = enabledRegex.find(line)
                    ?.groupValues?.get(1)
                    ?.let { it == "1" }

                ManualRoutine(
                    uuid = uuid,
                    name = name,
                    isRunning = running,
                    isEnabled = enabled
                )
            }
            .toList()

        if (rows.isEmpty() && "No result found" !in result) {
            throw IllegalStateException(
                messages.getString(R.string.provider_missing_rows) + "\\n$result"
            )
        }

        return rows
    }
}
