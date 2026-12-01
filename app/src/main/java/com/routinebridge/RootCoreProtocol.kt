package com.routinebridge

import com.rootcore.RootCoreArguments
import com.rootcore.RootCoreSession
import com.rootcore.RootObject

internal data class RemoteProviderCursor(
    val repository: RootObject<ManualRoutineRepository>,
    val cursor: RootObject<Any>
)

/** RootCore calls methods on the existing application repository class. */
internal object RootCoreProtocol {

    fun queryProvider(
        session: RootCoreSession,
        uri: String,
        userId: Int
    ): RemoteProviderCursor {
        val repository = session.createObject<ManualRoutineRepository>(
            ManualRoutineRepository::class.java
        )
        try {
            val cursor = repository.invokeObject<Any>(
                "openProviderCursor",
                RootCoreArguments.builder()
                    .add(String::class.java, uri)
                    .add(Int::class.javaPrimitiveType!!, userId)
                    .build()
            ) ?: throw IllegalStateException("Samsung Provider returned no Cursor")
            return RemoteProviderCursor(repository, cursor)
        } catch (error: Throwable) {
            try {
                repository.invoke(
                    "closeProviderCursor",
                    Void::class.java,
                    RootCoreArguments.empty()
                )
            } catch (_: Throwable) {
                // Preserve the original query failure.
            } finally {
                repository.close()
            }
            throw error
        }
    }

    fun closeProviderCursor(remote: RemoteProviderCursor) {
        try {
            remote.repository.invoke(
                "closeProviderCursor",
                Void::class.java,
                RootCoreArguments.empty()
            )
        } finally {
            try {
                remote.cursor.close()
            } finally {
                remote.repository.close()
            }
        }
    }

    fun launchRoutine(
        session: RootCoreSession,
        routineUuid: Long,
        userId: Int
    ) {
        val repository = session.createObject<ManualRoutineRepository>(
            ManualRoutineRepository::class.java
        )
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
