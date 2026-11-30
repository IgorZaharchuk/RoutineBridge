package com.routinebridge

import android.content.ComponentName
import com.rootcore.RootCoreRequest
import com.rootcore.RootCoreResponse
import com.rootcore.RootCoreSession
import com.rootcore.RootCoreValue
import java.util.UUID

/**
 * Typed Protocol v2 operations used by RoutineBridge.
 */
internal object RootCoreProtocol {

    private const val URI_EXTENSION = "URI"
    private const val COMPONENT_EXTENSION = "COMPONENT_NAME"
    private const val INTENT_EXTENSION = "INTENT"

    fun queryProvider(
        session: RootCoreSession,
        uri: String
    ): RootCoreValue {
        val request = RootCoreRequest(
            UUID.randomUUID().toString(),
            "QUERY_PROVIDER",
            mapOf(
                "uri" to RootCoreValue.extension(
                    URI_EXTENSION,
                    1,
                    RootCoreValue.of(uri)
                )
            )
        )
        return execute(session, request)
    }

    fun launchActivity(
        session: RootCoreSession,
        component: ComponentName,
        action: String?,
        extras: Map<String, RootCoreValue>,
        flags: Int
    ) {
        val componentPayload = RootCoreValue.struct(
            mapOf(
                "packageName" to RootCoreValue.of(component.packageName),
                "className" to RootCoreValue.of(component.className)
            )
        )

        val componentValue = RootCoreValue.extension(
            COMPONENT_EXTENSION,
            1,
            componentPayload
        )

        val intentPayload = RootCoreValue.struct(
            mapOf(
                "component" to componentValue,
                "action" to (action?.let { RootCoreValue.of(it) }
                    ?: RootCoreValue.nullValue()),
                "flags" to RootCoreValue.of(flags),
                "extras" to RootCoreValue.struct(extras)
            )
        )

        val request = RootCoreRequest(
            UUID.randomUUID().toString(),
            "LAUNCH_ACTIVITY",
            mapOf(
                "intent" to RootCoreValue.extension(
                    INTENT_EXTENSION,
                    1,
                    intentPayload
                )
            )
        )

        execute(session, request)
    }

    private fun execute(
        session: RootCoreSession,
        request: RootCoreRequest
    ): RootCoreValue {
        val response: RootCoreResponse = session.execute(request)
        if (!response.isSuccess) {
            throw com.rootcore.RootCoreException(response.error)
        }
        return response.result
    }
}
