package com.routinebridge

import com.rootcore.RootCoreArguments
import com.rootcore.RootCoreSession
import com.rootcore.RootObject

/** RootCore calls methods on the existing application repository class. */
internal object RootCoreProtocol {

    fun queryProvider(
        session: RootCoreSession,
        uri: String,
        userId: Int
    ): RootObject<Any> {
        val repository = session.createObject<ManualRoutineRepository>(ManualRoutineRepository::class.java)
        return try {
            repository.invokeObject(
                "openProviderCursor",
                RootCoreArguments.builder()
                    .add(String::class.java, uri)
                    .add(Int::class.javaPrimitiveType!!, userId)
                    .build()
            ) ?: throw IllegalStateException("Samsung Provider returned no Cursor")
        } finally {
            repository.close()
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
        val repository = session.createObject<ManualRoutineRepository>(ManualRoutineRepository::class.java)
        try {
            check(
                repository.invoke(
                    "launchRoutine",
                    Boolean::class.javaObjectType,
                    RootCoreArguments.builder()
                        .add(Long::class.javaPrimitiveType!!, routineUuid)
                        .add(Int::class.javaPrimitiveType!!, userId)
                        .build()
                )
            ) { "Samsung routine launch was not accepted" }
        } finally {
            repository.close()
        }
    }
}
