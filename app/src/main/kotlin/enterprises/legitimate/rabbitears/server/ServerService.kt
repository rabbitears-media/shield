package enterprises.legitimate.rabbitears.server

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.nsd.NsdManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val TAG = "RabbitEarsServer"

/**
 * Runs the server as a child process for as long as the service runs, restarting it as
 * RestartPolicy says when it exits on its own. It holds the CPU awake so the server answers with
 * the screen off, and a multicast lock so it is found over Wi-Fi. The child is in the app's process
 * group, so Android ends it with the app.
 */
class ServerService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var process: Process? = null
    @Volatile private var stopping = false
    private var running = false
    private lateinit var wakeLock: PowerManager.WakeLock
    private lateinit var multicastLock: WifiManager.MulticastLock
    private lateinit var advertiser: Advertiser

    override fun onBind(intent: Intent?): IBinder? = null

    // Held for as long as the server runs, which is as long as the person keeps it on.
    @SuppressLint("WakelockTimeout")
    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    getString(R.string.channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        val n = notification(getString(R.string.notification_starting))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION, n)
        }
        wakeLock =
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RabbitEars:server")
                .apply { acquire() }
        multicastLock =
            getSystemService(WifiManager::class.java)
                .createMulticastLock("RabbitEars:discovery")
                .apply { acquire() }
        advertiser = Advertiser(getSystemService(NsdManager::class.java))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = true
            scope.launch { supervise() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopping = true
        scope.cancel()
        advertiser.stop()
        process?.let { p ->
            // SIGTERM lets the server drain and close its database; it gets ten seconds.
            thread {
                p.destroy()
                if (!p.waitFor(10, TimeUnit.SECONDS)) p.destroyForcibly()
            }
        }
        Server.health.value = null
        if (Server.state.value != ServerState.FAILED) Server.state.value = ServerState.STOPPED
        multicastLock.release()
        wakeLock.release()
        super.onDestroy()
    }

    private suspend fun supervise() {
        val policy = RestartPolicy()
        while (!stopping) {
            Server.state.value = ServerState.STARTING
            val started = SystemClock.elapsedRealtime()
            val code = runOnce()
            if (stopping) return
            Server.log.add("Rabbit Ears exited with status $code")
            val wait = policy.afterExit((SystemClock.elapsedRealtime() - started).milliseconds)
            if (wait == null) {
                Server.state.value = ServerState.FAILED
                stopSelf()
                return
            }
            Server.state.value = ServerState.STARTING
            delay(wait)
        }
    }

    /** Runs the server until it exits, copying its output to the log; returns its exit status. */
    private suspend fun runOnce(): Int = coroutineScope {
        val launch =
            serverLaunch(
                File(applicationInfo.nativeLibraryDir),
                filesDir,
                cacheDir,
                TimeZone.getDefault().id,
            )
        val p =
            ProcessBuilder(launch.command)
                .redirectErrorStream(true)
                .apply { environment().putAll(launch.environment) }
                .start()
        process = p
        val watch = launch { watchHealth() }
        p.inputStream.bufferedReader().forEachLine {
            Log.i(TAG, it)
            Server.log.add(it)
        }
        val code = p.waitFor()
        watch.cancel()
        Server.health.value = null
        advertiser.stop()
        code
    }

    /** Asks the server's health until it answers, then every half minute, and advertises it. */
    private suspend fun watchHealth() {
        while (true) {
            val health = runCatching { health() }.getOrNull()
            if (health != null) {
                if (Server.state.value != ServerState.RUNNING) {
                    Server.state.value = ServerState.RUNNING
                    getSystemService(NotificationManager::class.java)
                        .notify(
                            NOTIFICATION,
                            notification(
                                getString(
                                    R.string.notification_running,
                                    address(this) ?: getString(R.string.no_network),
                                ),
                            ),
                        )
                }
                Server.health.value = health
                advertiser.advertise(instanceName(health.name), health.id)
            }
            delay(if (health == null) 1.seconds else 30.seconds)
        }
    }

    private fun health(): Health {
        val c = URL("http://127.0.0.1:$PORT/api/v2/health").openConnection() as HttpURLConnection
        c.connectTimeout = 2000
        c.readTimeout = 2000
        try {
            check(c.responseCode == 200) { "health answered ${c.responseCode}" }
            return parseHealth(c.inputStream.bufferedReader().readText())
        } finally {
            c.disconnect()
        }
    }

    private fun notification(text: String): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_logo)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()

    companion object {
        private const val CHANNEL = "server"
        private const val NOTIFICATION = 1

        fun start(context: Context) {
            context.startForegroundService(Intent(context, ServerService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ServerService::class.java))
        }
    }
}
