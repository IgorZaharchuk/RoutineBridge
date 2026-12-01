package com.routinebridge

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.UserHandle
import com.rootcore.RootCoreArguments
import com.rootcore.RootCoreSession
import com.rootcore.RootObject
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * Repository for manual Samsung routines.
 *
 * The same application class is also the RootCore remote object. Provider
 * acquisition is performed through ActivityManager's external-provider API,
 * matching the working 0.9.10 path; ContentResolver is deliberately not used
 * from the app_process root process.
 */
class ManualRoutineRepository {

    private var providerActivityManager: Any? = null
    private var providerExternalToken: IBinder? = null
    private var providerAuthority: String? = null
    private var providerUserId: Int = -1
    private var activeProviderCursor: Cursor? = null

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
        val remoteCursor = RootCoreProtocol.queryProvider(
            session = session,
            uri = PROVIDER_URI,
            userId = Process.myUid() / PER_USER_UID_RANGE
        )
        val cursor = remoteCursor.cursor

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
            RootCoreProtocol.closeProviderCursor(remoteCursor)
        }
    }

    /**
     * RootCore remote entry point. Acquires the provider as an external
     * provider through ActivityManager, then invokes its Binder interface
     * directly. This avoids ContentResolver's app-thread lookup, which cannot
     * identify the app_process root process as a regular installed app.
     */
    fun openProviderCursor(uri: String, userId: Int): Cursor {
        require(uri == PROVIDER_URI) { "Unsupported Samsung Provider URI" }
        require(userId >= 0) { "Android user ID must not be negative" }
        check(activeProviderCursor == null) { "A provider cursor is already open" }

        val parsedUri = Uri.parse(uri)
        val authority = parsedUri.authority
            ?: throw IllegalArgumentException("Samsung Provider authority is missing")
        val activityManager = getActivityManager()
        val externalToken = Binder()
        var acquired = false

        try {
            val acquireMethod = findMethod(
                activityManager.javaClass,
                "getContentProviderExternal",
                String::class.java,
                Int::class.javaPrimitiveType!!,
                IBinder::class.java,
                String::class.java
            ) ?: findMethod(
                activityManager.javaClass,
                "getContentProviderExternal",
                String::class.java,
                Int::class.javaPrimitiveType!!,
                IBinder::class.java
            ) ?: throw NoSuchMethodException(
                "ActivityManager.getContentProviderExternal is unavailable"
            )

            val holder = if (acquireMethod.parameterTypes.size == 4) {
                invokeReflective(
                    acquireMethod, activityManager,
                    authority, userId, externalToken, "*rootcore*"
                )
            } else {
                invokeReflective(
                    acquireMethod, activityManager,
                    authority, userId, externalToken
                )
            } ?: throw IllegalStateException(
                "ActivityManager returned no Provider holder: $authority"
            )
            acquired = true

            val providerField = try {
                holder.javaClass.getField("provider")
            } catch (_: NoSuchFieldException) {
                holder.javaClass.getDeclaredField("provider").apply {
                    isAccessible = true
                }
            }
            val provider = providerField.get(holder)
                ?: throw IllegalStateException(
                    "External Provider holder contains no provider: $authority"
                )

            val queryMethod = findProviderQueryMethod(provider.javaClass)
            val parameters = queryMethod.parameterTypes
            val queryArguments = when {
                parameters.size == 5 &&
                    parameters[0].name == "android.content.AttributionSource" -> {
                    val attribution = parameters[0]
                        .getMethod("myAttributionSource")
                        .invoke(null)
                    arrayOf(attribution, parsedUri, null, Bundle(), null)
                }
                parameters.size == 5 && parameters[0] == String::class.java -> {
                    arrayOf("root", parsedUri, null, Bundle(), null)
                }
                parameters.size == 6 &&
                    parameters[0] == String::class.java &&
                    parameters[2] == Uri::class.java -> {
                    arrayOf("root", null, parsedUri, null, Bundle(), null)
                }
                parameters.size == 7 &&
                    parameters[0] == String::class.java -> {
                    arrayOf("root", parsedUri, null, null, null, null, null)
                }
                else -> throw NoSuchMethodException(
                    "Unsupported IContentProvider.query signature: ${queryMethod.toGenericString()}"
                )
            }

            val cursor = invokeReflective(
                queryMethod, provider, *queryArguments
            ) as? Cursor ?: throw IllegalStateException(
                "Samsung Provider returned no Cursor"
            )

            providerActivityManager = activityManager
            providerExternalToken = externalToken
            providerAuthority = authority
            providerUserId = userId
            activeProviderCursor = cursor
            return cursor
        } catch (error: Throwable) {
            if (acquired) {
                releaseExternalProvider(
                    activityManager, authority, externalToken, userId
                )
            }
            throw unwrapInvocation(error)
        }
    }

    /** RootCore remote entry point; closes the Cursor and releases its lease. */
    fun closeProviderCursor() {
        val cursor = activeProviderCursor
        val activityManager = providerActivityManager
        val authority = providerAuthority
        val token = providerExternalToken
        val userId = providerUserId

        activeProviderCursor = null
        providerActivityManager = null
        providerAuthority = null
        providerExternalToken = null
        providerUserId = -1

        var failure: Throwable? = null
        try {
            cursor?.close()
        } catch (error: Throwable) {
            failure = error
        } finally {
            if (activityManager != null && authority != null && token != null) {
                try {
                    releaseExternalProvider(
                        activityManager, authority, token, userId
                    )
                } catch (error: Throwable) {
                    if (failure == null) failure = error
                    else failure.addSuppressed(error)
                }
            }
        }
        failure?.let { throw IllegalStateException("Failed to close Samsung Provider cursor", it) }
    }

    /** RootCore remote entry point for the original Samsung explicit Activity. */
    fun launchRoutine(routineUuid: Long, userId: Int): Boolean {
        require(routineUuid > 0L) { "Routine UUID must be positive" }
        require(userId >= 0) { "Android user ID must not be negative" }

        // Match the working 0.9.10 RootCore launcher: invoke Android's
        // Activity Manager command directly from the root process. A
        // Context.startActivity() call from app_process is not equivalent
        // and is rejected by ActivityTaskManager on Samsung firmware.
        val command = listOf(
            "/system/bin/am",
            "start",
            "--user", userId.toString(),
            "-n", ComponentName(ROUTINE_PACKAGE, ROUTINE_ACTIVITY).flattenToShortString(),
            "-f", ACTIVITY_FLAGS.toString(),
            "--el", ROUTINE_UUID_EXTRA, routineUuid.toString()
        )
        val process = try {
            ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(java.io.File("/dev/null"))
                .start()
        } catch (error: Exception) {
            throw IllegalStateException("Could not start Samsung routine through Activity Manager", error)
        }

        try {
            if (!process.waitFor(ACTIVITY_LAUNCH_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly()
                process.waitFor(1, java.util.concurrent.TimeUnit.SECONDS)
                throw IllegalStateException("Samsung Activity Manager launch timed out")
            }
            val exitCode = process.exitValue()
            check(exitCode == 0) {
                "Samsung Activity Manager launch failed with exit code $exitCode"
            }
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw IllegalStateException("Samsung Activity Manager launch was interrupted", error)
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
        return true
    }

    private fun getActivityManager(): Any {
        val activityManagerClass = Class.forName("android.app.ActivityManager")
        val method = activityManagerClass.getMethod("getService")
        return invokeReflective(method, null)
            ?: throw IllegalStateException("ActivityManager service is unavailable")
    }

    private fun findProviderQueryMethod(providerClass: Class<*>): Method {
        return providerClass.methods.firstOrNull { method ->
            if (method.name != "query") return@firstOrNull false
            val p = method.parameterTypes
            (p.size == 6 &&
                p[0] == String::class.java &&
                p[1] == String::class.java &&
                p[2] == Uri::class.java &&
                p[3] == Array<String>::class.java &&
                p[4] == Bundle::class.java &&
                p[5].name == "android.os.ICancellationSignal") ||
            (p.size == 5 &&
                p[1] == Uri::class.java &&
                p[2] == Array<String>::class.java &&
                p[3] == Bundle::class.java &&
                p[4].name == "android.os.ICancellationSignal" &&
                (p[0].name == "android.content.AttributionSource" ||
                    p[0] == String::class.java)) ||
            (p.size == 7 &&
                p[0] == String::class.java &&
                p[1] == Uri::class.java &&
                p[2] == Array<String>::class.java &&
                p[3] == String::class.java &&
                p[4] == Array<String>::class.java &&
                p[5] == String::class.java &&
                p[6].name == "android.os.ICancellationSignal")
        } ?: throw NoSuchMethodException(
            "Compatible IContentProvider.query() not found in ${providerClass.name}"
        )
    }

    private fun releaseExternalProvider(
        activityManager: Any,
        authority: String,
        token: IBinder,
        userId: Int
    ) {
        val releaseMethod = findMethod(
            activityManager.javaClass,
            "removeContentProviderExternalAsUser",
            String::class.java, IBinder::class.java, Int::class.javaPrimitiveType!!
        ) ?: findMethod(
            activityManager.javaClass,
            "removeContentProviderExternal",
            String::class.java, IBinder::class.java
        ) ?: throw NoSuchMethodException(
            "ActivityManager external Provider release method is unavailable"
        )

        if (releaseMethod.parameterTypes.size == 3) {
            invokeReflective(releaseMethod, activityManager, authority, token, userId)
        } else {
            invokeReflective(releaseMethod, activityManager, authority, token)
        }
    }

    private fun findMethod(
        type: Class<*>,
        name: String,
        vararg parameterTypes: Class<*>
    ): Method? = try {
        type.getMethod(name, *parameterTypes)
    } catch (_: NoSuchMethodException) {
        null
    }

    private fun invokeReflective(
        method: Method,
        receiver: Any?,
        vararg arguments: Any?
    ): Any? = try {
        method.invoke(receiver, *arguments)
    } catch (error: InvocationTargetException) {
        throw error.targetException ?: error
    }

    private fun unwrapInvocation(error: Throwable): Throwable {
        var current = error
        while (current is InvocationTargetException && current.targetException != null) {
            current = current.targetException!!
        }
        return current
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
        const val ACTIVITY_LAUNCH_TIMEOUT_SECONDS = 15L
    }
}
