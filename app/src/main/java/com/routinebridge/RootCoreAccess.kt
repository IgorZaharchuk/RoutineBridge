package com.routinebridge

import android.content.Context
import android.util.Log
import com.rootcore.RootCore
import com.rootcore.RootCorePolicy
import com.rootcore.RootCoreSession

internal class RootCoreAccessException(cause: Exception) : IllegalStateException(
    "Root Core недоступен: ${cause.message ?: cause.javaClass.simpleName}",
    cause
)

internal object RootCoreAccess {
    private const val TAG = "RoutineBridge"

    // RoutineBridge uses only fixed Android API calls in RootCoreProtocol.
    // Object creation and invocation are required; field reads/writes stay denied.
    private val policy = RootCorePolicy.builder()
        .allowCreate()
        .allowInvoke()
        .build()

    fun open(
        context: Context,
        timeoutMs: Long = 15_000L
    ): RootCoreSession {
        return try {
            val session = RootCore.open(context.applicationContext, policy, timeoutMs)
            Log.i(
                TAG,
                "ROOT_SESSION_OPEN session=${session.sessionId.take(8)}"
            )
            session
        } catch (error: Exception) {
            throw RootCoreAccessException(error)
        }
    }

    fun isUsable(session: RootCoreSession): Boolean {
        return try {
            session.isConnected()
        } catch (_: Exception) {
            false
        }
    }

    fun invalidateIfUnusable(
        session: RootCoreSession,
        onInvalidate: (RootCoreSession) -> Unit
    ): Boolean {
        if (isUsable(session)) {
            return false
        }

        onInvalidate(session)
        return true
    }

    fun close(session: RootCoreSession) {
        try {
            val sessionId = session.sessionId.take(8)

            Log.i(
                TAG,
                "ROOT_SESSION_CLOSE_BEGIN session=$sessionId"
            )

            RootCoreProtocol.release(session)
            session.close()

            Log.i(
                TAG,
                "ROOT_SESSION_CLOSE_REQUESTED session=$sessionId"
            )
        } catch (error: Exception) {
            Log.w(TAG, "Failed to close Root Core session", error)
        }
    }
}
