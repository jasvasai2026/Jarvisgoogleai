package com.jarvis.assistant.tools

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Translucent, non-exported helper Activity used to request runtime permissions
 * (e.g. READ_CONTACTS, CALL_PHONE) cleanly from a voice tool call.
 */
class PermissionProxyActivity : Activity() {

    private var requestId: Int = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestId = intent.getIntExtra(EXTRA_REQUEST_ID, -1)
        val perms = intent.getStringArrayExtra(EXTRA_PERMISSIONS)
        if (requestId < 0 || perms.isNullOrEmpty()) {
            finish()
            return
        }
        ActivityCompat.requestPermissions(this, perms, requestId)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val allGranted = grantResults.isNotEmpty() &&
            grantResults.all { it == PackageManager.PERMISSION_GRANTED }
        pendingRequests.remove(requestCode)?.complete(allGranted)
        finish()
    }

    override fun onDestroy() {
        pendingRequests.remove(requestId)?.complete(false)
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_REQUEST_ID = "req_id"
        private const val EXTRA_PERMISSIONS = "perms"
        private val nextId = AtomicInteger(200)
        private val pendingRequests = ConcurrentHashMap<Int, CompletableDeferred<Boolean>>()

        suspend fun request(context: Context, permissions: Array<String>, timeoutMs: Long = 15_000L): Boolean {
            val missing = permissions.filter {
                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isEmpty()) return true

            val id = nextId.incrementAndGet()
            val deferred = CompletableDeferred<Boolean>()
            pendingRequests[id] = deferred

            val intent = Intent(context, PermissionProxyActivity::class.java).apply {
                putExtra(EXTRA_REQUEST_ID, id)
                putExtra(EXTRA_PERMISSIONS, missing.toTypedArray())
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            }
            context.startActivity(intent)

            return withTimeoutOrNull(timeoutMs) {
                deferred.await()
            } ?: run {
                pendingRequests.remove(id)
                false
            }
        }
    }
}
