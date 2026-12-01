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

            val rowCount = invoke<Int>(cursor, "getCount")
            val rows = ArrayList<ManualRoutine>(rowCount.coerceAtLeast(0))

            while (invoke<Boolean>(cursor, "moveToNext")) {
                val rowNumber = rows.size + 1

                val uuid = invoke<Long>(cursor, "getLong", uuidIndex)
                    .takeIf { it > 0L }
                    ?: throw IllegalStateException(
                        messages.getString(R.string.provider_invalid_uuid, rowNumber)
                    )

                val name = invokeNullableString(cursor, "getString", nameIndex)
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
        return invoke(cursor, "getColumnIndex", name)
    }

    private fun readBoolean(cursor: RootObject<Any>, index: Int): Boolean? {
        if (index < 0 || invoke<Boolean>(cursor, "isNull", index)) {
            return null
        }
        return invoke<Int>(cursor, "getInt", index) != 0
    }

    private fun invoke(
        cursor: RootObject<Any>,
        method: String,
        index: Int
    ): Int {
        return cursor.invoke(
            method,
            Int::class.javaPrimitiveType!!,
            RootCoreArguments.builder()
                .add(Int::class.javaPrimitiveType!!, index)
                .build()
        )
    }

    private fun invoke(
        cursor: RootObject<Any>,
        method: String,
        value: String
    ): Int {
        return cursor.invoke(
            method,
            Int::class.javaPrimitiveType!!,
            RootCoreArguments.builder()
                .add(String::class.java, value)
                .build()
        )
    }

    private inline fun <reified T> invoke(
        cursor: RootObject<Any>,
        method: String
    ): T {
        return cursor.invoke(
            method,
            T::class.javaObjectType,
            RootCoreArguments.empty()
        )
    }

    private fun invokeNullableString(
        cursor: RootObject<Any>,
        method: String,
        index: Int
    ): String? {
        return cursor.invoke(
            method,
            String::class.java,
            RootCoreArguments.builder()
                .add(Int::class.javaPrimitiveType!!, index)
                .build()
        )
    }

    private companion object {
        const val PER_USER_UID_RANGE = 100_000
    }
}
