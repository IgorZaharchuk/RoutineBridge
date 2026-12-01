package com.routinebridge

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.rootcore.RootCoreArguments
import com.rootcore.RootCoreSession

/**
 * Fixed Samsung operations. Provider access runs as UID 0 through a trusted
 * application-owned helper; Activity launch stays in the registered app process.
 */
internal object RootCoreProtocol {

    fun queryProvider(
        session: RootCoreSession,
        uri: String
    ): String {
        val helper = session.createObject<Any>(
            "com.routinebridge.RootProviderQuery"
        )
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

    fun launchActivity(
        context: Context,
        component: ComponentName,
        action: String?,
        extras: Map<String, Long>,
        flags: Int
    ) {
        val intent = Intent().setComponent(component).addFlags(flags)
        if (action != null) {
            intent.action = action
        }
        extras.forEach { (key, value) ->
            intent.putExtra(key, value)
        }
        context.applicationContext.startActivity(intent)
    }
}
