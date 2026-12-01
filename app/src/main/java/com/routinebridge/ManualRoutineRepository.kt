package com.routinebridge

import android.content.Context
import android.net.Uri
import com.rootcore.RootCoreSession
import com.rootcore.RootCoreValue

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
            context,
            providerUri.toString()
        )

        check(result.kind == RootCoreValue.Kind.MAP) {
            messages.getString(R.string.provider_missing_columns)
        }

        val fields = result.asFields()
        val columnsValue = fields["columns"]
        val rowsValue = fields["rows"]

        check(columnsValue?.kind == RootCoreValue.Kind.ARRAY) {
            messages.getString(R.string.provider_missing_columns)
        }
        check(rowsValue?.kind == RootCoreValue.Kind.ARRAY) {
            messages.getString(R.string.provider_missing_rows)
        }

        val columns = columnsValue!!.asSequence().map {
            it.asString()
        }
        val rows = rowsValue!!.asSequence()

        val uuidIndex = columns.indexOf("uuid")
        val nameIndex = columns.indexOf("name")
        val runningIndex = columns.indexOf("is_running")
        val enabledIndex = columns.indexOf("is_enabled")

        check(uuidIndex >= 0) {
            messages.getString(R.string.provider_missing_uuid_column)
        }
        check(nameIndex >= 0) {
            messages.getString(R.string.provider_missing_name_column)
        }

        return rows.mapIndexed { index, row ->
            check(row.kind == RootCoreValue.Kind.MAP) {
                messages.getString(R.string.provider_missing_rows)
            }
            val cells = row.asFields()

            val uuid = cellString(cells["c$uuidIndex"])
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
                ?: throw IllegalStateException(
                    messages.getString(R.string.provider_invalid_uuid, index + 1)
                )

            val name = cellString(cells["c$nameIndex"])
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: throw IllegalStateException(
                    messages.getString(R.string.provider_empty_name, index + 1)
                )

            ManualRoutine(
                uuid = uuid,
                name = name,
                isRunning = readBoolean(cells["c$runningIndex"]),
                isEnabled = readBoolean(cells["c$enabledIndex"])
            )
        }
    }

    private fun cellString(value: RootCoreValue?): String? {
        if (value == null) return null
        return when (value.kind) {
            RootCoreValue.Kind.NULL,
            RootCoreValue.Kind.VOID -> null
            RootCoreValue.Kind.STRING -> value.asString()
            RootCoreValue.Kind.LONG -> value.asLong().toString()
            RootCoreValue.Kind.INT -> value.asInt().toString()
            RootCoreValue.Kind.SHORT -> value.asShort().toString()
            RootCoreValue.Kind.BYTE -> value.asByte().toString()
            RootCoreValue.Kind.BOOLEAN -> value.asBoolean().toString()
            RootCoreValue.Kind.FLOAT -> value.asFloat().toString()
            RootCoreValue.Kind.DOUBLE -> value.asDouble().toString()
            else -> throw IllegalStateException(
                "Unsupported Samsung Provider cell type: ${value.kind}"
            )
        }
    }

    private fun readBoolean(value: RootCoreValue?): Boolean? {
        return when (cellString(value)?.trim()?.lowercase()) {
            "1", "true" -> true
            "0", "false" -> false
            else -> null
        }
    }
}
