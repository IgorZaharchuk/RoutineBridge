package com.routinebridge

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.os.Process
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.rootcore.RootCoreSession
import java.util.concurrent.Executors

class RootCoreDiagnosticsActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private var session: RootCoreSession? = null
    private lateinit var output: TextView
    private val log = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        header.addView(TextView(this).apply {
            text = "RootCore diagnostics"
            textSize = 20f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(button("BACK") { finish() }, LinearLayout.LayoutParams(dp(76), dp(44)))
        root.addView(header)

        val actions = ScrollView(this)
        val actionList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        actions.addView(actionList)
        root.addView(actions, LinearLayout.LayoutParams(-1, 0, 1f))

        output = TextView(this).apply {
            text = "Ready"
            textSize = 12f
            setTextIsSelectable(true)
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val logScroll = ScrollView(this).apply {
            addView(output)
        }
        root.addView(logScroll, LinearLayout.LayoutParams(-1, dp(170)))

        addAction(actionList, "1. OPEN ROOT SESSION") {
            val current = session
            if (current != null && current.isConnected()) {
                "Session already open: ${current.sessionId.take(8)}"
            } else {
                session = RootCoreAccess.open(applicationContext)
                "Session opened: ${session!!.sessionId.take(8)}"
            }
        }
        addAction(actionList, "2. BINDER PING / UID") {
            val uid = requireSession().ping()
            check(uid == 0) { "Expected root UID 0, received $uid" }
            "PASS; remote UID=$uid"
        }
        addAction(actionList, "3. SAMSUNG PROVIDER QUERY") {
            val routines = ManualRoutineRepository().load(applicationContext, requireSession())
            "PASS; routines=${routines.size}; " +
                routines.joinToString { it.name }
        }
        addAction(actionList, "4. REPEATED PROVIDER QUERIES") {
            val current = requireSession()
            val repository = ManualRoutineRepository()
            val started = System.nanoTime()
            var count = 0
            repeat(5) {
                count = repository.load(applicationContext, current).size
            }
            val elapsed = (System.nanoTime() - started) / 1_000_000
            "PASS; 5 queries; last count=$count; total=${elapsed}ms; avg=${elapsed / 5}ms"
        }
        addAction(actionList, "5. REAL ROUTINE LAUNCH") {
            selectRoutine()
            null
        }
        addAction(actionList, "6. SESSION REOPEN RECOVERY") {
            val first = requireSession()
            first.close()
            session = null
            check(!first.isConnected()) { "Closed session is still connected" }
            val replacement = RootCoreAccess.open(applicationContext)
            session = replacement
            val uid = replacement.ping()
            check(uid == 0) { "Replacement session UID is $uid" }
            "PASS; previous session closed; replacement connected; UID=$uid"
        }
        addAction(actionList, "7. CLOSE SESSION") {
            val current = session ?: error("No open session")
            session = null
            RootCoreAccess.close(current)
            "Close requested"
        }

        setContentView(root)
    }

    private fun selectRoutine() {
        setBusy(true)
        executor.execute {
            try {
                val routines = ManualRoutineRepository()
                    .load(applicationContext, requireSession())
                    .filter { it.isEnabled == true }
                runOnUiThread {
                    setBusy(false)
                    if (routines.isEmpty()) {
                        append("No enabled manual routines found")
                        return@runOnUiThread
                    }
                    AlertDialog.Builder(this)
                        .setTitle("Select routine to launch")
                        .setItems(routines.map { it.name }.toTypedArray()) { _, index ->
                            val selected = routines[index]
                            AlertDialog.Builder(this)
                                .setTitle("Launch routine?")
                                .setMessage(selected.name)
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Launch") { _, _ ->
                                    runAction {
                                        RootCoreProtocol.launchRoutine(
                                            requireSession(),
                                            selected.uuid,
                                            Process.myUid() / 100_000
                                        )
                                        "Launch request accepted for ${selected.name}"
                                    }
                                }
                                .show()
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

    private fun addAction(parent: LinearLayout, title: String, action: () -> String?) {
        parent.addView(button(title) {
            if (title.startsWith("5.")) {
                action()
            } else {
                runAction { action() ?: "Completed" }
            }
        }, LinearLayout.LayoutParams(-1, dp(48)).apply {
            bottomMargin = dp(6)
        })
    }

    private fun runAction(action: () -> String) {
        setBusy(true)
        append("RUNNING...")
        executor.execute {
            try {
                append("PASS: ${action()}")
            } catch (error: Throwable) {
                append("FAIL: ${error.javaClass.simpleName}: ${error.message}")
            } finally {
                setBusy(false)
            }
        }
    }

    private fun requireSession(): RootCoreSession {
        val current = session
        if (current != null && current.isConnected()) return current
        return RootCoreAccess.open(applicationContext).also { session = it }
    }

    private fun button(label: String, action: () -> Unit) =
        Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
        }

    private fun setBusy(busy: Boolean) {
        runOnUiThread {
            // Buttons remain usable; the single-thread executor serializes diagnostics.
        }
    }

    private fun append(message: String) {
        synchronized(log) {
            if (log.isNotEmpty()) log.append('\n')
            log.append(message)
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

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        session?.let { RootCoreAccess.close(it) }
        session = null
        executor.shutdown()
        super.onDestroy()
    }
}
