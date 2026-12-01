package com.routinebridge

import android.content.ComponentName
import android.content.Context
import android.os.Process
import com.rootcore.RootCoreArguments
import com.rootcore.RootCoreSession
import com.rootcore.RootCoreValue
import com.rootcore.RootObject

/**
 * Fixed Android operations used by RoutineBridge over RootCore's remote-object API.
 *
 * The package context and ContentResolver are retained for the session so repeated
 * provider reads do not rebuild the Android context chain on every poll.
 */
internal object RootCoreProtocol {

    private const val ROUTINE_PACKAGE = "com.samsung.android.app.routines"
    private const val ROUTINE_ACTIVITY =
        "com.samsung.android.app.routines.ui.shortcut.ShortcutLaunchActivity"

    private class Environment(
        val packageContext: RootObject<Any>,
        val contentResolver: RootObject<Any>
    ) {
        fun isOpen(): Boolean =
            !packageContext.isClosed && !contentResolver.isClosed

        fun close() {
            closeQuietly(contentResolver)
            closeQuietly(packageContext)
        }
    }

    private val environments = HashMap<String, Environment>()

    fun queryProvider(
        session: RootCoreSession,
        context: Context,
        uri: String
    ): RootCoreValue {
        val environment = environment(session, context)
        val remoteUri = session.getClass<Any>("android.net.Uri")
            .invokeStaticObject<Any>(
                "parse",
                arguments("java.lang.String" to uri)
            ) ?: throw IllegalStateException("Android Uri.parse returned null")

        try {
            val cursor = environment.contentResolver.invokeObject<Any>(
                "query",
                arguments(
                    "android.net.Uri" to remoteUri,
                    "java.lang.String[]" to null,
                    "java.lang.String" to null,
                    "java.lang.String[]" to null,
                    "java.lang.String" to null
                )
            ) ?: throw IllegalStateException("Samsung provider returned no cursor")

            try {
                val columnArray = cursor.invokeObject<Any>(
                    "getColumnNames",
                    RootCoreArguments.empty()
                ) ?: throw IllegalStateException("Samsung provider returned no columns")

                val columns = try {
                    List(columnArray.getArrayLength()) { index ->
                        columnArray.getArrayElement(index, String::class.java)
                    }
                } finally {
                    closeQuietly(columnArray)
                }

                val rows = ArrayList<RootCoreValue>()
                while (
                    cursor.invoke<Boolean>(
                        "moveToNext",
                        Boolean::class.javaPrimitiveType!!,
                        RootCoreArguments.empty()
                    )
                ) {
                    val cells = LinkedHashMap<String, RootCoreValue>()
                    columns.indices.forEach { index ->
                        val value: String? = cursor.invoke(
                            "getString",
                            String::class.java,
                            arguments("int" to index)
                        )
                        cells["c$index"] = value?.let(RootCoreValue::of)
                            ?: RootCoreValue.nullValue()
                    }
                    rows += RootCoreValue.map(cells)
                }

                return RootCoreValue.map(
                    mapOf(
                        "columns" to RootCoreValue.array(
                            columns.map { RootCoreValue.of(it) }
                        ),
                        "rows" to RootCoreValue.array(rows)
                    )
                )
            } finally {
                closeQuietly(cursor)
            }
        } finally {
            closeQuietly(remoteUri)
        }
    }

    fun launchActivity(
        session: RootCoreSession,
        context: Context,
        component: ComponentName,
        action: String?,
        extras: Map<String, Long>,
        flags: Int
    ) {
        val environment = environment(session, context)
        val intent = session.createObject<Any>("android.content.Intent")
        val remoteComponent = session.createObject<Any>(
            "android.content.ComponentName",
            arguments(
                "java.lang.String" to component.packageName,
                "java.lang.String" to component.className
            )
        )

        try {
            invokeMutation(
                intent,
                "setComponent",
                arguments("android.content.ComponentName" to remoteComponent)
            )

            if (action != null) {
                invokeMutation(
                    intent,
                    "setAction",
                    arguments("java.lang.String" to action)
                )
            }

            extras.forEach { (key, value) ->
                invokeMutation(
                    intent,
                    "putExtra",
                    arguments(
                        "java.lang.String" to key,
                        "long" to value
                    )
                )
            }

            invokeMutation(
                intent,
                "addFlags",
                arguments("int" to flags)
            )

            environment.packageContext.invoke<Void>(
                "startActivity",
                Void::class.java,
                arguments("android.content.Intent" to intent)
            )
        } finally {
            closeQuietly(remoteComponent)
            closeQuietly(intent)
        }
    }

    fun release(session: RootCoreSession) {
        val environment = synchronized(environments) {
            environments.remove(session.sessionId)
        }
        environment?.close()
    }

    private fun environment(
        session: RootCoreSession,
        context: Context
    ): Environment {
        synchronized(environments) {
            val cached = environments[session.sessionId]
            if (cached != null && cached.isOpen()) {
                return cached
            }
            cached?.close()

            val created = createEnvironment(session, context.applicationContext)
            environments[session.sessionId] = created
            return created
        }
    }

    private fun createEnvironment(
        session: RootCoreSession,
        context: Context
    ): Environment {
        var activityThread: RootObject<Any>? = null
        var systemContext: RootObject<Any>? = null
        var userHandle: RootObject<Any>? = null
        var packageContext: RootObject<Any>? = null
        var contentResolver: RootObject<Any>? = null

        try {
            activityThread = session.getClass<Any>("android.app.ActivityThread")
                .invokeStaticObject<Any>(
                    "currentActivityThread",
                    RootCoreArguments.empty()
                ) ?: throw IllegalStateException(
                    "RootCore ActivityThread is unavailable"
                )

            systemContext = activityThread.invokeObject<Any>(
                "getSystemContext",
                RootCoreArguments.empty()
            ) ?: throw IllegalStateException(
                "RootCore system context is unavailable"
            )

            val userId = Process.myUid() / 100_000
            userHandle = session.getClass<Any>("android.os.UserHandle")
                .invokeStaticObject<Any>(
                    "of",
                    arguments("int" to userId)
                ) ?: throw IllegalStateException(
                    "Android UserHandle.of returned null"
                )

            packageContext = systemContext.invokeObject<Any>(
                "createPackageContextAsUser",
                arguments(
                    "java.lang.String" to context.packageName,
                    "int" to (
                        Context.CONTEXT_INCLUDE_CODE or
                            Context.CONTEXT_IGNORE_SECURITY
                        ),
                    "android.os.UserHandle" to userHandle
                )
            ) ?: throw IllegalStateException(
                "RootCore could not create the application package context"
            )

            contentResolver = packageContext.invokeObject<Any>(
                "getContentResolver",
                RootCoreArguments.empty()
            ) ?: throw IllegalStateException(
                "RootCore package ContentResolver is unavailable"
            )

            val result = Environment(packageContext, contentResolver)
            packageContext = null
            contentResolver = null
            return result
        } finally {
            closeQuietly(contentResolver)
            closeQuietly(packageContext)
            closeQuietly(userHandle)
            closeQuietly(systemContext)
            closeQuietly(activityThread)
        }
    }

    private fun invokeMutation(
        target: RootObject<Any>,
        methodName: String,
        arguments: RootCoreArguments
    ) {
        val returnedHandle = target.invokeObject<Any>(methodName, arguments)
        closeQuietly(returnedHandle)
    }

    private fun arguments(
        vararg values: Pair<String, Any?>
    ): RootCoreArguments {
        val builder = RootCoreArguments.builder()
        values.forEach { (typeName, value) ->
            builder.add(typeName, value)
        }
        return builder.build()
    }

    private fun closeQuietly(value: RootObject<Any>?) {
        try {
            value?.close()
        } catch (_: Exception) {
        }
    }
}
