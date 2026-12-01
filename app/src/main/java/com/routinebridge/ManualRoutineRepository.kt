package com.routinebridge

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import com.rootcore.RootCoreArguments
import com.rootcore.RootCoreSession
import com.rootcore.RootObject

/**
 * Repository for manual Samsung routines.
 *
 * The same application class is also the RootCore remote object: its public
 * provider/launch methods execute in the root process, while load() consumes
 * the returned remote Cursor through typed Cursor methods.
 */
class ManualRoutineRepository {

    fun load(context: Context): List<ManualRoutine> {
        val session = RootCoreAccess.open(context)
        return try {
            load(context, session)
        } finally {
            RootCoreAccess.close(session)
        }
    }

    fun load(context: Context, session: RootCoreSession): List<ManualRoutine> {
        val messages = AppLocale.wrap(context)
        val cursor = RootCoreProtocol.queryProvider(
            session = session,
            uri = PROVIDER_URI,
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

    /**
     * RootCore remote entry point. Returns the real Android Cursor as an
     * object reference; no Cursor data is converted to text or serialized.
     */
    fun openProviderCursor(uri: String, userId: Int): Cursor {
        require(uri == PROVIDER_URI) { "Unsupported Samsung Provider URI" }
        require(userId >= 0) { "Android user ID must not be negative" }
        return packageContext(userId).contentResolver.query(
            Uri.parse(uri), null, null, null, null
        ) ?: throw IllegalStateException("Samsung Provider returned no Cursor")
    }

    /** RootCore remote entry point for the original Samsung explicit Activity. */
    fun launchRoutine(routineUuid: Long, userId: Int): Boolean {
        require(routineUuid > 0L) { "Routine UUID must be positive" }
        require(userId >= 0) { "Android user ID must not be negative" }

        val intent = Intent().apply {
            component = ComponentName(ROUTINE_PACKAGE, ROUTINE_ACTIVITY)
            addFlags(ACTIVITY_FLAGS)
            putExtra(ROUTINE_UUID_EXTRA, routineUuid)
        }
        packageContext(userId).startActivity(intent)
        return true
    }

    private fun packageContext(userId: Int): Context {
        val activityThreadClass = Class.forName("android.app.ActivityThread")
        val activityThread = activityThreadClass
            .getDeclaredMethod("currentActivityThread")
            .apply { isAccessible = true }
            .invoke(null)
            ?: throw IllegalStateException("RootCore ActivityThread is unavailable")

        val systemContext = activityThreadClass
            .getDeclaredMethod("getSystemContext")
            .apply { isAccessible = true }
            .invoke(activityThread) as Context

        val user = UserHandle::class.java
            .getDeclaredMethod("of", Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .invoke(null, userId) as UserHandle

        val createPackageContextAsUser = Context::class.java.getMethod(
            "createPackageContextAsUser",
            String::class.java,
            Int::class.javaPrimitiveType,
            UserHandle::class.java
        )
        return createPackageContextAsUser.invoke(
            systemContext,
            CLIENT_PACKAGE,
            Context.CONTEXT_INCLUDE_CODE or Context.CONTEXT_IGNORE_SECURITY,
            user
        ) as Context
    }

    private fun columnIndex(cursor: RootObject<Any>, name: String): Int =
        cursor.invoke(
            "getColumnIndex",
            Int::class.javaPrimitiveType!!,
            RootCoreArguments.builder().add(String::class.java, name).build()
        )

    private fun getCount(cursor: RootObject<Any>): Int =
        cursor.invoke("getCount", Int::class.javaPrimitiveType!!, RootCoreArguments.empty())

    private fun moveToNext(cursor: RootObject<Any>): Boolean =
        cursor.invoke("moveToNext", Boolean::class.javaPrimitiveType!!, RootCoreArguments.empty())

    private fun getLong(cursor: RootObject<Any>, index: Int): Long =
        cursor.invoke(
            "getLong",
            Long::class.javaPrimitiveType!!,
            RootCoreArguments.builder().add(Int::class.javaPrimitiveType!!, index).build()
        )

    private fun getInt(cursor: RootObject<Any>, index: Int): Int =
        cursor.invoke(
            "getInt",
            Int::class.javaPrimitiveType!!,
            RootCoreArguments.builder().add(Int::class.javaPrimitiveType!!, index).build()
        )

    private fun getString(cursor: RootObject<Any>, index: Int): String? =
        cursor.invoke(
            "getString",
            String::class.java,
            RootCoreArguments.builder().add(Int::class.javaPrimitiveType!!, index).build()
        )

    private fun isNull(cursor: RootObject<Any>, index: Int): Boolean =
        cursor.invoke(
            "isNull",
            Boolean::class.javaPrimitiveType!!,
            RootCoreArguments.builder().add(Int::class.javaPrimitiveType!!, index).build()
        )

    private fun readBoolean(cursor: RootObject<Any>, index: Int): Boolean? {
        if (index < 0 || isNull(cursor, index)) return null
        return getInt(cursor, index) != 0
    }

    private companion object {
        const val CLIENT_PACKAGE = "com.routinebridge"
        const val PROVIDER_URI =
            "content://com.samsung.android.app.routines.externalprovider/" +
                "routine_list?routine_type=normal&condition_type=manual"
        const val PER_USER_UID_RANGE = 100_000
        const val ROUTINE_PACKAGE = "com.samsung.android.app.routines"
        const val ROUTINE_ACTIVITY =
            "com.samsung.android.app.routines.ui.shortcut.ShortcutLaunchActivity"
        const val ROUTINE_UUID_EXTRA = "EXTRA_KEY_ROUTINE_UUID"
        const val ACTIVITY_FLAGS = 0x10008000
    }
}
