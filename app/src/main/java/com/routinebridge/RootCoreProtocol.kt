package com.routinebridge

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.rootcore.RootCoreValue

/**
 * Fixed Samsung operations executed in the RoutineBridge application process.
 *
 * Android ContentResolver and ActivityManager calls must originate from a
 * registered application process, not RootCore's standalone app_process.
 */
internal object RootCoreProtocol {

    private val providerColumns = listOf(
        "uuid",
        "name",
        "is_running",
        "is_enabled"
    )

    fun queryProvider(
        context: Context,
        uri: String
    ): RootCoreValue {
        val cursor = context.contentResolver.query(
            Uri.parse(uri),
            null,
            null,
            null,
            null
        ) ?: throw IllegalStateException("Samsung provider returned no cursor")

        cursor.use {
            val columns = providerColumns.mapNotNull { name ->
                val index = it.getColumnIndex(name)
                if (index >= 0) name to index else null
            }

            val rows = ArrayList<RootCoreValue>()
            while (it.moveToNext()) {
                val cells = LinkedHashMap<String, RootCoreValue>()
                columns.forEachIndexed { columnPosition, (_, cursorIndex) ->
                    val value = it.getString(cursorIndex)
                    cells["c$columnPosition"] = value?.let(RootCoreValue::of)
                        ?: RootCoreValue.nullValue()
                }
                rows += RootCoreValue.map(cells)
            }

            return RootCoreValue.map(
                mapOf(
                    "columns" to RootCoreValue.array(
                        columns.map { RootCoreValue.of(it.first) }
                    ),
                    "rows" to RootCoreValue.array(rows)
                )
            )
        }
    }

    fun launchActivity(
        context: Context,
        component: ComponentName,
        action: String?,
        extras: Map<String, Long>,
        flags: Int
    ) {
        val intent = Intent().setComponent(component).addFlags(flags)
        if (action != null) {
            intent.action = action
        }
        extras.forEach { (key, value) ->
            intent.putExtra(key, value)
        }
        context.applicationContext.startActivity(intent)
    }
}
