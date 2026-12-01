package com.routinebridge

import com.rootcore.RootCoreArguments
import com.rootcore.RootCoreSession

/**
 * Fixed Samsung operations executed through RootCore with UID 0.
 * The remote helper exposes only the Provider query and routine launch
 * operations required by RoutineBridge.
 */
internal object RootCoreProtocol {

    private const val HELPER_CLASS = "com.routinebridge.RootSamsungOperations"

    fun queryProvider(
        session: RootCoreSession,
        uri: String
    ): String {
        val helper = session.createObject<Any>(HELPER_CLASS)
        return try {
            helper.invoke(
                "query",
                String::class.java,
                RootCoreArguments.builder()
                    .add(String::class.java, uri)
                    .build()
            )
        } finally {
            helper.close()
        }
    }

    fun launchRoutine(
        session: RootCoreSession,
        routineUuid: Long,
        userId: Int
    ): String {
        val helper = session.createObject<Any>(HELPER_CLASS)
        return try {
            helper.invoke(
                "launchRoutine",
                String::class.java,
                RootCoreArguments.builder()
                    .add(Long::class.javaPrimitiveType!!, routineUuid)
                    .add(Int::class.javaPrimitiveType!!, userId)
                    .build()
            )
        } finally {
            helper.close()
        }
    }
}
