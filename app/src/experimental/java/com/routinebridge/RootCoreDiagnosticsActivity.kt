package com.routinebridge

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Build
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.rootcore.RootCoreSession
import com.rootcore.RootCoreValue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class RootCoreDiagnosticsActivity : Activity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val buttons = mutableListOf<Button>()
    private lateinit var output: TextView
    private var session: RootCoreSession? = null
    private val logMessages = StringBuilder()

    private val bg = Color.rgb(18, 18, 18)
    private val surface = Color.rgb(30, 30, 30)
    private val variant = Color.rgb(25, 31, 45)
    private val blue = Color.rgb(74, 144, 217)
    private val white = Color.WHITE
    private val secondary = Color.rgb(208, 214, 226)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = bg
        window.navigationBarColor = bg
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        window.decorView.systemUiVisibility = 0

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        content.setOnApplyWindowInsetsListener { view, insets ->
            val bars = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.systemBars())
            } else {
                @Suppress("DEPRECATION")
                android.graphics.Insets.of(
                    insets.systemWindowInsetLeft,
                    insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight,
                    insets.systemWindowInsetBottom
                )
            }
            view.setPadding(
                dp(20) + bars.left,
                dp(16) + bars.top,
                dp(20) + bars.right,
                dp(16) + bars.bottom
            )
            insets
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        header.addView(
            makeText("RoutineBridge", 20f, white, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        header.addView(
            makeButton("BACK") { finish() },
            LinearLayout.LayoutParams(dp(76), dp(40))
        )
        content.addView(
            header,
            LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(4)
            }
        )
        content.addView(
            makeText("RootCore diagnostics", 14f, secondary),
            LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(12)
            }
        )

        val testsScroll = ScrollView(this)
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        testsScroll.addView(list)
        content.addView(testsScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val logPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(surface, 10)
        }
        val logHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        logHeader.addView(
            makeText("TEST LOG", 14f, white, true),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        logHeader.addView(
            makeButton("COPY") {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(
                    ClipData.newPlainText("RoutineBridge diagnostics log", synchronized(logMessages) { logMessages.toString() })
                )
                append("Log copied to clipboard")
            },
            LinearLayout.LayoutParams(dp(76), dp(36))
        )
        logPanel.addView(logHeader)

        output = TextView(this).apply {
            text = "Ready"
            textSize = 12f
            setTextColor(secondary)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = rounded(variant, 8)
            setTextIsSelectable(true)
        }
        val logScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(output)
        }
        logPanel.addView(
            logScroll,
            LinearLayout.LayoutParams(-1, dp(150)).apply {
                topMargin = dp(8)
            }
        )
        content.addView(
            logPanel,
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(10)
            }
        )

        addButton(list, "1. OPEN SESSION") {
            runTest {
                val current = session
                if (current != null && current.isConnected()) {
                    "Session already open: ${current.sessionId.take(8)}"
                } else {
                    session = RootCoreAccess.open(applicationContext)
                    "Session opened: ${session!!.sessionId.take(8)}"
                }
            }
        }

        addButton(list, "2. BINDER PING / UID") {
            runTest {
                val uid = requireSession().ping()
                check(uid == 0) { "Expected root UID 0, received $uid" }
                "Binder ping PASS; remote UID=$uid"
            }
        }

        addButton(list, "3. SAMSUNG PROVIDER QUERY") {
            runTest {
                val result = RootCoreProtocol.queryProvider(
                    requireSession(),
                    "content://com.samsung.android.app.routines.externalprovider/" +
                        "routine_list?routine_type=normal&condition_type=manual"
                )
                check(result.kind == RootCoreValue.Kind.STRUCT) {
                    "Expected STRUCT, received ${result.kind}"
                }
                val rows = result.asFields()["rows"]
                    ?: error("Provider result has no rows")
                check(rows.kind == RootCoreValue.Kind.ARRAY) {
                    "Expected rows ARRAY, received ${rows.kind}"
                }
                "Provider query PASS; rows=${rows.asSequence().size}"
            }
        }

        addButton(list, "4. REPEATED PROVIDER QUERIES") {
            runTest {
                val current = requireSession()
                val start = System.nanoTime()
                repeat(5) {
                    val result = RootCoreProtocol.queryProvider(
                        current,
                        providerUri()
                    )
                    check(result.kind == RootCoreValue.Kind.STRUCT)
                }
                val elapsed = (System.nanoTime() - start) / 1_000_000
                "5 queries PASS; total=${elapsed}ms; avg=${elapsed / 5}ms"
            }
        }

        addButton(list, "5. REAL ROUTINE LAUNCH") {
            selectRoutine()
        }

        addButton(list, "6. SESSION REOPEN RECOVERY") {
            runTest {
                val first = RootCoreAccess.open(applicationContext)
                var firstClosed = false
                var replacement: RootCoreSession? = null

                try {
                    check(first.ping() == 0) { "Initial root ping failed" }

                    first.close()
                    firstClosed = true
                    check(!first.isConnected()) {
                        "Closed session is still connected"
                    }

                    replacement = RootCoreAccess.open(applicationContext)
                    check(replacement !== first) {
                        "A new session was not created"
                    }
                    check(replacement!!.isConnected()) {
                        "Replacement session is disconnected"
                    }
                    check(replacement!!.ping() == 0) {
                        "Replacement session root ping failed"
                    }

                    "PASS; closed session released; new session connected and UID=0"
                } finally {
                    replacement?.let { RootCoreAccess.close(it) }
                    if (!firstClosed) RootCoreAccess.close(first)
                }
            }
        }

        addButton(list, "7. WORKER / QUEUE RECOVERY") {
            runTest {
                val schedules = AtomicInteger(0)
                val stoppedCallbacks = AtomicInteger(0)
                val processed = mutableListOf<Long>()
                val coordinator = RoutineWorkerCoordinator {
                    schedules.incrementAndGet()
                }

                fun enqueue(uuid: Long) {
                    coordinator.enqueue(
                        uuid,
                        BooleanStateTransform.ENABLE,
                        "diagnostic-$uuid"
                    ) {
                        stoppedCallbacks.incrementAndGet()
                    }
                }

                fun drain() {
                    RoutineWorkerCycle.run(coordinator, processRoutine = { uuid ->
                        val started = coordinator.beginNext(uuid)
                            ?: error("Could not begin queued command $uuid")
                        check(started.command.routineUuid == uuid)

                        val attemptTarget = coordinator.setInFlightBaseline(false)
                            ?: error("Could not set worker baseline")
                        check(attemptTarget)

                        val desired = coordinator.inFlightDesiredState()
                            ?: error("Worker has no desired state")
                        check(desired)

                        check(coordinator.advanceAfterSuccess(false, desired)) {
                            "Command did not complete"
                        }
                        processed.add(uuid)
                        false
                    })
                    coordinator.takeCallbacksIfStopped()
                        ?.forEach { it.invoke() }
                }

                enqueue(101L)
                enqueue(202L)
                check(schedules.get() == 1) {
                    "Expected one initial worker schedule"
                }
                drain()
                check(coordinator.isWorkerStopped()) {
                    "Worker did not stop after draining"
                }
                check(processed == listOf(101L, 202L)) {
                    "Unexpected first queue order: $processed"
                }

                enqueue(303L)
                check(schedules.get() == 2) {
                    "Worker was not rescheduled after stopping"
                }
                drain()
                check(processed == listOf(101L, 202L, 303L)) {
                    "Third command was not processed"
                }
                check(stoppedCallbacks.get() == 3) {
                    "Expected 3 stop callbacks, got ${stoppedCallbacks.get()}"
                }
                "PASS; processed=$processed; schedules=${schedules.get()}; callbacks=${stoppedCallbacks.get()}"
            }
        }

        addButton(list, "8. CLOSE SESSION") {
            runTest {
                val current = session ?: error("No open session")
                session = null
                current.close()
                val terminated = current.awaitTermination(10_000)
                check(terminated) { "Root process did not terminate within 10 seconds" }
                "Session closed; root process terminated"
            }
        }

        setContentView(content)
        content.requestApplyInsets()
    }

    private fun addButton(parent: LinearLayout, label: String, action: () -> Unit) {
        val button = makeButton(label, action)
        buttons.add(button)
        parent.addView(
            button,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply {
                bottomMargin = dp(8)
            }
        )
    }

    private fun makeButton(label: String, action: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(white)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = android.view.Gravity.CENTER
            background = rounded(variant, 8)
            stateListAnimator = null
            elevation = 0f
            minimumWidth = 0
            minHeight = dp(40)
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener { action() }
        }

    private fun makeText(
        value: String,
        size: Float,
        color: Int,
        bold: Boolean = false
    ) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun rounded(color: Int, radius: Int) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
        }

    private fun dp(value: Int) =
        (value * resources.displayMetrics.density).toInt()

    private fun runTest(block: () -> String) {
        setBusy(true)
        append("RUNNING...")
        executor.execute {
            try {
                val result = block()
                append("PASS: $result")
            } catch (error: Throwable) {
                append("FAIL: ${error.javaClass.simpleName}: ${error.message}")
            } finally {
                setBusy(false)
            }
        }
    }

    private fun selectRoutine() {
        setBusy(true)
        append("Loading enabled routines...")
        executor.execute {
            try {
                val current = requireSession()
                val routines = ManualRoutineRepository(applicationContext)
                    .load(current)
                    .filter { it.isEnabled == true }

                runOnUiThread {
                    setBusy(false)
                    if (routines.isEmpty()) {
                        append("No enabled manual routines found")
                        return@runOnUiThread
                    }
                    val labels = routines.map { it.name }.toTypedArray()
                    AlertDialog.Builder(this)
                        .setTitle("Select an enabled routine")
                        .setItems(labels) { _, index ->
                            confirmLaunch(routines[index])
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            } catch (error: Throwable) {
                append("FAIL: ${error.javaClass.simpleName}: ${error.message}")
                setBusy(false)
            }
        }
    }

    private fun confirmLaunch(routine: ManualRoutine) {
        AlertDialog.Builder(this)
            .setTitle("Launch routine?")
            .setMessage(
                "Send a launch request for:\n${routine.name}\n\n" +
                    "The routine may change device state."
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Launch") { _, _ ->
                runTest {
                    val current = requireSession()
                    RootCoreProtocol.launchActivity(
                        session = current,
                        component = ComponentName(
                            "com.samsung.android.app.routines",
                            "com.samsung.android.app.routines.ui.shortcut.ShortcutLaunchActivity"
                        ),
                        action = null,
                        extras = mapOf(
                            "EXTRA_KEY_ROUTINE_UUID" to RootCoreValue.of(routine.uuid)
                        ),
                        flags = 0x10008000
                    )
                    "Launch request sent for '${routine.name}' (${routine.uuid}); execution not verified"
                }
            }
            .show()
    }

    private fun requireSession(): RootCoreSession {
        val current = session
        if (current != null && current.isConnected()) {
            return current
        }

        val replacement = RootCoreAccess.open(applicationContext)
        session = replacement
        append("RootCore session reopened")
        return replacement
    }

    private fun providerUri() =
        "content://com.samsung.android.app.routines.externalprovider/" +
            "routine_list?routine_type=normal&condition_type=manual"

    private fun append(message: String) {
        synchronized(logMessages) {
            if (logMessages.isNotEmpty()) logMessages.append('\n')
            logMessages.append(message)
        }
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                output.append("\n$message")
                output.post {
                    (output.parent as? ScrollView)?.fullScroll(ViewGroup.FOCUS_DOWN)
                }
            }
        }
    }

    private fun setBusy(busy: Boolean) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                buttons.forEach { it.isEnabled = !busy }
            }
        }
    }

    override fun onDestroy() {
        executor.execute {
            session?.let { RootCoreAccess.close(it) }
            session = null
        }
        executor.shutdown()
        super.onDestroy()
    }
}
