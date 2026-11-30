package com.routinebridge

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 20)
        }
        output = TextView(this).apply {
            text = "Ready"
            textSize = 13f
            setPadding(8, 12, 8, 12)
        }
        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(list)
        content.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(output, LinearLayout.LayoutParams(-1, -2))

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

        addButton(list, "BACK") { finish() }
        setContentView(content)
    }

    private fun addButton(parent: LinearLayout, label: String, action: () -> Unit) {
        val button = Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
        }
        buttons.add(button)
        parent.addView(
            button,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
    }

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
                val current = session ?: error("Open a session first")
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
        val current = session ?: error("Open a session first")
        check(current.isConnected()) { "RootCore session is disconnected" }
        return current
    }

    private fun providerUri() =
        "content://com.samsung.android.app.routines.externalprovider/" +
            "routine_list?routine_type=normal&condition_type=manual"

    private fun append(message: String) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                output.append("\n$message")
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
