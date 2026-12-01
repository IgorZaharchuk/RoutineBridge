package com.routinebridge

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.UserHandle

/**
 * Samsung-specific Android API adapter hosted inside RootCore's UID 0 process.
 * Provider data stays in a Cursor; no shell output or textual protocol is used.
 */
class RootSamsungOperations {

    fun query(uri: String, userId: Int): Cursor {
        require(uri.startsWith(PROVIDER_URI_PREFIX)) {
            "Unsupported Samsung Provider URI"
        }
        require(userId >= 0) { "Android user ID must not be negative" }

        val cursor = packageContext(userId).contentResolver.query(
            Uri.parse(uri),
            null,
            null,
            null,
            null
        ) ?: throw IllegalStateException("Samsung Provider returned no Cursor")

        return cursor
    }

    fun launchRoutine(routineUuid: Long, userId: Int): Boolean {
        require(routineUuid > 0L) { "Routine UUID must be positive" }
        require(userId >= 0) { "Android user ID must not be negative" }

        val intent = Intent().apply {
            component = ComponentName(
                ROUTINE_PACKAGE,
                ROUTINE_ACTIVITY
            )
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

    private companion object {
        const val CLIENT_PACKAGE = "com.routinebridge"
        const val PROVIDER_URI_PREFIX =
            "content://com.samsung.android.app.routines.externalprovider/routine_list"
        const val ROUTINE_PACKAGE = "com.samsung.android.app.routines"
        const val ROUTINE_ACTIVITY =
            "com.samsung.android.app.routines.ui.shortcut.ShortcutLaunchActivity"
        const val ROUTINE_UUID_EXTRA = "EXTRA_KEY_ROUTINE_UUID"
        const val ACTIVITY_FLAGS = 0x10008000
    }
}
