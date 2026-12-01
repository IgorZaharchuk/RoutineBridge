package com.routinebridge

import android.content.Context
import android.net.Uri
import android.os.Process
import com.rootcore.RootCoreArguments
import com.rootcore.RootCoreSession
import com.rootcore.RootObject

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
        val cursor = RootCoreProtocol.queryProvider(
            session = session,
            uri = providerUri.toString(),
            userId = Process.myUid() / PER_USER_UID_RANGE
        )

        return try {
            val uuidIndex = columnIndex(cursor, "uuid")
            val nameIndex = columnIndex(cursor, "name")
            val runningIndex = columnIndex(cursor, "is_running")
            val enabledIndex = columnIndex(cursor, "is_enabled")

            check(uuidIndex >= 0) {
                messages.getString(R.string.provider_missing_uuid_column)
            }
            check(nameIndex >= 0) {
                messages.getString(R.string.provider_missing_name_column)
            }

            val rows = ArrayList<ManualRoutine>(getCount(cursor).coerceAtLeast(0))
            while (moveToNext(cursor)) {
                val rowNumber = rows.size + 1

                val uuid = getLong(cursor, uuidIndex)
                    .takeIf { it > 0L }
                    ?: throw IllegalStateException(
                        messages.getString(R.string.provider_invalid_uuid, rowNumber)
                    )

                val name = getString(cursor, nameIndex)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: throw IllegalStateException(
                        messages.getString(R.string.provider_empty_name, rowNumber)
                    )

                rows += ManualRoutine(
                    uuid = uuid,
                    name = name,
                    isRunning = readBoolean(cursor, runningIndex),
                    isEnabled = readBoolean(cursor, enabledIndex)
                )
            }

            rows
        } finally {
            RootCoreProtocol.closeProviderCursor(cursor)
        }
    }

    private fun columnIndex(cursor: RootObject<Any>, name: String): Int {
        return cursor.invoke(
            "getColumnIndex",
            Int::class.javaPrimitiveType!!,
            RootCoreArguments.builder().add(String::class.java, name).build()
        )
    }

    private fun getCount(cursor: RootObject<Any>): Int {
        return cursor.invoke(
            "getCount",
            Int::class.javaPrimitiveType!!,
            RootCoreArguments.empty()
        )
    }

    private fun moveToNext(cursor: RootObject<Any>): Boolean {
        return cursor.invoke(
            "moveToNext",
            Boolean::class.javaPrimitiveType!!,
            RootCoreArguments.empty()
        )
    }

    private fun getLong(cursor: RootObject<Any>, index: Int): Long {
        return cursor.invoke(
            "getLong",
            Long::class.javaPrimitiveType!!,
            RootCoreArguments.builder()
                .add(Int::class.javaPrimitiveType!!, index)
                .build()
        )
    }

    private fun getInt(cursor: RootObject<Any>, index: Int): Int {
        return cursor.invoke(
            "getInt",
            Int::class.javaPrimitiveType!!,
            RootCoreArguments.builder()
                .add(Int::class.javaPrimitiveType!!, index)
                .build()
        )
    }

    private fun getString(cursor: RootObject<Any>, index: Int): String? {
        return cursor.invoke(
            "getString",
            String::class.java,
            RootCoreArguments.builder()
                .add(Int::class.javaPrimitiveType!!, index)
                .build()
        )
    }

    private fun isNull(cursor: RootObject<Any>, index: Int): Boolean {
        return cursor.invoke(
            "isNull",
            Boolean::class.javaPrimitiveType!!,
            RootCoreArguments.builder()
                .add(Int::class.javaPrimitiveType!!, index)
                .build()
        )
    }

    private fun readBoolean(cursor: RootObject<Any>, index: Int): Boolean? {
        if (index < 0 || isNull(cursor, index)) return null
        return getInt(cursor, index) != 0
    }

    private companion object {
        const val PER_USER_UID_RANGE = 100_000
    }
}
