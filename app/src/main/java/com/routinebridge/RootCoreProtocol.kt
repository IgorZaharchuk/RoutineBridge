package com.routinebridge

import com.rootcore.RootCoreArguments
import com.rootcore.RootCoreSession
import com.rootcore.RootObject

/** Fixed Samsung operations executed through RootCore with UID 0. */
internal object RootCoreProtocol {

    private const val HELPER_CLASS = "com.routinebridge.RootSamsungOperations"

    fun queryProvider(
        session: RootCoreSession,
        uri: String,
        userId: Int
    ): RootObject<Any> {
        val helper = session.createObject<Any>(HELPER_CLASS)
        return try {
            helper.invokeObject(
                "query",
                RootCoreArguments.builder()
                    .add(String::class.java, uri)
                    .add(Int::class.javaPrimitiveType!!, userId)
                    .build()
            ) ?: throw IllegalStateException("Samsung Provider returned no Cursor")
        } finally {
            helper.close()
        }
    }

    fun closeProviderCursor(cursor: RootObject<Any>) {
        try {
            cursor.invoke("close", Void::class.java, RootCoreArguments.empty())
        } finally {
            cursor.close()
        }
    }

    fun launchRoutine(
        session: RootCoreSession,
        routineUuid: Long,
        userId: Int
    ) {
        val helper = session.createObject<Any>(HELPER_CLASS)
        try {
            check(
                helper.invoke(
                    "launchRoutine",
                    Boolean::class.javaObjectType,
                    RootCoreArguments.builder()
                        .add(Long::class.javaPrimitiveType!!, routineUuid)
                        .add(Int::class.javaPrimitiveType!!, userId)
                        .build()
                )
            ) {
                "Samsung routine launch was not accepted"
            }
        } finally {
            helper.close()
        }
    }
}
